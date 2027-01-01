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


#if !defined(XI_SPLIT) && defined(EV_HOOK_NEAREST_MAP)
/* The recompiler calls these hooks immediately before the patched native
 * instructions. The original visibility, mission, adjacency and route-tail
 * gates have already accepted each candidate; we only choose the closest
 * accepted marker before the original route-selection code resumes.
 */
extern GuestFn rt_hook_nearest_begin;
extern GuestFn rt_hook_nearest_hit;
extern GuestFn rt_hook_nearest_twin;
extern GuestFn rt_hook_nearest_finish;

typedef struct NearestMapPick
{
    int32_t system_id;
    int64_t distance_squared;
} NearestMapPick;

static _Thread_local NearestMapPick g_nearest_map_pick = { -1, INT64_MAX };

static void nearest_map_consider(Guest* g, int32_t system_id)
{
    if (system_id < 0 || system_id >= 0x800)
        return;

    /* These are the same mapped marker centre and click coordinates used by
     * the original RectContainsPoint test in the translated map routine.
     */
    int32_t sx = (int16_t)rd16(g->esp + 0x08);
    int32_t sy = (int16_t)rd16(g->esp + 0x0A);
    int32_t mx = (int16_t)rd16(g->esp + 0x40);
    int32_t my = (int16_t)rd16(g->esp + 0x42);
    int64_t dx = (int64_t)sx - mx;
    int64_t dy = (int64_t)sy - my;
    int64_t distance_squared = dx * dx + dy * dy;

    /* Strictly less preserves the original system-ID order for exact ties. */
    if (distance_squared < g_nearest_map_pick.distance_squared)
    {
        g_nearest_map_pick.system_id = system_id;
        g_nearest_map_pick.distance_squared = distance_squared;
    }
}

static void nearest_map_begin(Guest* g)
{
    (void)g;
    g_nearest_map_pick.system_id = -1;
    g_nearest_map_pick.distance_squared = INT64_MAX;
}

static void nearest_map_hit(Guest* g)
{
    nearest_map_consider(g, (int32_t)g->ebp);
}

static void nearest_map_twin(Guest* g)
{
    nearest_map_consider(g, (int16_t)(g->eax & 0xFFFFu));
}

static void nearest_map_finish(Guest* g)
{
    wr32(g->esp + 0x5C, (uint32_t)g_nearest_map_pick.system_id);
    /* The patched loop-end jump lands on the original JNE at 0x4A477D.
     * Preserve the condition it formerly received from CMP [esp+5c], -1.
     */
    g->zf = g_nearest_map_pick.system_id < 0 ? 1 : 0;
}

static void install_nearest_map_hooks(void)
{
    rt_hook_nearest_begin = nearest_map_begin;
    rt_hook_nearest_hit = nearest_map_hit;
    rt_hook_nearest_twin = nearest_map_twin;
    rt_hook_nearest_finish = nearest_map_finish;
    rt_log("[recomp] CE r4 nearest eligible galaxy-map selection hooks installed\n");
}
#endif

#if !defined(XI_SPLIT) && defined(EV_HOOK_DIALOG_SCALE)
extern GuestFn rt_hook_dialog_created;
extern GuestFn rt_hook_dialog_dispatch_enter;
extern GuestFn rt_hook_dialog_dispatch_return;
extern float shell_game_menu_scale(void);
extern float shell_game_menu_geometry_scale(void);

/* The HUD has its own device scale, separate from Game Menu Size. */
extern float shell_hud_scale(void);
extern GuestFn rt_hook_hud_init;
extern GuestFn rt_hook_hud_load_enter;
extern GuestFn rt_hook_hud_load_leave;
extern GuestFn rt_hook_hud_text_enter;
extern GuestFn rt_hook_hud_text_leave;

static int dialog_is_scalable(uint16_t id)
{
    return (id >= 0x03E8 && id <= 0x03FF && id != 0x03F2) ||
           (id >= 0x0BB8 && id <= 0x0BBD);
}

/* Bitmap artwork in several original dialog controls is blitted by Nova's
 * separate image-element renderer, which does not use the scaled DITL rect
 * for its destination size. Remember the DLOG object/id so the GDI shim can
 * enlarge only those image blits while that dialog is actually on top.
 */
typedef struct DialogBlitScale
{
    uint32_t object;
    uint16_t id;
    uint16_t percent;  /* artwork */
    uint16_t geometry; /* resize actually applied to the DLOG; 100 if none */
} DialogBlitScale;

static DialogBlitScale dialog_blit_scales[32];
static unsigned dialog_blit_scale_next;

