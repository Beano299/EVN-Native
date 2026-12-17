/* The game image loader for 64-bit hosts. See pe.h. PE32 is parsed by offset, without windows.h,
 * so this file builds on macOS unchanged. */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>

#include "gthread.h"
#include "gwin.h"
#include "pe.h"
#include "plat.h"
#include "thunk.h"

static uint32_t rd32b(const unsigned char* p) { uint32_t v; memcpy(&v, p, 4); return v; }
static uint16_t rd16b(const unsigned char* p) { uint16_t v; memcpy(&v, p, 2); return v; }

/* POL1: a flag byte per 8 items, MSB first; 1 = literal byte, 0 = b0 b1 with offset
 * ((b0<<8)|b1)&0xfff and length (b0>>4)+3; offset 0 ends the stream. (tools/pol1_unpack.py;
 * the same decoder as runtime/win32/loader.c.) */
static uint32_t pol1_decompress(const unsigned char* src, uint32_t src_len, unsigned char* dst, uint32_t dst_len)
{
    uint32_t i = 0, o = 0;
    while (i < src_len)
    {
        unsigned flags = src[i++];
        for (int k = 0; k < 8; ++k, flags <<= 1)
        {
            if (flags & 0x80)
            {
                if (o >= dst_len || i >= src_len)
                    return o;
                dst[o++] = src[i++];
            }
            else
            {
                if (i + 1 >= src_len)
                    return o;
                unsigned b0 = src[i], b1 = src[i + 1];
                unsigned off = ((b0 << 8) | b1) & 0xFFF;
                if (!off)
                    return o;
                i += 2;
                unsigned len = (b0 >> 4) + 3;
                for (unsigned c = 0; c < len && o < dst_len; ++c, ++o)
                    dst[o] = o >= off ? dst[o - off] : 0;
            }
        }
    }
    return o;
}

/* What mapping one pinned build needs: FFXiMain's rt_image_* constants, or an RtModule. */
typedef struct Build
{
    const char* name;
    uint32_t base, timestamp, size, text_rva, text_size, pol1_rva, pol1_src_len, reloc_rva;
} Build;

/* The image's TLS callbacks (MinGW's TLS set-up and destructors), run as Windows runs them:
 * DLL_PROCESS_ATTACH before the entry point, DLL_THREAD_ATTACH / DETACH around each thread. */
#define MAX_TLS_CALLBACKS 8
static uint32_t g_tls_callbacks[MAX_TLS_CALLBACKS], g_ntls_callbacks, g_tls_module;

void pe_tls_callbacks(uint32_t reason)
{
    for (uint32_t i = 0; i < g_ntls_callbacks; ++i)
    {
        uint32_t args[3] = { g_tls_module, reason, 0 };
        guest_call(g_tls_callbacks[i], 3, args);
    }
}

/* Applies base-relocation blocks from `at` until a block of size 0, one starting past `end_rva`
 * (0: no limit), or `limit` bytes. Returns the number of HIGHLOW fixups applied. */
static unsigned apply_relocs(uint32_t base, uint32_t at, uint32_t limit, uint32_t end_rva, uint32_t delta)
{
    unsigned n = 0;
    for (uint32_t p = at; p + 8 <= at + limit;)
    {
        uint32_t page = rd32(p), size = rd32(p + 4);
        if (size < 8 || (end_rva && page >= end_rva))
            break;
        for (uint32_t k = 0; k < (size - 8) / 2; ++k)
        {
            uint16_t e = rd16(p + 8 + 2 * k);
            if ((e >> 12) == 3) /* IMAGE_REL_BASED_HIGHLOW */
            {
                uint32_t a = base + page + (e & 0xFFFu);
                wr32(a, rd32(a) + delta);
                n++;
            }
        }
        p += size;
    }
    return n;
}

/* CE r4 galaxy-map zoom: the original starmap uses a double at VA 0x00575a00
 * as its zoom-in stopping divisor. Lowering it from 0.5 to 0.125 permits four
 * additional native zoom-in steps (about 7.5x total). Keep this narrowly
 * pinned to the verified CE r4 image and its neighbouring zoom constants.
 * Nova stretches the nearest nebula artwork tier when an exact scale is unavailable.
 */