static void remember_dialog_blit_scale(uint32_t object, uint16_t id, uint16_t percent)
{
    if (!object)
        return;

    for (unsigned i = 0; i < sizeof dialog_blit_scales / sizeof dialog_blit_scales[0]; ++i)
    {
        if (dialog_blit_scales[i].object == object)
        {
            dialog_blit_scales[i].id = id;
            dialog_blit_scales[i].percent = percent;
            dialog_blit_scales[i].geometry = 100;
            return;
        }
    }

    dialog_blit_scales[dialog_blit_scale_next] = (DialogBlitScale){ object, id, percent, 100 };
    dialog_blit_scale_next = (dialog_blit_scale_next + 1) %
        (sizeof dialog_blit_scales / sizeof dialog_blit_scales[0]);
}

/* The caller values are the return addresses of the original CE r4 BitBlt
 * and StretchBlt calls inside Nova's shared image-element renderer.
 */
int pe_dialog_blit_scale_percent(uint32_t caller)
{
    switch (caller)
    {
        case 0x00510DB8u:
        case 0x00510DEBu:
        case 0x0051121Cu:
        case 0x0051123Fu:
        case 0x0051127Bu:
        case 0x005112A3u:
        case 0x005112D7u:
        case 0x00511301u:
            break;
        default:
            return 100;
    }

    uint32_t count = rd32(0x864F44u);
    uint32_t top = rd32(0x864F40u);
    if (!count || !top)
        return 100;

    static unsigned art_trace_count;
    for (unsigned i = 0; i < sizeof dialog_blit_scales / sizeof dialog_blit_scales[0]; ++i)
        if (dialog_blit_scales[i].object == top &&
            dialog_blit_scales[i].percent > 100 &&
            dialog_blit_scales[i].percent <= 300)
        {
            if (art_trace_count < 8)
            {
                rt_log("[dialog-art] DLOG %04x caller %08x scale %u%%\n",
                       dialog_blit_scales[i].id, caller, dialog_blit_scales[i].percent);
                ++art_trace_count;
            }
            return dialog_blit_scales[i].percent;
        }

    return 100;
}

/* Text follows its panel: the resize applied to the topmost dialog, else 1. */
float pe_dialog_text_scale(void)
{
    uint32_t top = rd32(0x864F40u);
    if (!rd32(0x864F44u) || !top)
        return 1.0f;
    for (unsigned i = 0; i < sizeof dialog_blit_scales / sizeof dialog_blit_scales[0]; ++i)
        if (dialog_blit_scales[i].object == top)
            return (float)dialog_blit_scales[i].geometry / 100.0f;
    return 1.0f;
}

static int scale_dialog_coord(int value, int percent)
{
    int64_t n = (int64_t)value * percent;
    int v = n >= 0 ? (int)((n + 50) / 100) : (int)((n - 50) / 100);
    if (v < -32768) v = -32768;
    if (v > 32767) v = 32767;
    return v;
}

/* Called after DITL elements are created, but before Nova builds the dialog's clip region. */
static int dialog_size_trace_once(uint16_t id)
{
    static uint32_t traced_ids[16];
    static unsigned traced_count;
    for (unsigned i = 0; i < traced_count; ++i)
        if (traced_ids[i] == id)
            return 0;
    if (traced_count < sizeof traced_ids / sizeof traced_ids[0])
        traced_ids[traced_count++] = id;
    return 1;
}

static int dialog_scale_state_trace_once(uint16_t id)
{
    static uint16_t traced_ids[16];
    static unsigned traced_count;
    for (unsigned i = 0; i < traced_count; ++i)
        if (traced_ids[i] == id)
            return 0;
    if (traced_count < sizeof traced_ids / sizeof traced_ids[0])
        traced_ids[traced_count++] = id;
    return 1;
}