static void patch_ev_nova_ce_r4_map_zoom(uint32_t load_base, uint32_t image_base,
                                         uint32_t timestamp, uint32_t image_size)
{
    static const uint32_t rvas[4] = { 0x1759F0u, 0x1759F8u, 0x175A00u, 0x175A08u };
    static const unsigned char expected[4][8] = {
        { 0x52, 0xD7, 0xDA, 0xFB, 0x54, 0x55, 0xF5, 0x3F }, /* 4/3 zoom-out factor */
        { 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0xE8, 0x3F }, /* 0.75 zoom-in factor */
        { 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0xE0, 0x3F }, /* 0.5 zoom-in limit */
        { 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x40 }  /* 2.0 zoom-out limit */
    };
    static const unsigned char extended_limit[8] =
        { 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0xC0, 0x3F }; /* 0.125 */

    if (image_base != 0x00400000u || timestamp != 0x67101812u || image_size != 0x0082D000u)
        return;
    for (unsigned i = 0; i < 4; ++i) {
        if (memcmp(GUEST_PTR(load_base + rvas[i]), expected[i], sizeof expected[i]) != 0) {
            rt_log("[recomp] CE r4 map zoom extension skipped: unexpected zoom constants\n");
            return;
        }
    }
    memcpy(GUEST_PTR(load_base + rvas[2]), extended_limit, sizeof extended_limit);
    rt_log("[recomp] CE r4 galaxy map zoom extended: 237%% -> about 750%%\n");
}


/* CE r4 galaxy-map system hit target: the original expands each marker rect by
 * 10 authored pixels before testing the click. Increase that padding to 30px
 * on each axis so systems are easier to tap on touch screens. This changes
 * only the hit rectangle; marker drawing, system ordering, selection rules,
 * and the two-stage route interaction remain native. Validate the exact code
 * bytes and executable identity before patching.
 */
static void patch_ev_nova_ce_r4_map_hit_target(uint32_t load_base, uint32_t image_base,
                                               uint32_t timestamp, uint32_t image_size)
{
    static const uint32_t rva = 0x0A4545u;
    static const unsigned char expected[14] = {
        0x6A, 0xF6, 0x6A, 0xF6, 0x8D, 0x4C, 0x24,
        0x10, 0x51, 0xE8, 0x6D, 0x48, 0x01, 0x00
    };
    static const unsigned char expanded[4] = { 0x6A, 0xE2, 0x6A, 0xE2 };

    if (image_base != 0x00400000u || timestamp != 0x67101812u || image_size != 0x0082D000u)
        return;
    if (memcmp(GUEST_PTR(load_base + rva), expected, sizeof expected) != 0) {
        rt_log("[recomp] CE r4 map hit-target assist skipped: unexpected code bytes\n");
        return;
    }
    memcpy(GUEST_PTR(load_base + rva), expanded, sizeof expanded);
    rt_log("[recomp] CE r4 galaxy map system hit target expanded: 10px -> 30px padding\n");
}


/* CE r4 galaxy-map nearest eligible system selection.
 *
 * The native loop scans system IDs in order and exits on the first eligible
 * hit. Keep its visibility/mission/adjacency/Shift gates intact, but collect
 * every eligible hit inside the existing 30px rectangle and retain the one
 * nearest the click. The original post-loop resolver and route/selection code
 * still perform the actual selection, so the two-stage route interaction is
 * unchanged.
 *
 * This small x86 trampoline is placed in the zero-filled PE section-alignment
 * gap after .text (RVA 0x16A200). It is applied only to the exact CE r4 image,
 * with signatures for every replaced instruction and a zero-filled cave.
 */
static void put_rel_jmp(unsigned char* out, uint32_t from_rva, uint32_t to_rva)
{
    int32_t rel = (int32_t)(to_rva - (from_rva + 5u));
    out[0] = 0xE9;
    memcpy(out + 1, &rel, sizeof rel);
}

static void emit_rel_jmp(unsigned char* out, size_t* used,
                         uint32_t code_rva, uint32_t target_rva)
{
    put_rel_jmp(out + *used, code_rva + (uint32_t)*used, target_rva);
    *used += 5;
}

static void patch_ev_nova_ce_r4_nearest_map_hit(uint32_t load_base, uint32_t image_base,
                                                uint32_t timestamp, uint32_t image_size)
{
    static const uint32_t init_rva = 0x0A43DEu;
    static const uint32_t loop_end_rva = 0x0A4424u;
    static const uint32_t accept_rva = 0x0A4773u;
    static const uint32_t twin_a_rva = 0x0A4A24u;
    static const uint32_t twin_b_rva = 0x0A4A30u;
    static const uint32_t cave_rva = 0x16A200u;
    static const uint32_t main_stub_rva = 0x16A230u;
    static const uint32_t twin_stub_rva = 0x16A240u;
    static const uint32_t compare_stub_rva = 0x16A250u;
    static const uint32_t finish_stub_rva = 0x16A290u;
    static const uint32_t best_id_rva = 0x16A300u;
    static const uint32_t best_dist_rva = 0x16A304u;

    static const unsigned char init_sig[8] =
        { 0xC7, 0x44, 0x24, 0x5C, 0xFF, 0xFF, 0xFF, 0xFF };
    static const unsigned char loop_end_sig[5] =
        { 0xE9, 0x4E, 0x03, 0x00, 0x00 };
    static const unsigned char accept_sig[10] =
        { 0x89, 0x6C, 0x24, 0x5C, 0x66, 0x83, 0x7C, 0x24, 0x5C, 0xFF };
    static const unsigned char twin_a_sig[9] =
        { 0x89, 0x44, 0x24, 0x5C, 0xE9, 0xE7, 0xF9, 0xFF, 0xFF };
    static const unsigned char twin_b_sig[9] =
        { 0x89, 0x44, 0x24, 0x5C, 0xE9, 0xDB, 0xF9, 0xFF, 0xFF };
    static const unsigned char hit_30px_sig[4] =
        { 0x6A, 0xE2, 0x6A, 0xE2 };
    static const unsigned char empty_cave[0x200] = { 0 };

    unsigned char init_stub[40] = { 0 };
    unsigned char main_stub[12] = { 0 };
    unsigned char twin_stub[12] = { 0 };
    unsigned char compare_stub[80] = { 0 };
    unsigned char finish_stub[32] = { 0 };
    unsigned char site_patch[16];
    size_t n;

    if (image_base != 0x00400000u || timestamp != 0x67101812u ||
        image_size != 0x0082D000u)
        return;

    if (memcmp(GUEST_PTR(load_base + 0x0A4545u), hit_30px_sig, sizeof hit_30px_sig) != 0 ||
        memcmp(GUEST_PTR(load_base + init_rva), init_sig, sizeof init_sig) != 0 ||
        memcmp(GUEST_PTR(load_base + loop_end_rva), loop_end_sig, sizeof loop_end_sig) != 0 ||
        memcmp(GUEST_PTR(load_base + accept_rva), accept_sig, sizeof accept_sig) != 0 ||
        memcmp(GUEST_PTR(load_base + twin_a_rva), twin_a_sig, sizeof twin_a_sig) != 0 ||
        memcmp(GUEST_PTR(load_base + twin_b_rva), twin_b_sig, sizeof twin_b_sig) != 0) {
        rt_log("[recomp] CE r4 nearest map selection skipped: unexpected code signature\n");
        return;
    }
    if (memcmp(GUEST_PTR(load_base + cave_rva), empty_cave, sizeof empty_cave) != 0) {
        rt_log("[recomp] CE r4 nearest map selection skipped: code cave is not empty\n");
        return;
    }

    /* Initialise the per-click best candidate and distance, then resume the
     * original system loop immediately after its local -1 initialisation. */
    n = 0;
    {
        static const unsigned char init_local[8] =
            { 0xC7, 0x44, 0x24, 0x5C, 0xFF, 0xFF, 0xFF, 0xFF };
        memcpy(init_stub + n, init_local, sizeof init_local); n += sizeof init_local;
    }
    init_stub[n++] = 0xC7; init_stub[n++] = 0x05;
    {
        uint32_t addr = load_base + best_id_rva;
        uint32_t value = 0xFFFFFFFFu;
        memcpy(init_stub + n, &addr, 4); n += 4;
        memcpy(init_stub + n, &value, 4); n += 4;
    }
    init_stub[n++] = 0xC7; init_stub[n++] = 0x05;
    {
        uint32_t addr = load_base + best_dist_rva;
        uint32_t value = 0x7FFFFFFFu;
        memcpy(init_stub + n, &addr, 4); n += 4;
        memcpy(init_stub + n, &value, 4); n += 4;
    }
    emit_rel_jmp(init_stub, &n, cave_rva, 0x0A43E6u);

    /* Normal eligible hit: EBP contains the current system ID. */
    n = 0;
    main_stub[n++] = 0x89; main_stub[n++] = 0xEB; /* mov ebx, ebp */
    emit_rel_jmp(main_stub, &n, main_stub_rva, compare_stub_rva);

    /* Positional-twin route paths return their resolved system in AX. */
    n = 0;
    twin_stub[n++] = 0x0F; twin_stub[n++] = 0xB7; twin_stub[n++] = 0xD8; /* movzx ebx, ax */
    emit_rel_jmp(twin_stub, &n, twin_stub_rva, compare_stub_rva);

    /* Compare squared distance from the tap to the mapped marker centre.
     * EBX carries the candidate ID and is preserved through the calculation.
     */
    n = 0;
    {
        static const unsigned char distance_code[] = {
            0x0F,0xBF,0x44,0x24,0x08,       /* movsx eax, word [esp+8] */
            0x0F,0xBF,0x4C,0x24,0x40,       /* movsx ecx, word [esp+40] */
            0x29,0xC8,                     /* sub eax, ecx */
            0x0F,0xAF,0xC0,                 /* imul eax, eax */
            0x0F,0xBF,0x54,0x24,0x0A,       /* movsx edx, word [esp+0a] */
            0x0F,0xBF,0x4C,0x24,0x42,       /* movsx ecx, word [esp+42] */
            0x29,0xCA,                     /* sub edx, ecx */
            0x0F,0xAF,0xD2,                 /* imul edx, edx */
            0x01,0xD0                      /* add eax, edx */
        };
        memcpy(compare_stub + n, distance_code, sizeof distance_code);
        n += sizeof distance_code;
    }
    compare_stub[n++] = 0x3B; compare_stub[n++] = 0x05; /* cmp eax, [best_dist] */
    {
        uint32_t addr = load_base + best_dist_rva;
        memcpy(compare_stub + n, &addr, 4); n += 4;
    }
    compare_stub[n++] = 0x7D; compare_stub[n++] = 0x0B; /* jge skip update */
    compare_stub[n++] = 0xA3; /* mov [best_dist], eax */
    {
        uint32_t addr = load_base + best_dist_rva;
        memcpy(compare_stub + n, &addr, 4); n += 4;
    }
    compare_stub[n++] = 0x89; compare_stub[n++] = 0x1D; /* mov [best_id], ebx */
    {
        uint32_t addr = load_base + best_id_rva;
        memcpy(compare_stub + n, &addr, 4); n += 4;
    }
    emit_rel_jmp(compare_stub, &n, compare_stub_rva, 0x0A4414u);

    /* Once all 0x800 systems have been scanned, hand the closest eligible ID
     * to the original visible-system resolver and route-selection code. */
    n = 0;
    finish_stub[n++] = 0xA1; /* mov eax, [best_id] */
    {
        uint32_t addr = load_base + best_id_rva;
        memcpy(finish_stub + n, &addr, 4); n += 4;
    }
    finish_stub[n++] = 0x89; finish_stub[n++] = 0x44;
    finish_stub[n++] = 0x24; finish_stub[n++] = 0x5C; /* mov [esp+5c], eax */
    {
        static const unsigned char compare_local[6] =
            { 0x66, 0x83, 0x7C, 0x24, 0x5C, 0xFF }; /* cmp word [esp+5c], -1 */
        memcpy(finish_stub + n, compare_local, sizeof compare_local);
        n += sizeof compare_local;
    }
    /* Preserve CMP flags for the original JNE at 0x4A477D. */
    emit_rel_jmp(finish_stub, &n, finish_stub_rva, 0x0A477Du);

    memcpy(GUEST_PTR(load_base + cave_rva), init_stub, 33);
    memcpy(GUEST_PTR(load_base + main_stub_rva), main_stub, 7);
    memcpy(GUEST_PTR(load_base + twin_stub_rva), twin_stub, 8);
    /* compare_stub and finish_stub have independent lengths. */
    memcpy(GUEST_PTR(load_base + compare_stub_rva), compare_stub, 56);
    memcpy(GUEST_PTR(load_base + finish_stub_rva), finish_stub, 20);

    memset(site_patch, 0x90, sizeof site_patch);
    put_rel_jmp(site_patch, init_rva, cave_rva);
    memcpy(GUEST_PTR(load_base + init_rva), site_patch, 8);

    memset(site_patch, 0x90, sizeof site_patch);
    put_rel_jmp(site_patch, loop_end_rva, finish_stub_rva);
    memcpy(GUEST_PTR(load_base + loop_end_rva), site_patch, 5);

    memset(site_patch, 0x90, sizeof site_patch);
    put_rel_jmp(site_patch, accept_rva, main_stub_rva);
    memcpy(GUEST_PTR(load_base + accept_rva), site_patch, 10);

    memset(site_patch, 0x90, sizeof site_patch);
    put_rel_jmp(site_patch, twin_a_rva, twin_stub_rva);
    memcpy(GUEST_PTR(load_base + twin_a_rva), site_patch, 9);
    put_rel_jmp(site_patch, twin_b_rva, twin_stub_rva);
    memcpy(GUEST_PTR(load_base + twin_b_rva), site_patch, 9);

    rt_log("[recomp] CE r4 galaxy map now selects the nearest eligible system\\n");
}