static void dialog_created_hook(Guest* g)
{
    uint32_t object = g->ebx;
    uint16_t id = (uint16_t)rd32(g->esp + 0x10);
    if (!object)
        return;
    if (!dialog_is_scalable(id))
    {
        /* a reused object address must not inherit an earlier menu's scale */
        remember_dialog_blit_scale(object, id, 100);
        return;
    }

    int art_percent = (int)(shell_game_menu_scale() * 100.0f + 0.5f);
    if (art_percent < 100 || art_percent > 300)
        art_percent = 100;

    /* ui_scale has already enlarged Nova's DLOG/DITL geometry and fonts.
     * Apply only the remaining ratio to geometry, but scale bitmap artwork
     * from native size because its renderer does not use ui_scale. */
    int percent = (int)(shell_game_menu_geometry_scale() * 100.0f + 0.5f);
    if (percent < 25 || percent > 300)
        percent = 100;

    /* Refresh even at 100% so a reused dialog-object address cannot inherit
     * an earlier menu's artwork scale. */
    remember_dialog_blit_scale(object, id, (uint16_t)art_percent);

    /* Capture real DLOG dimensions before the optional extra ratio is applied.
     * This distinguishes an upstream ui_scale effect from a missing hook. */
    if (dialog_scale_state_trace_once(id))
    {
        int l = (int16_t)rd16(object + 0x0C);
        int t = (int16_t)rd16(object + 0x0E);
        int r = (int16_t)rd16(object + 0x10);
        int b = (int16_t)rd16(object + 0x12);
        uint32_t nitems = rd32(object + 0x1C);
        rt_log("[dialog-scale-state] DLOG %04x target=%d%% geometry=%d%% bounds=%d,%d,%d,%d size=%dx%d items=%u\n",
               id, art_percent, percent, l, t, r, b, r - l, b - t, nitems);
    }
    rt_log("[dialog-scale] DLOG %04x object %08x art %d%% geometry %d%%\n", id, object, art_percent, percent);
    if (percent == 100)
        return;

    uint32_t count = rd32(object + 0x1C);
    uint32_t elements = rd32(object + 0x2C);
    if (count > 256 || (count && !elements))
    {
        if (dialog_size_trace_once(id))
            rt_log("[dialog-size-skip] DLOG %04x invalid DITL count=%u ptr=%08x\n", id, count, elements);
        return;
    }

    int left = (int16_t)rd16(object + 0x0C);
    int top = (int16_t)rd16(object + 0x0E);
    int right = (int16_t)rd16(object + 0x10);
    int bottom = (int16_t)rd16(object + 0x12);
    int width = right - left, height = bottom - top;
    if (width <= 0 || height <= 0 || width > 8192 || height > 8192)
    {
        if (dialog_size_trace_once(id))
            rt_log("[dialog-size-skip] DLOG %04x invalid bounds %d,%d,%d,%d items=%u\n",
                   id, left, top, right, bottom, count);
        return;
    }

    int new_width = scale_dialog_coord(width, percent);
    int new_height = scale_dialog_coord(height, percent);
    int new_left = left - (new_width - width) / 2;
    int new_top = top - (new_height - height) / 2;
    int new_right = new_left + new_width;
    int new_bottom = new_top + new_height;

    wr16(object + 0x0C, (uint16_t)(int16_t)new_left);
    wr16(object + 0x0E, (uint16_t)(int16_t)new_top);
    wr16(object + 0x10, (uint16_t)(int16_t)new_right);
    wr16(object + 0x12, (uint16_t)(int16_t)new_bottom);

    for (unsigned i = 0; i < sizeof dialog_blit_scales / sizeof dialog_blit_scales[0]; ++i)
        if (dialog_blit_scales[i].object == object)
            dialog_blit_scales[i].geometry = (uint16_t)percent;

    int first_before[4] = {0, 0, 0, 0}, first_after[4] = {0, 0, 0, 0};
    int last_before[4] = {0, 0, 0, 0}, last_after[4] = {0, 0, 0, 0};
    for (uint32_t i = 0; i < count; ++i)
    {
        uint32_t element = elements + i * 0x28u;
        int before[4], after[4];
        unsigned k = 0;
        for (uint32_t off = 0x14; off <= 0x1A; off += 2, ++k)
        {
            before[k] = (int16_t)rd16(element + off);
            after[k] = scale_dialog_coord(before[k], percent);
            wr16(element + off, (uint16_t)(int16_t)after[k]);
        }
        if (i == 0)
            for (k = 0; k < 4; ++k) first_before[k] = before[k], first_after[k] = after[k];
        if (i + 1 == count)
            for (k = 0; k < 4; ++k) last_before[k] = before[k], last_after[k] = after[k];
    }

    /* One compact line per dialog ID: report bounds and edge-item coordinates. */
    if (dialog_size_trace_once(id))
        rt_log("[dialog-size] DLOG %04x %d%% bounds %d,%d,%d,%d -> %d,%d,%d,%d items=%u first=%d,%d,%d,%d->%d,%d,%d,%d last=%d,%d,%d,%d->%d,%d,%d,%d\n",
               id, percent, left, top, right, bottom, new_left, new_top, new_right, new_bottom, count,
               first_before[0], first_before[1], first_before[2], first_before[3],
               first_after[0], first_after[1], first_after[2], first_after[3],
               last_before[0], last_before[1], last_before[2], last_before[3],
               last_after[0], last_after[1], last_after[2], last_after[3]);
}

static uint16_t dialog_trace_id_for_object(uint32_t object)
{
    if (!object)
        return 0xFFFFu;
    for (unsigned i = 0; i < sizeof dialog_blit_scales / sizeof dialog_blit_scales[0]; ++i)
        if (dialog_blit_scales[i].object == object)
            return dialog_blit_scales[i].id;
    return 0xFFFFu;
}

uint16_t pe_dialog_resource_id(uint32_t object)
{
    return dialog_trace_id_for_object(object);
}