/* Maps a pinned build at load_base: sections, POL1 into .text, relocations (when load_base is not
 * the preferred base: the PE directory, which covers .rdata/.data, and the POL1 stub's private
 * .text table at the start of .reloc - unless the directory is that table), imports to thunks. */
static int map_build(const char* path, const Build* b, uint32_t load_base)
{
    size_t size = 0;
    unsigned char* f = plat_read_file(path, &size);
    if (!f)
    {
        rt_log("[recomp] cannot read %s\n", path);
        return 0;
    }
    uint32_t nt = rd32b(f + 0x3C);
    const unsigned char* fh = f + nt + 4;
    const unsigned char* oh = fh + 20;
    uint16_t nsec = rd16b(fh + 2);
    uint32_t stamp = rd32b(fh + 4), image_base = rd32b(oh + 28), image_size = rd32b(oh + 56), headers = rd32b(oh + 60);
    if (rd32b(f + nt) != 0x00004550u || image_base != b->base || stamp != b->timestamp || image_size != b->size)
    {
        rt_log("[recomp] %s is not the %s build this translation was made from\n", path, b->name);
        free(f);
        return 0;
    }
    if (gwin_reserve(load_base, image_size) != load_base || !gwin_commit(load_base, image_size))
    {
        rt_log("[recomp] cannot map %s at %08x\n", b->name, load_base);
        free(f);
        return 0;
    }
    memcpy(GUEST_PTR(load_base), f, headers < size ? headers : size);
    const unsigned char* sec = oh + rd16b(fh + 16);
    for (unsigned s = 0; s < nsec; ++s, sec += 40)
    {
        uint32_t va = rd32b(sec + 12), raw = rd32b(sec + 16), ptr = rd32b(sec + 20);
        if (raw && ptr + raw <= size)
            memcpy(GUEST_PTR(load_base + va), f + ptr, raw);
    }
    free(f);

    if (b->pol1_src_len) /* a POL1-packed image (FFXI); ffxivgame.exe is mapped as it is */
    {
        uint32_t got = pol1_decompress(GUEST_PTR(load_base + b->pol1_rva), b->pol1_src_len,
            GUEST_PTR(load_base + b->text_rva), b->text_size);
        if (got != b->text_size)
        {
            rt_log("[recomp] %s: POL1 decompressed %u bytes, expected %u\n", b->name, got, b->text_size);
            return 0;
        }
    }

    uint32_t opt = load_base + nt + 24; /* the optional header, in the mapped headers */
    uint32_t delta = load_base - image_base;
    unsigned relocs = 0;
    if (delta)
    {
        uint32_t dir = rd32(opt + 96 + 8 * 5), dir_size = rd32(opt + 96 + 8 * 5 + 4);
        if (dir && dir_size)
            relocs += apply_relocs(load_base, load_base + dir, dir_size, 0, delta);
        if (b->reloc_rva && b->reloc_rva != dir)
            relocs += apply_relocs(load_base, load_base + b->reloc_rva, 0x100000u, b->text_rva + b->text_size, delta);
    }

    patch_ev_nova_ce_r4_map_zoom(load_base, image_base, stamp, image_size);
    patch_ev_nova_ce_r4_map_hit_target(load_base, image_base, stamp, image_size);
    patch_ev_nova_ce_r4_nearest_map_hit(load_base, image_base, stamp, image_size);

    uint32_t imp = rd32(opt + 96 + 8 * 1);
    unsigned count = 0;
    for (uint32_t d = load_base + imp; imp && rd32(d + 12); d += 20)
    {
        const char* dll = (const char*)GUEST_PTR(load_base + rd32(d + 12));
        uint32_t names = load_base + (rd32(d + 0) ? rd32(d + 0) : rd32(d + 16));
        uint32_t iat = load_base + rd32(d + 16);
        for (; rd32(names); names += 4, iat += 4, ++count)
        {
            uint32_t e = rd32(names);
            char ord[16];
            const char* name;
            if (e & 0x80000000u)
            {
                snprintf(ord, sizeof ord, "#%u", e & 0xFFFFu);
                name = ord;
            }
            else
                name = (const char*)GUEST_PTR(load_base + e + 2);
            uint32_t t = thunk_for(dll, name);
            if (!t)
            {
                rt_log("[recomp] out of thunks at %s!%s\n", dll, name);
                return 0;
            }
            wr32(iat, t);
        }
    }
    /* static TLS: index 0 for this image, and the template for every thread (gthread.c) */
    uint32_t tls = rd32(opt + 96 + 8 * 9);
    if (tls && load_base == image_base)
    {
        uint32_t d = load_base + tls;
        if (rd32(d + 8))
            wr32(rd32(d + 8), 0); /* AddressOfIndex */
        gt_set_static_tls(rd32(d + 0), rd32(d + 4), rd32(d + 16));
        /* AddressOfCallBacks: a NULL-terminated list of guest function addresses */
        g_ntls_callbacks = 0;
        for (uint32_t cb = rd32(d + 12); cb && rd32(cb) && g_ntls_callbacks < MAX_TLS_CALLBACKS; cb += 4)
            g_tls_callbacks[g_ntls_callbacks++] = rd32(cb);
        g_tls_module = load_base;
        rt_log("[recomp] static TLS: %u bytes + %u zero-filled, %u callbacks\n", rd32(d + 4) - rd32(d + 0), rd32(d + 16),
            g_ntls_callbacks);
    }
    rt_log("[recomp] %s mapped at %08x (host %p), %u relocations, %u imports bound to thunks\n", b->name, load_base,
        (void*)GUEST_PTR(load_base), relocs, count);
    return 1;
}

int pe_load(const char* retail_path)
{
    Build b = { "the game image", rt_image_base, rt_image_timestamp, rt_image_size, rt_image_text_rva, rt_image_text_size,
                rt_image_pol1_rva, rt_image_pol1_src_len, rt_image_reloc_rva };
    if (!map_build(retail_path, &b, rt_image_base))
        return 0;
    rt_set_image(rt_image_base); /* at the preferred base: RD = 0 */
    return 1;
}

int pe_load_module(const char* retail_path, const RtModule* m, uint32_t load_base)
{
    Build b = { m->name, m->base, m->timestamp, m->size, m->text_rva, m->text_size, m->pol1_rva, m->pol1_src_len,
                m->reloc_rva };
    if (!map_build(retail_path, &b, load_base))
        return 0;
    rt_add_module(m, load_base);
    return 1;
}

int pe_bind_import(uint32_t base, const char* dll, const char* name, uint32_t value)
{
    uint32_t opt = base + rd32(base + 0x3C) + 24;
    uint32_t imp = rd32(opt + 96 + 8 * 1);
    int n = 0;
    for (uint32_t d = base + imp; imp && rd32(d + 12); d += 20)
    {
        if (strcasecmp((const char*)GUEST_PTR(base + rd32(d + 12)), dll))
            continue;
        uint32_t names = base + (rd32(d + 0) ? rd32(d + 0) : rd32(d + 16));
        uint32_t iat = base + rd32(d + 16);
        for (; rd32(names); names += 4, iat += 4)
        {
            uint32_t e = rd32(names);
            if (!(e & 0x80000000u) && !strcmp((const char*)GUEST_PTR(base + e + 2), name))
            {
                wr32(iat, value);
                n++;
            }
        }
    }
    return n;
}