/* These checkpoints bracket Nova's indirect dialog callback. Keep the trace
 * bounded: the dispatcher is shared by every modal dialog and runs often. */
static void dialog_dispatch_enter_hook(Guest* g)
{
    static unsigned traces;
    if (traces >= 24)
        return;
    uint32_t active = rd32(0x864F40u);
    uint32_t object = g->ebp ? g->ebp : active;
    uint16_t id = dialog_trace_id_for_object(object);
    if (id != 0x03EA && id != 0x03F9)
        return;
    uint32_t callback = object ? rd32(object + 0x34u) : 0;
    rt_log("[dialog-dispatch-enter] id=%04x active=%08x frame=%08x callback=%08x esp=%08x\n",
           id, active, g->ebp, callback, g->esp);
    ++traces;
}

static void dialog_dispatch_return_hook(Guest* g)
{
    static unsigned traces;
    if (traces >= 24)
        return;
    uint32_t active = rd32(0x864F40u);
    uint32_t object = g->ebp ? g->ebp : active;
    uint16_t id = dialog_trace_id_for_object(object);
    if (id != 0x03EA && id != 0x03F9)
        return;
    rt_log("[dialog-dispatch-return] id=%04x active=%08x frame=%08x callback_result=%u eax=%08x\n",
           id, active, g->ebp, (unsigned)(g->eax & 0xFFu), g->eax);
    ++traces;
}


#define CE_SCALE 0x00BEC168u
#define CE_SCALED 0x00BEC170u
#define HUD_SCALE 0x00BEC800u /* unused page slack after .p_bss */
#define HUD_SCALED 0x00BEC808u

typedef struct ScaleSave { double scale; uint8_t scaled; int on; } ScaleSave;
static ScaleSave hud_load_save, hud_text_save;

static void hud_swap_in(ScaleSave* s)
{
    if (s->on)
        return;
    memcpy(&s->scale, GUEST_PTR(CE_SCALE), 8);
    s->scaled = *(uint8_t*)GUEST_PTR(CE_SCALED);
    s->on = 1;
    memcpy(GUEST_PTR(CE_SCALE), GUEST_PTR(HUD_SCALE), 8);
    *(uint8_t*)GUEST_PTR(CE_SCALED) = *(uint8_t*)GUEST_PTR(HUD_SCALED);
}

static void hud_swap_out(ScaleSave* s)
{
    if (!s->on)
        return;
    memcpy(GUEST_PTR(CE_SCALE), &s->scale, 8);
    *(uint8_t*)GUEST_PTR(CE_SCALED) = s->scaled;
    s->on = 0;
}

/* Before CE's status-bar scaling setup runs. */
static void hud_init(Guest* g)
{
    (void)g;
    double hud = (double)shell_hud_scale();
    memcpy(GUEST_PTR(HUD_SCALE), &hud, 8);
    *(uint8_t*)GUEST_PTR(HUD_SCALED) = hud < 0.999 || hud > 1.001;
    wr32(0x0088C020u, (uint32_t)(194.0 * hud + 0.5));
    rt_log("[hud-scale] HUD %.2f, independent of menus\\n", hud);
}

/* The interface layout and status-bar picture. */
static void hud_load_enter(Guest* g) { (void)g; hud_swap_in(&hud_load_save); }
static void hud_load_leave(Guest* g) { (void)g; hud_swap_out(&hud_load_save); }

/* TextSize is shared: swap only for calls from the status bar's code. */
static void hud_text_enter(Guest* g)
{
    uint32_t from = rd32(g->esp);
    if (from >= 0x0045D000u && from < 0x00462000u)
        hud_swap_in(&hud_text_save);
}
static void hud_text_leave(Guest* g) { (void)g; hud_swap_out(&hud_text_save); }

static void install_dialog_scale_hook(void)
{
    rt_hook_dialog_created = dialog_created_hook;
    rt_hook_dialog_dispatch_enter = dialog_dispatch_enter_hook;
    rt_hook_dialog_dispatch_return = dialog_dispatch_return_hook;
    rt_hook_hud_init = hud_init;
    rt_hook_hud_load_enter = hud_load_enter;
    rt_hook_hud_load_leave = hud_load_leave;
    rt_hook_hud_text_enter = hud_text_enter;
    rt_hook_hud_text_leave = hud_text_leave;
    rt_log("[recomp] CE r4 in-game dialog and independent HUD scale hooks installed\\n");
}
#endif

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
#if !defined(XI_SPLIT) && defined(EV_HOOK_NEAREST_MAP)
    install_nearest_map_hooks();
#endif
#if !defined(XI_SPLIT) && defined(EV_HOOK_DIALOG_SCALE)
    install_dialog_scale_hook();
#endif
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