uint32_t pe_export_at(uint32_t base, const char* name)
{
    uint32_t opt = base + rd32(base + 0x3C) + 24;
    uint32_t ed = base + rd32(opt + 96);
    uint32_t n = rd32(ed + 24), funcs = base + rd32(ed + 28), names = base + rd32(ed + 32), ords = base + rd32(ed + 36);
    for (uint32_t i = 0; i < n; ++i)
        if (!strcmp((const char*)GUEST_PTR(base + rd32(names + 4 * i)), name))
            return base + rd32(funcs + 4 * rd16(ords + 2 * i));
    return 0;
}

uint32_t pe_export(const char* name)
{
    return pe_export_at(rt_image_base, name);
}

/* One level of a resource directory: the entry for an integer id (0 = the first entry). */
static uint32_t res_entry(uint32_t root, uint32_t dir, uint32_t id)
{
    uint16_t named = rd16(dir + 12), ids = rd16(dir + 14);
    for (uint32_t i = 0; i < (uint32_t)named + ids; ++i)
    {
        uint32_t e = dir + 16 + 8 * i, name = rd32(e);
        if (!id || (!(name & 0x80000000u) && name == id))
            return rd32(e + 4);
    }
    return 0xFFFFFFFFu;
}

/* One level by a Win32 resource name argument: an integer (< 0x10000), "#123", or a string -
 * ANSI or UTF-16 - compared without case against the directory's counted UTF-16 names. */
static uint32_t res_entry_named(uint32_t root, uint32_t dir, uint32_t arg, int wide)
{
    if (arg < 0x10000u)
        return res_entry(root, dir, arg);
    char want[128];
    unsigned n = 0;
    for (uint32_t p = arg; n + 1 < sizeof want; p += wide ? 2 : 1)
    {
        uint32_t c = wide ? rd16(p) : rd8(p);
        if (!c)
            break;
        want[n++] = (char)(c >= 'a' && c <= 'z' ? c - 32 : c);
    }
    want[n] = 0;
    if (want[0] == '#')
        return res_entry(root, dir, (uint32_t)strtoul(want + 1, NULL, 10));
    uint16_t named = rd16(dir + 12);
    for (uint32_t i = 0; i < named; ++i)
    {
        uint32_t e = dir + 16 + 8 * i, name = rd32(e);
        if (!(name & 0x80000000u))
            continue;
        uint32_t s = root + (name & 0x7FFFFFFFu), len = rd16(s), k = 0;
        for (; k < len && k < n; ++k)
        {
            uint16_t c = rd16(s + 2 + 2 * k);
            if ((c >= 'a' && c <= 'z' ? c - 32 : c) != (uint8_t)want[k])
                break;
        }
        if (k == len && k == n)
            return rd32(e + 4);
    }
    return 0xFFFFFFFFu;
}

uint32_t pe_find_resource(uint32_t base, uint32_t type, uint32_t name, int wide)
{
    uint32_t opt = base + rd32(base + 0x3C) + 24;
    uint32_t rva = rd32(opt + 96 + 8 * 2);
    if (!rva)
        return 0;
    uint32_t root = base + rva;
    uint32_t t = res_entry_named(root, root, type, wide);
    if (t == 0xFFFFFFFFu || !(t & 0x80000000u))
        return 0;
    uint32_t n = res_entry_named(root, root + (t & 0x7FFFFFFFu), name, wide);
    if (n == 0xFFFFFFFFu || !(n & 0x80000000u))
        return 0;
    uint32_t l = res_entry(root, root + (n & 0x7FFFFFFFu), 0);
    return l == 0xFFFFFFFFu || (l & 0x80000000u) ? 0 : root + l;
}

uint32_t pe_resource(uint32_t base, uint32_t type, uint32_t name, uint32_t* size)
{
    uint32_t opt = base + rd32(base + 0x3C) + 24;
    uint32_t rva = rd32(opt + 96 + 8 * 2);
    if (!rva)
        return 0;
    uint32_t root = base + rva;
    uint32_t t = res_entry(root, root, type);
    if (t == 0xFFFFFFFFu || !(t & 0x80000000u))
        return 0;
    uint32_t n = res_entry(root, root + (t & 0x7FFFFFFFu), name);
    if (n == 0xFFFFFFFFu || !(n & 0x80000000u))
        return 0;
    uint32_t l = res_entry(root, root + (n & 0x7FFFFFFFu), 0); /* whatever language is there */
    if (l == 0xFFFFFFFFu || (l & 0x80000000u))
        return 0;
    uint32_t data = root + l;
    if (size)
        *size = rd32(data + 4);
    return base + rd32(data);
}
