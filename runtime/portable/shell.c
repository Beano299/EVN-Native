/* The shell (shell.h): what the runtime adds to EV Nova, drawn in software into each frame before it
 * goes to the window, in the game's own style.
 *
 * - Which screen is up: at each Flip, the return addresses on the game's stack (CE r4's code; any
 *   other build gets none of this, and its frames go to the window as they are).
 * - The side panel: when the screen is wide enough, the game is told of a screen narrower by its
 *   status bar's width. In space its picture goes on the right and the panel fills the left, so the
 *   ship is at the screen's center: the status bar's frame, mirrored, around shortcuts that press the
 *   keys the player has bound. Elsewhere the picture is centered.
 * - Settings and Controls: two buttons, at the bottom of the status bar in space and at the main
 *   menu's bottom right. Their panels pause the game: its clock stops, and the panel runs its own
 *   loop inside the Flip, pumping the window's events, until it closes.
 *
 * The look comes from the game's data: cölr 128 (the menu's and the buttons' colors and fonts) and
 * ïntf 128 (the status bar's), the last found in Nova Files and then Nova Plug-ins, as the game
 * loads them, so a TC's or a plug-in's own win. The player's settings are in settings.json, beside
 * the game's folder (EVN_SETTINGS: another file). EVN_SIDE_PANEL=0 or 1 overrides the setting. */
#include <SDL3/SDL.h>
#include <ctype.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <limits.h>
#ifndef PATH_MAX
#define PATH_MAX 4096
#endif
#ifndef _WIN32
#include <errno.h>
#include <sys/stat.h>
#include <unistd.h>
#endif

#include "evn.h"
#include "fonts.h"
#include "gthread.h"
#include "gdi.h"
#include "input.h"
#include "k32.h"
#include "plat.h"
#include "pe.h"
#include "shell.h"
#include "user32.h"
#include "vfile.h"
#include "vfs.h"
#include "evn_blue.h"

#define CE_R4 0x67101812u /* rt_image_timestamp of EV Nova.exe, Community Edition r4 */

enum
{
    SCR_NONE,
    SCR_MENU,  /* the main menu and its dialogs */
    SCR_PLAY,  /* the game: space, and what opens from it */
    SCR_OTHER, /* the splash, the intro, loading */
};

enum
{
    M_NONE,
    M_SETTINGS,
    M_CONTROLS,
    M_PLUGINS,
};

/* the widgets' ids */
enum
{
    W_NONE,
    W_SETTINGS,
    W_CONTROLS,
    W_CLOSE,
    W_OPT_FULL,
    W_OPT_SIDE,
    W_OPT_SOUND,
    W_OPT_ENHANCED,
    W_OPT_EFFECTS,
    W_OPT_HUD_REPORT,
    W_OPT_DIALOG_REPORT,
    W_OPT_MENU_MINUS,
    W_OPT_MENU_PLUS,
    W_MODAL, /* the panel itself: takes the clicks between its widgets */
    W_PLUG_LOAD,
    W_PLUG_UNLOAD,
    W_PL_APPLY,
    W_PL_FOLDER,
    W_PL_PREV,
    W_PL_NEXT,
    W_SHORT,           /* + the shortcut's index */
    W_PL_ROW = W_SHORT + 32, /* + the plug-in's index */
};

/* --- the game's keys (CE r4): its Set Keys table, a DIK code (PC set-1 scan code) each ---------- */
typedef struct KeySlot
{
    uint32_t at;
    const char* name;
} KeySlot;

static const KeySlot SHORTCUTS[] = {
    { 0x5914F8, "Map" },          { 0x591536, "Missions" }, { 0x591518, "Player Info" }, { 0x5914EE, "Hail" },
    { 0x5914F0, "Land" },         { 0x591502, "Jump" },     { 0x591506, "Board" },
};
#define N_SHORTCUTS (int)(sizeof SHORTCUTS / sizeof SHORTCUTS[0])

static const KeySlot CONTROLS[] = {
    { 0x5914EA, "Fire primary" },     { 0x5914EC, "Fire secondary" },  { 0x5914E6, "Next secondary" },
    { 0x5914E8, "Weapon safety" },    { 0x5914FA, "Cycle targets" },   { 0x5914F4, "Approach target" },
    { 0x5914EE, "Hail" },             { 0x5914F0, "Land" },            { 0x591506, "Board" },
    { 0x591504, "Jettison cargo" },   { 0x5914F8, "Map" },             { 0x5914FE, "Hyperspace mode" },
    { 0x591500, "Next destination" }, { 0x591502, "Jump" },            { 0x591518, "Player info" },
    { 0x591536, "Mission info" },     { 0x591546, "Escorts: attack" }, { 0x591548, "Escorts: defend" },
    { 0x59154A, "Escorts: hold" },    { 0x59154C, "Escorts: recall" },
};
#define N_CONTROLS (int)(sizeof CONTROLS / sizeof CONTROLS[0])

/* --- state ------------------------------------------------------------------------------------- */
typedef struct Wid
{
    int id, x, y, w, h;
} Wid;

static struct
{
    int on;      /* CE r4: the shell is up */
    float ui;    /* the game's ddraw.ini ui_scale: dialogs and game fonts */
    float shell_ui; /* Android shell/HUD scale, kept independent of the game's dialogs */
    int sb;      /* the status bar's width: round(194 * ui) */
    int side;    /* the side panel's width (reserved off the game's screen), 0: none */
    int screen;
    char settings[1024];
    char presentation[1024];
    int set_side, set_mute; /* the player's settings */
    int game_menu_scale; /* original in-game dialogs, percent */
    int presentation_enhanced, presentation_effects;
    int side_at_start;
    float zoom;      /* the screen's pixels to one of the game's (user32_set_zoom) */

    /* the look */
    uint32_t btn_up, btn_down, btn_grey, menu1, menu2, list_text, list_bg, list_hi, bright, dim;
    uint32_t game_btn_up, game_btn_down, game_btn_grey;
    uint32_t game_menu1, game_menu2, game_list_text, game_list_bg, game_list_hi, game_bright, game_dim;
    char menu_font[64], btn_font[64], intf_font[64];
    int menu_font_sz, btn_font_sz, intf_font_sz, intf_sub_sz;
    int16_t menu_btn[12];

    /* the last frame of the game's, and the canvas made of it */
    uint32_t* last;
    int lw, lh;
    size_t lcap;
    uint32_t* cv;
    int cw, ch;
    size_t ccap;
    int16_t status_pict;  /* ïntf 128's status bar background */
    uint32_t* strip;      /* that PICT at ui_scale (sb x strip_h), for the side panel */
    int strip_h, have_strip;
    /* art with nothing to repeat below its boxes (EV Classic's, 547 tall): on a taller screen its last
     * box is stretched to the bottom, both sides. A row just inside its bottom edge, and the edge's
     * rows; stretch_in < 0: not this kind of art */
    int stretch_in, stretch_edge, stretch_end;

    Wid wid[64];
    int nwid;
    int hover, press, modal, in_modal;
    unsigned took, game_down; /* the mouse buttons whose down we took, and those the game got */
    int (*prev_key)(int scancode, int mods, int down);
} sh;

static unsigned hud_diag_red_candidates, hud_diag_bright_red_preserved, hud_diag_recoloured;
static int hud_diag_strip_w, hud_diag_strip_h;
static unsigned hud_diag_frames;
static unsigned dialog_diag_id, dialog_diag_items, dialog_diag_red, dialog_diag_cyan;
static int dialog_diag_width, dialog_diag_height, dialog_diag_depth;
static unsigned dialog_diag_changes;
static uint32_t dialog_diag_object;
static unsigned dialog_diag_item_red[256], dialog_diag_item_cyan[256];
static unsigned dialog_diag_item_red_min[256], dialog_diag_item_red_max[256];
static unsigned dialog_diag_item_cyan_min[256], dialog_diag_item_cyan_max[256];
static int dialog_diag_item_rect[256][4];
static uint32_t dialog_diag_item_type[256];
static uint32_t dialog_diag_item_header[256][6];
static unsigned char dialog_diag_item_valid[256];
static unsigned char dialog_diag_item_sampled[256];

/* A small independent enlargement for the Android Settings and Controls panels. */
static float modal_scale = 1.0f;
static int R(float v) { return (int)lroundf(v * sh.shell_ui * modal_scale); }

static void copy_dialog_diagnostic_report(void)
{
    char report[4096];
    size_t used = (size_t)snprintf(report, sizeof report,
        "EVN-Native in-game dialog diagnostics\\n"
        "Dialog resource ID: %u\\n"
        "Dialog stack depth: %d\\n"
        "Dialog bounds: %d x %d\\n"
        "DITL items: %u\\n"
        "Selection/pixel changes observed: %u\\n"
        "Enhancement: %s\\n"
        "Per-item samples (index type x,y widthxheight red cyan red-min red-max cyan-min cyan-max raw0 raw4 raw8 rawC raw10 raw1C):\\n",
        dialog_diag_id, dialog_diag_depth, dialog_diag_width, dialog_diag_height,
        dialog_diag_items, dialog_diag_changes,
        sh.presentation_enhanced ? "ON" : "OFF");
    for (unsigned i = 0; i < dialog_diag_items && i < 256u && used < sizeof report; ++i)
        if (dialog_diag_item_valid[i])
        {
            int n = snprintf(report + used, sizeof report - used,
                "%u %08x %d,%d %dx%d %u %u %u %u %u %u %08x %08x %08x %08x %08x %08x\\n", i,
                dialog_diag_item_type[i], dialog_diag_item_rect[i][0], dialog_diag_item_rect[i][1],
                dialog_diag_item_rect[i][2], dialog_diag_item_rect[i][3],
                dialog_diag_item_red[i], dialog_diag_item_cyan[i],
                dialog_diag_item_red_min[i], dialog_diag_item_red_max[i],
                dialog_diag_item_cyan_min[i], dialog_diag_item_cyan_max[i],
                dialog_diag_item_header[i][0], dialog_diag_item_header[i][1],
                dialog_diag_item_header[i][2], dialog_diag_item_header[i][3],
                dialog_diag_item_header[i][4], dialog_diag_item_header[i][5]);
            if (n < 0 || (size_t)n >= sizeof report - used)
                break;
            used += (size_t)n;
        }
    if (SDL_SetClipboardText(report) == 0)
        SDL_ShowSimpleMessageBox(SDL_MESSAGEBOX_INFORMATION,
            "Dialog diagnostics copied", "The in-game dialog report is on the clipboard. Paste it into your ChatGPT chat.", NULL);
    else
        SDL_ShowSimpleMessageBox(SDL_MESSAGEBOX_WARNING,
            "Dialog diagnostics", "Could not copy the report to the clipboard on this device.", NULL);
}

static void copy_hud_diagnostic_report(void)
{
    char report[768];
    snprintf(report, sizeof report,
        "EVN-Native HUD diagnostics\n"
        "Screen: %s\n"
        "Presentation enhanced: %s\n"
        "Status strip: %d x %d\n"
        "Frames sampled: %u\n"
        "Dark red candidates: %u\n"
        "Bright red preserved: %u\n"
        "Pixels recoloured: %u\n"
        "Status artwork PICT id: %d\n"
        "Decoded status artwork: %s (%d x %d)\n",
        sh.screen == SCR_PLAY ? "gameplay" : "not gameplay",
        sh.presentation_enhanced ? "yes" : "no",
        hud_diag_strip_w, hud_diag_strip_h, hud_diag_frames,
        hud_diag_red_candidates, hud_diag_bright_red_preserved,
        hud_diag_recoloured, sh.status_pict,
        sh.have_strip ? "yes" : "no", sh.sb, sh.strip_h);
    if (SDL_SetClipboardText(report) == 0)
        SDL_ShowSimpleMessageBox(SDL_MESSAGEBOX_INFORMATION,
            "HUD diagnostics copied", "The HUD report is on the clipboard. Paste it into your ChatGPT chat.", NULL);
    else
        SDL_ShowSimpleMessageBox(SDL_MESSAGEBOX_WARNING,
            "HUD diagnostics", "Could not copy the report to the clipboard on this device.", NULL);
}

/* --- settings.json ------------------------------------------------------------------------------- */
/* a file as text (a zip's member too), NUL-terminated */
static char* read_file(const char* path, size_t* n)
{
    size_t len = 0;
    unsigned char* d = vf_load(path, &len);
    char* s = d ? (char*)realloc(d, len + 1) : NULL;
    if (!s)
    {
        free(d);
        return NULL;
    }
    s[len] = 0;
    if (n)
        *n = len;
    return s;
}

/* where "key"'s value starts in the text, or NULL */
static const char* json_value(const char* text, const char* key)
{
    char q[80];
    snprintf(q, sizeof q, "\"%s\"", key);
    const char* p = text ? strstr(text, q) : NULL;
    if (!p)
        return NULL;
    p += strlen(q);
    while (*p == ' ' || *p == '\t' || *p == ':' || *p == '\r' || *p == '\n')
        ++p;
    return p;
}

/* "key": true/false in the text, or dflt */
static int json_bool(const char* text, const char* key, int dflt)
{
    const char* p = json_value(text, key);
    return !p ? dflt : !strncmp(p, "true", 4) ? 1 : !strncmp(p, "false", 5) ? 0 : dflt;
}

/* "key": a number in the text, or dflt */
static float json_num(const char* text, const char* key, float dflt)
{
    const char* p = json_value(text, key);
    char* end;
    float v = p ? strtof(p, &end) : 0.0f;
    return p && end != p ? v : dflt;
}

/* the file with "key" set: its value replaced, or the key added; the rest kept as it is (the
 * launcher keeps its own settings in the same file) */
static void json_save_bool_file(const char* path, const char* key, int v)
{
    char* old = read_file(path, NULL);
    const char* text = old && strchr(old, '{') ? old : "{\n}\n";
    char q[80];
    snprintf(q, sizeof q, "\"%s\"", key);
    size_t n = strlen(text) + 128;
    char* out = (char*)malloc(n);
    const char* p = strstr(text, q);
    if (p)
    {
        const char* v0 = p + strlen(q);
        while (*v0 == ' ' || *v0 == '\t' || *v0 == ':')
            ++v0;
        const char* v1 = v0;
        while (isalpha((unsigned char)*v1))
            ++v1;
        snprintf(out, n, "%.*s%s%s", (int)(v0 - text), text, v ? "true" : "false", v1);
    }
    else
    {
        const char* end = strrchr(text, '}');
        const char* last = end; /* the last value before it: a comma after it */
        while (last > text && (last[-1] == ' ' || last[-1] == '\n' || last[-1] == '\r' || last[-1] == '\t'))
            --last;
        int comma = last > text && last[-1] != '{';
        snprintf(out, n, "%.*s%s\n  %s: %s\n%s", (int)(last - text), text, comma ? "," : "", q, v ? "true" : "false", end);
    }
    FILE* f = fopen(path, "wb");
    if (f)
    {
        fputs(out, f);
        fclose(f);
    }
    else
        rt_log("[shell] cannot write %s\n", path);
    free(out);
    free(old);
}


/* Save an integer setting without disturbing the launcher's other JSON values. */
static void json_save_int_file(const char* path, const char* key, int v)
{
    char* old = read_file(path, NULL);
    const char* text = old && strchr(old, '{') ? old : "{\n}\n";
    char q[80];
    snprintf(q, sizeof q, "\"%s\"", key);
    size_t n = strlen(text) + 128;
    char* out = (char*)malloc(n);
    const char* p = strstr(text, q);
    if (p)
    {
        const char* v0 = p + strlen(q);
        while (*v0 == ' ' || *v0 == '\t' || *v0 == ':')
            ++v0;
        const char* v1 = v0;
        if (*v1 == '-' || *v1 == '+')
            ++v1;
        while (isdigit((unsigned char)*v1))
            ++v1;
        snprintf(out, n, "%.*s%d%s", (int)(v0 - text), text, v, v1);
    }
    else
    {
        const char* end = strrchr(text, '}');
        const char* last = end;
        while (last > text && (last[-1] == ' ' || last[-1] == '\n' || last[-1] == '\r' || last[-1] == '\t'))
            --last;
        int comma = last > text && last[-1] != '{';
        snprintf(out, n, "%.*s%s\n  %s: %d\n%s", (int)(last - text), text, comma ? "," : "", q, v, end);
    }
    FILE* f = fopen(path, "wb");
    if (f)
    {
        fputs(out, f);
        fclose(f);
    }
    else
        rt_log("[shell] cannot write %s\n", path);
    free(out);
    free(old);
}

static void json_save_bool(const char* key, int v)
{
    json_save_bool_file(sh.settings, key, v);
}

/* --- the game's look: cölr 128 and ïntf 128 from its .rez files ----------------------------------- */
static uint32_t be32(const unsigned char* p) { return (uint32_t)p[0] << 24 | (uint32_t)p[1] << 16 | (uint32_t)p[2] << 8 | p[3]; }
static int16_t be16(const unsigned char* p) { return (int16_t)(p[0] << 8 | p[1]); }
static uint32_t le32(const unsigned char* p) { return (uint32_t)p[3] << 24 | (uint32_t)p[2] << 16 | (uint32_t)p[1] << 8 | p[0]; }

/* A Nova .rez file ("BRGR"): little-endian entries, then a big-endian map of types and ids. The
 * resource's bytes (malloc'd) and its size, or NULL. */
static unsigned char* rez_get(const char* path, const unsigned char type[4], int16_t id, uint32_t* size)
{
    VfFile* f = vf_open(path, PLAT_READ); /* a .rez file, or one in a zip */
    if (!f)
        return NULL;
    unsigned char h[24], *ent = NULL, *map = NULL, *out = NULL;
    if (vf_read(f, h, 24) != 24 || memcmp(h, "BRGR", 4))
        goto done;
    uint32_t base = le32(h + 16), n = le32(h + 20);
    if (!n || n > 1000000)
        goto done;
    ent = (unsigned char*)malloc((size_t)n * 12);
    if (!ent || vf_read(f, ent, n * 12) != (int64_t)n * 12)
        goto done;
    uint32_t mo = le32(ent + (n - 1) * 12), msz = le32(ent + (n - 1) * 12 + 4);
    if (msz < 8 || msz > (64u << 20) || vf_seek(f, mo, 0) < 0)
        goto done;
    map = (unsigned char*)malloc(msz);
    if (!map || vf_read(f, map, msz) != msz)
        goto done;
    uint32_t tl = be32(map), ntypes = be32(map + 4);
    for (uint32_t t = 0; t < ntypes && tl + 12 * (t + 1) <= msz; ++t)
    {
        const unsigned char* te = map + tl + 12 * t;
        if (memcmp(te, type, 4))
            continue;
        uint32_t rl = be32(te + 4), cnt = be32(te + 8);
        for (uint32_t r = 0; r < cnt && rl + 266 * (r + 1) <= msz; ++r)
        {
            const unsigned char* re = map + rl + 266 * r;
            if (be16(re + 8) != id)
                continue;
            uint32_t idx = be32(re) - base;
            if (idx >= n)
                goto done;
            uint32_t off = le32(ent + idx * 12), sz = le32(ent + idx * 12 + 4);
            /* Main-menu and animation PICTs in community editions can exceed 1 MiB. */
            out = sz && sz < (16u << 20) ? (unsigned char*)malloc(sz) : NULL;
            if (out && (vf_seek(f, off, 0) < 0 || vf_read(f, out, sz) != sz))
                free(out), out = NULL;
            if (out)
                *size = sz;
            goto done;
        }
    }
done:
    free(map);
    free(ent);
    vf_close(f);
    return out;
}

/* A PICT (version 2) with a DirectBitsRect: the status bar's art, 16 or 32 bits a pixel, PackBits
 * rows. 0x00RRGGBB pixels (malloc'd), or NULL for anything else (QuickTime-compressed, indexed). */
static uint32_t* pict_decode(const unsigned char* d, uint32_t n, int* pw, int* ph)
{
#define NEED(k) \
    if (p + (k) > n) \
        return NULL
    uint32_t p = 10;
    NEED(4);
    if ((uint16_t)be16(d + p) != 0x0011 || (uint16_t)be16(d + p + 2) != 0x02FF)
        return NULL;
    p += 4;
    for (;;)
    {
        p = (p + 1) & ~1u;
        NEED(2);
        unsigned op = (uint16_t)be16(d + p);
        p += 2;
        if (op == 0x0000 || op == 0x001E)
            continue;
        if (op == 0x0C00)
        {
            p += 24;
            continue;
        }
        if (op == 0x0001) /* the clip region: its size counts itself */
        {
            NEED(2);
            p += (uint16_t)be16(d + p);
            continue;
        }
        if (op == 0x00A0)
        {
            p += 2;
            continue;
        }
        if (op == 0x00A1)
        {
            NEED(4);
            p += 4 + (uint16_t)be16(d + p + 2);
            continue;
        }
        if (op != 0x0098 && op != 0x009A)
            return NULL;
        int direct = op == 0x009A;
        NEED((direct ? 4 : 0) + 46);
        if (direct)
            p += 4; /* DirectBitsRect has a baseAddr before its PixMap. */
        int rb = (uint16_t)be16(d + p) & 0x3FFF;
        int t = be16(d + p + 2), l = be16(d + p + 4), b = be16(d + p + 6), r = be16(d + p + 8);
        int pack = (uint16_t)be16(d + p + 12), bits = (uint16_t)be16(d + p + 28), cmps = (uint16_t)be16(d + p + 30);
        p += 46;
        uint32_t palette[256] = { 0 };
        if (!direct && bits <= 8)
        {
            /* PackBitsRect's indexed PixMap carries a QuickDraw ColorTable. */
            NEED(8);
            uint16_t entries = (uint16_t)be16(d + p + 6) + 1;
            p += 8;
            if (!entries || entries > 256)
                return NULL;
            NEED((uint32_t)entries * 8);
            for (unsigned i = 0; i < entries; ++i)
            {
                const unsigned char* ce = d + p + i * 8;
                unsigned index = (uint16_t)be16(ce);
                if (index >= 256)
                    return NULL;
                palette[index] = ((uint32_t)(be16(ce + 2) >> 8) << 16)
                    | ((uint32_t)(be16(ce + 4) >> 8) << 8)
                    | (uint32_t)(be16(ce + 6) >> 8);
            }
            p += (uint32_t)entries * 8;
        }
        NEED(18);
        p += 18; /* source rect, destination rect, transfer mode */
        int w = r - l, h = b - t;
        int minrow = bits == 16 ? w * 2 : bits == 32 ? w * cmps : (w * bits + 7) / 8;
        if (w <= 0 || h <= 0 || w > 4096 || h > 4096 ||
            (bits != 1 && bits != 2 && bits != 4 && bits != 8 && bits != 16 && bits != 32) ||
            rb < minrow || (bits == 32 && (cmps != 3 && cmps != 4)))
            return NULL;
        uint32_t* out = (uint32_t*)malloc((size_t)w * (size_t)h * 4);
        unsigned char* row = (unsigned char*)malloc((size_t)rb);
        if (!out || !row)
        {
            free(out);
            free(row);
            return NULL;
        }
        int unit = bits == 16 ? 2 : 1;
        for (int y = 0; y < h; ++y)
        {
            memset(row, 0, (size_t)rb);
            if (rb < 8 || pack == 1)
            {
                NEED((uint32_t)rb);
                memcpy(row, d + p, (size_t)rb);
                p += (uint32_t)rb;
            }
            else
            {
                NEED(1);
                uint32_t cnt = rb > 250 ? (uint16_t)be16(d + p) : d[p];
                p += rb > 250 ? 2 : 1;
                NEED(cnt);
                uint32_t q = p, end = p + cnt;
                int o = 0;
                while (q < end && o < rb)
                {
                    int f = d[q++];
                    if (f < 128)
                    {
                        int k = (f + 1) * unit;
                        if (q + (uint32_t)k > end || o + k > rb)
                            goto bad;
                        memcpy(row + o, d + q, (size_t)k);
                        q += (uint32_t)k, o += k;
                    }
                    else if (f > 128)
                    {
                        if (q + (uint32_t)unit > end)
                            goto bad;
                        for (int k = 0; k < 257 - f && o + unit <= rb; ++k, o += unit)
                            memcpy(row + o, d + q, (size_t)unit);
                        q += (uint32_t)unit;
                    }
                }
                p = end;
                if (o != rb)
                    goto bad;
            }
            uint32_t* o32 = out + (size_t)y * (size_t)w;
            for (int x = 0; x < w; ++x)
            {
                if (bits == 16)
                {
                    unsigned v = (unsigned)row[2 * x] << 8 | row[2 * x + 1];
                    o32[x] = ((v >> 10 & 31) * 255 / 31) << 16 | ((v >> 5 & 31) * 255 / 31) << 8 | (v & 31) * 255 / 31;
                }
                else if (bits == 32) /* planes: (alpha,) red, green, blue */
                    o32[x] = (uint32_t)row[(cmps - 3) * w + x] << 16 | (uint32_t)row[(cmps - 2) * w + x] << 8 | row[(cmps - 1) * w + x];
                else
                {
                    unsigned bit = (unsigned)x * (unsigned)bits;
                    unsigned shift = 8u - (unsigned)bits - (bit & 7u);
                    unsigned index = (row[bit >> 3] >> shift) & ((1u << bits) - 1u);
                    if (index >= 256)
                        goto bad;
                    o32[x] = palette[index];
                }
            }
        }
        free(row);
        *pw = w, *ph = h;
        return out;
    bad:
        free(row);
        free(out);
        return NULL;
    }
#undef NEED
}

static int name_cmp(const void* a, const void* b) { return strcasecmp(*(char* const*)a, *(char* const*)b); }

/* fn(host path) for each .rez file in a guest folder and the folders in it (zips too), in the order
 * the game loads them (vfs_list: NTFS's, with an edition's plug-ins mounted in it) */
static void each_rez(const char* guest_dir, void (*fn)(const char* path), int depth)
{
    VfsEnt* e;
    int n = vfs_list(guest_dir, &e);
    for (int i = 0; i < n; ++i)
    {
        PlatStat st;
        size_t len = strlen(e[i].name);
        if (e[i].name[0] == '.' || !vf_stat(e[i].host, &st))
            continue;
        if (st.is_dir)
        {
            char g[1024];
            snprintf(g, sizeof g, "%s\\%s", guest_dir, e[i].name);
            if (depth < 4)
                each_rez(g, fn, depth + 1);
        }
        else if (len > 4 && !strcasecmp(e[i].name + len - 4, ".rez"))
            fn(e[i].host);
    }
    if (n > 0)
        vfs_list_free(e, n);
}

static const unsigned char T_COLR[4] = { 'c', 0x9A, 'l', 'r' }; /* cölr, in Mac Roman */
static const unsigned char T_INTF[4] = { 0x95, 'n', 't', 'f' }; /* ïntf */

static void cstr(char* out, const unsigned char* p, int n)
{
    int i = 0;
    for (; i < n - 1 && p[i]; ++i)
        out[i] = (char)p[i];
    out[i] = 0;
}

static void look_from(const char* path)
{
    uint32_t n;
    unsigned char* c = rez_get(path, T_COLR, 128, &n);
    if (c && n >= 224)
    {
        sh.btn_up = be32(c), sh.btn_down = be32(c + 4), sh.btn_grey = be32(c + 8);
        cstr(sh.menu_font, c + 12, 64);
        sh.menu_font_sz = be16(c + 76);
        sh.menu1 = be32(c + 78), sh.menu2 = be32(c + 82);
        for (int i = 0; i < 12; ++i)
            sh.menu_btn[i] = be16(c + 114 + 2 * i);
        sh.list_text = be32(c + 142), sh.list_bg = be32(c + 146), sh.list_hi = be32(c + 150);
        cstr(sh.btn_font, c + 158, 64);
        sh.btn_font_sz = be16(c + 222);
        rt_log("[shell] cölr 128 from %s\n", path);
    }
    free(c);
    unsigned char* t = rez_get(path, T_INTF, 128, &n);
    if (t && n >= 0xA6)
    {
        sh.bright = be32(t), sh.dim = be32(t + 4);
        cstr(sh.intf_font, t + 0x60, 64);
        sh.intf_font_sz = be16(t + 0xA0), sh.intf_sub_sz = be16(t + 0xA2);
        sh.status_pict = be16(t + 0xA4);
        rt_log("[shell] ïntf 128 from %s\n", path);
    }
    free(t);
}

static const unsigned char T_PICT[4] = { 'P', 'I', 'C', 'T' };
static unsigned char* g_pict;
static uint32_t g_pict_n;
/* Original silver status artwork retained for the left HUD panel. */
static uint32_t* left_strip;
static int left_strip_h;

static void pict_from(const char* path)
{
    uint32_t n;
    /* Nova Graphics 3 includes PICT 706: the blue/cyan status-bar artwork.
     * Use it for EVN Enhanced when present; leave the edition's own PICT
     * untouched as the fallback and as the original profile. */
    int16_t id = sh.presentation_enhanced ? 706 : sh.status_pict;
    unsigned char* d = rez_get(path, T_PICT, id, &n);
    if (d)
    {
        free(g_pict);
        g_pict = d, g_pict_n = n;
    }
}

static void pict_original_from(const char* path)
{
    uint32_t n;
    unsigned char* d = rez_get(path, T_PICT, sh.status_pict, &n);
    if (d)
    {
        free(g_pict);
        g_pict = d, g_pict_n = n;
    }
}

/* the status bar's art, mirrored, for the side panel: PICT ïntf names, at ui_scale */
static char g_files_guest[300], g_plugins_guest[300];
static char g_pilots_guest[512];
/* the game's data files, then the plug-ins chosen (a TC's: g_files_guest and g_plugins_guest) */
static void each_game_rez(const char* game_guest, void (*fn)(const char* path))
{
    static const char* const FOLDERS[] = { "Nova Files", "Nova Plug-ins" };
    for (int i = 0; i < 2; ++i)
    {
        char g[300];
        const char* at = i ? g_plugins_guest : g_files_guest;
        snprintf(g, sizeof g, "%s\\%s", at[0] ? at : game_guest, FOLDERS[i]);
        each_rez(g, fn, 0);
    }
}

static int dark(uint32_t p) { return ((p >> 16) & 255) + ((p >> 8) & 255) + (p & 255) < 60; }

/* Keep the keyboard shortcut through nested title dialogs such as New Pilot. */
#if defined(__ANDROID__)
static int title_menu_active;
#endif

/* Recolour dark red interface fills in the status-bar artwork. Bright red
 * symbols (ships, radar contacts and other artwork) remain original. */
static uint32_t enhanced_strip_pixel(uint32_t p)
{
    if (!sh.presentation_enhanced)
        return p;
    unsigned r = (p >> 16) & 255u, g = (p >> 8) & 255u, b = p & 255u;
    if (r > 28u && r > g + 18u && r > b + 20u)
    {
        unsigned lum = (r * 3u + g * 5u + b * 2u) / 10u;
        if (r >= 176u)
        {
            /* Bright red ship/radar target marks should stand out clearly
             * against the dark HUD. Drive cyan brightness from the original
             * red channel (not weighted luminance, which made red marks dim). */
            unsigned nr = r / 16u;
            unsigned ng = r * 3u / 5u + 75u;
            unsigned nb = r * 3u / 4u + 78u;
            if (ng > 235u) ng = 235u;
            if (nb > 255u) nb = 255u;
            return (nr << 16) | (ng << 8) | nb;
        }
        unsigned nr = lum / 9u, ng = lum / 2u, nb = lum < 150u ? lum + 65u : 215u;
        return (nr << 16) | (ng << 8) | nb;
    }
    return p;
}

/* Keep the live radar square's artwork intact. Below it, use the same blue
 * conversion for every red interface shade: panel fills and target markers
 * should read as one coherent treatment, not two different blues. */
static uint32_t enhanced_game_hud_pixel(uint32_t p, int y)
{
    if (!sh.presentation_enhanced)
        return p;
    if (y < R(190))
        return enhanced_strip_pixel(p);
    unsigned r = (p >> 16) & 255u, g = (p >> 8) & 255u, b = p & 255u;
    if (r > 28u && r > g + 18u && r > b + 20u)
    {
        unsigned lum = (r * 3u + g * 5u + b * 2u) / 10u;
        unsigned nr = lum / 9u, ng = lum / 2u, nb = lum < 150u ? lum + 65u : 215u;
        return (nr << 16) | (ng << 8) | nb;
    }
    return p;
}

/* the art's last box, found down its middle column from the bottom: the edge (lit), then black inside */
static void find_stretch(void)
{
    sh.stretch_in = -1;
    if (!sh.have_strip || sh.strip_h - R(552) >= R(48)) /* Nova's: a pattern below the boxes */
        return;
    const uint32_t* col = sh.strip + sh.sb / 2;
    int y = sh.strip_h - 1, lo = sh.strip_h - R(80) > 0 ? sh.strip_h - R(80) : 0;
    while (y > lo && dark(col[(size_t)y * (size_t)sh.sb])) /* black below the box, if any */
        --y;
    int end = y + 1;
    while (y > lo && !dark(col[(size_t)y * (size_t)sh.sb]))
        --y;
    if (y <= lo || end - (y + 1) > R(16))
        return;
    sh.stretch_in = y, sh.stretch_edge = y + 1, sh.stretch_end = end;
}

static void load_status_art(const char* game_guest)
{
    free(sh.strip);
    sh.strip = NULL;
    free(left_strip);
    left_strip = NULL;
    left_strip_h = 0;
    sh.have_strip = 0;
    sh.strip_h = 0;
    sh.stretch_in = -1; /* (sh starts zeroed: row 0 would be a box) */
    /* EVN Enhanced uses Nova's existing blue PICT 706 where available.
     * If an edition has no blue variant, retain its own status-bar artwork. */
    free(g_pict);
    g_pict = NULL;
    g_pict_n = 0;
    each_game_rez(game_guest, pict_from);
    if (!g_pict && sh.presentation_enhanced)
        each_game_rez(game_guest, pict_original_from);
    int w = 0, h = 0;
    uint32_t* px = g_pict ? pict_decode(g_pict, g_pict_n, &w, &h) : NULL;
    free(g_pict);
    g_pict = NULL;
    if (!px)
    {
        rt_log("[shell] PICT %d (the status bar): %s\n", sh.status_pict, w ? "not a kind we read" : "not found");
        return;
    }
    int sw = sh.sb, shh = R((float)h);
    sh.strip = (uint32_t*)malloc((size_t)sw * (size_t)shh * 4);
    for (int y = 0; y < shh; ++y)
        for (int x = 0; x < sw; ++x)
        {
            int sx = (int)((float)x * (float)w / (float)sw), sy = (int)((float)y / sh.shell_ui);
            sh.strip[(size_t)y * (size_t)sw + (size_t)x] = px[(size_t)(sy < h ? sy : h - 1) * (size_t)w + (size_t)(sx < w ? sx : w - 1)];
        }
    free(px);

    /* Keep the left shell panel silver even when the right game HUD uses PICT 706. */
    each_game_rez(game_guest, pict_original_from);
    int original_w = 0, original_h = 0;
    uint32_t* original_px = g_pict ? pict_decode(g_pict, g_pict_n, &original_w, &original_h) : NULL;
    free(g_pict);
    g_pict = NULL;
    g_pict_n = 0;
    if (original_px && original_w > 0 && original_h > 0)
    {
        left_strip_h = R((float)original_h);
        left_strip = (uint32_t*)malloc((size_t)sw * (size_t)left_strip_h * 4);
        if (left_strip)
            for (int y = 0; y < left_strip_h; ++y)
                for (int x = 0; x < sw; ++x)
                {
                    int sx = (int)((float)x * (float)original_w / (float)sw);
                    int sy = (int)((float)y / sh.shell_ui);
                    left_strip[(size_t)y * (size_t)sw + (size_t)x] =
                        original_px[(size_t)(sy < original_h ? sy : original_h - 1) * (size_t)original_w + (size_t)(sx < original_w ? sx : original_w - 1)];
                }
    }
    free(original_px);
    sh.strip_h = shh, sh.have_strip = 1;
    find_stretch();
    rt_log("[shell] PICT %d (the status bar): %d x %d%s\n", sh.status_pict, w, h,
        sh.stretch_in >= 0 ? ", its last box stretched on taller screens" : "");
}

static void apply_presentation_palette(void)
{
#if defined(__ANDROID__)
    gdi_set_evn_theme(sh.presentation_enhanced);
    /* Remap only the edition's menu fill colours. Do not include text colours:
     * white labels and headings must remain white in the enhanced profile. */
    const uint32_t from[4] = { sh.game_menu1, sh.game_menu2, sh.game_list_bg, sh.game_list_hi };
    const uint32_t to[4] = { 0x20C9F5, 0x103653, 0x061629, 0x126A98 };
    gdi_set_evn_palette(from, to, 4);
#endif
    /* Apply one consistent blue/cyan palette to the Android shell controls.
     * These are presentation colours only; game and plug-in bitmaps are untouched. */
    sh.btn_up = sh.presentation_enhanced ? 0x20C9F5 : sh.game_btn_up;
    sh.btn_down = sh.presentation_enhanced ? 0x126A98 : sh.game_btn_down;
    sh.btn_grey = sh.presentation_enhanced ? 0x426477 : sh.game_btn_grey;
    sh.menu1 = sh.presentation_enhanced ? 0x20C9F5 : sh.game_menu1;
    sh.menu2 = sh.presentation_enhanced ? 0x103653 : sh.game_menu2;
    sh.list_text = sh.presentation_enhanced ? 0xFFFFFF : sh.game_list_text;
    sh.list_bg = sh.presentation_enhanced ? 0x061629 : sh.game_list_bg;
    sh.list_hi = sh.presentation_enhanced ? 0x126A98 : sh.game_list_hi;
    sh.bright = sh.presentation_enhanced ? 0xFFFFFF : sh.game_bright;
    sh.dim = sh.presentation_enhanced ? 0xFFFFFF : sh.game_dim;
}

static void load_look(const char* game_guest)
{
    /* Nova's own, should no file have them */
    sh.btn_up = 0xFFFFFF, sh.btn_down = 0x808080, sh.btn_grey = 0x262626;
    sh.menu1 = 0xFF0000, sh.menu2 = 0x800000;
    sh.list_text = 0xFFFFFF, sh.list_bg = 0x000000, sh.list_hi = 0x800000;
    sh.bright = 0xFFFFFF, sh.dim = 0x888888;
    strcpy(sh.menu_font, "Geneva"), strcpy(sh.btn_font, "Charcoal"), strcpy(sh.intf_font, "Geneva");
    sh.menu_font_sz = 9, sh.btn_font_sz = 12, sh.intf_font_sz = 12, sh.intf_sub_sz = 10;
    sh.status_pict = 700;
    static const int16_t BTN[12] = { 349, 400, 344, 464, 345, 528, 555, 401, 581, 464, 580, 528 };
    memcpy(sh.menu_btn, BTN, sizeof BTN);
    each_game_rez(game_guest, look_from);
    /* Preserve the edition's cölr 128 palette so the user can switch
     * between the original look and EVN-Native without restarting. */
    sh.game_btn_up = sh.btn_up;
    sh.game_btn_down = sh.btn_down;
    sh.game_btn_grey = sh.btn_grey;
    sh.game_menu1 = sh.menu1;
    sh.game_menu2 = sh.menu2;
    sh.game_list_text = sh.list_text;
    sh.game_list_bg = sh.list_bg;
    sh.game_list_hi = sh.list_hi;
    sh.game_bright = sh.bright;
    sh.game_dim = sh.dim;
#if defined(__ANDROID__)
    apply_presentation_palette();
#endif
}

/* --- text: stb_truetype in the face fonts.c finds for the game's font names -------------------- */
typedef struct TGlyph
{
    int done, w, h, xoff, yoff, adv;
    unsigned char* bm;
} TGlyph;

typedef struct TFont
{
    GFace* face;
    int px, synth;
    float scale;
    int ascent, descent;
    TGlyph g[128];
    struct TFont* next;
} TFont;

static TFont* g_tfonts;

static TFont* tfont(const char* names, int px, int bold)
{
    int synth = 0;
    GFace* f = font_face(names, bold, &synth);
    for (TFont* t = g_tfonts; t; t = t->next)
        if (t->face == f && t->px == px && t->synth == synth)
            return t;
    TFont* t = (TFont*)calloc(1, sizeof *t);
    t->face = f, t->px = px, t->synth = synth;
    t->scale = stbtt_ScaleForMappingEmToPixels(&f->info, (float)px);
    int a, d, gap;
    stbtt_GetFontVMetrics(&f->info, &a, &d, &gap);
    t->ascent = (int)ceilf((float)a * t->scale), t->descent = (int)ceilf((float)-d * t->scale);
    t->next = g_tfonts;
    g_tfonts = t;
    return t;
}

static TGlyph* tglyph(TFont* t, int c)
{
    if (c < 32 || c > 126)
        c = '?';
    TGlyph* g = &t->g[c];
    if (g->done)
        return g;
    g->done = 1;
    const stbtt_fontinfo* info = &t->face->info;
    int gi = stbtt_FindGlyphIndex(info, c), aw, lsb, x0, y0, x1, y1;
    stbtt_GetGlyphHMetrics(info, gi, &aw, &lsb);
    g->adv = (int)floorf((float)aw * t->scale + 0.5f) + t->synth;
    stbtt_GetGlyphBitmapBox(info, gi, t->scale, t->scale, &x0, &y0, &x1, &y1);
    g->w = x1 - x0, g->h = y1 - y0, g->xoff = x0, g->yoff = y0;
    if (g->w > 0 && g->h > 0)
    {
        g->bm = (unsigned char*)malloc((size_t)(g->w * g->h));
        stbtt_MakeGlyphBitmap(info, g->bm, g->w, g->h, g->w, t->scale, t->scale, gi);
    }
    return g;
}

static int text_w(TFont* t, const char* s)
{
    int w = 0;
    for (; *s; ++s)
        w += tglyph(t, (unsigned char)*s)->adv;
    return w;
}

/* --- drawing into the canvas ---------------------------------------------------------------------- */
static void blend(uint32_t* p, uint32_t c, int a)
{
    if (a <= 0)
        return;
    if (a >= 255)
    {
        *p = c & 0xFFFFFF;
        return;
    }
    uint32_t d = *p;
    int r = (int)(d >> 16 & 255), g = (int)(d >> 8 & 255), b = (int)(d & 255);
    r += ((int)(c >> 16 & 255) - r) * a / 255;
    g += ((int)(c >> 8 & 255) - g) * a / 255;
    b += ((int)(c & 255) - b) * a / 255;
    *p = (uint32_t)r << 16 | (uint32_t)g << 8 | (uint32_t)b;
}

static void fill(int x, int y, int w, int h, uint32_t c, int a)
{
    int x0 = x < 0 ? 0 : x, y0 = y < 0 ? 0 : y, x1 = x + w > sh.cw ? sh.cw : x + w, y1 = y + h > sh.ch ? sh.ch : y + h;
    for (int j = y0; j < y1; ++j)
        for (int i = x0; i < x1; ++i)
            blend(&sh.cv[(size_t)j * (size_t)sh.cw + (size_t)i], c, a);
}

/* the canvas darker, behind a panel */
static void darken(int pct)
{
    for (size_t i = 0, n = (size_t)sh.cw * (size_t)sh.ch; i < n; ++i)
    {
        uint32_t v = sh.cv[i];
        sh.cv[i] = ((v >> 16 & 255) * (uint32_t)pct / 100) << 16 | ((v >> 8 & 255) * (uint32_t)pct / 100) << 8 | (v & 255) * (uint32_t)pct / 100;
    }
}

static uint32_t gray(int v) { v = v < 0 ? 0 : v > 255 ? 255 : v; return (uint32_t)v * 0x010101u; }

static uint32_t shade(uint32_t c, int pct)
{
    int r = (int)(c >> 16 & 255) * pct / 100, g = (int)(c >> 8 & 255) * pct / 100, b = (int)(c & 255) * pct / 100;
    r = r > 255 ? 255 : r, g = g > 255 ? 255 : g, b = b > 255 ? 255 : b;
    return (uint32_t)r << 16 | (uint32_t)g << 8 | (uint32_t)b;
}

/* brushed dark metal, like the status bar's frame: grey with a fixed grain */
static void metal(int x, int y, int w, int h, int base)
{
    for (int j = y; j < y + h; ++j)
        for (int i = x; i < x + w; ++i)
        {
            if (i < 0 || j < 0 || i >= sh.cw || j >= sh.ch)
                continue;
            uint32_t k = (uint32_t)i * 73856093u ^ (uint32_t)j * 19349663u;
            k ^= k >> 13, k *= 0x5BD1E995u, k ^= k >> 15;
            sh.cv[(size_t)j * (size_t)sh.cw + (size_t)i] = gray(base + (int)(k >> 28) - 8);
        }
}

/* a frame in the status bar's manner: black outside, a metal ring lit from the top left, black in */
static void frame(int x, int y, int w, int h, int ring)
{
    fill(x, y, w, h, 0, 255);
    metal(x + 1, y + 1, w - 2, h - 2, 120);
    for (int k = 0; k < ring; ++k)
    {
        uint32_t edge_light = sh.presentation_enhanced ? 0x20C9F5 : 0xFFFFFF;
        fill(x + 1 + k, y + 1 + k, w - 2 - 2 * k, 1, edge_light, 60);
        fill(x + 1 + k, y + 1 + k, 1, h - 2 - 2 * k, edge_light, 60);
        fill(x + 1 + k, y + h - 2 - k, w - 2 - 2 * k, 1, 0, 90);
        fill(x + w - 2 - k, y + 1 + k, 1, h - 2 - 2 * k, 0, 90);
    }
    fill(x + 1 + ring, y + 1 + ring, w - 2 - 2 * ring, h - 2 - 2 * ring, 0, 255);
    if (sh.presentation_enhanced && w > 2 && h > 2)
    {
        /* Keep the metallic outer frame, but give every EVN shell panel a
         * navy face and a crisp cyan inner surround in the enhanced profile. */
        fill(x + 1 + ring, y + 1 + ring, w - 2 - 2 * ring, h - 2 - 2 * ring, 0x061629, 255);
        fill(x + 1 + ring, y + 1 + ring, w - 2 - 2 * ring, 1, 0x20C9F5, 255);
        fill(x + 1 + ring, y + h - 2 - ring, w - 2 - 2 * ring, 1, 0x126A98, 255);
        fill(x + 1 + ring, y + 1 + ring, 1, h - 2 - 2 * ring, 0x20C9F5, 255);
        fill(x + w - 2 - ring, y + 1 + ring, 1, h - 2 - 2 * ring, 0x126A98, 255);
    }
}

/* Resizable EVN-Native information panel. Inspired by the upper/middle/lower
 * construction seen in classic EV UI themes, but drawn entirely from our own palette.
 * The border and header/footer caps stay fixed while the central face absorbs height. */
static void info_panel(int x, int y, int w, int h, int ring)
{
    frame(x, y, w, h, ring);
    if (!sh.presentation_enhanced || w <= R(12) || h <= R(24))
        return;
    /* A continuous, high-contrast cyan/teal outline around every enhanced
     * Settings, Controls and Plug-ins panel. */
    fill(x, y, w, R(2), 0x20C9F5, 255);
    fill(x, y + h - R(2), w, R(2), 0x0B7892, 255);
    fill(x, y, R(2), h, 0x20C9F5, 255);
    fill(x + w - R(2), y, R(2), h, 0x0B7892, 255);
    int inset = ring + 2;
    int left = x + inset, right = x + w - inset;
    int top = y + inset, bottom = y + h - inset;
    int cap = R(30);
    if (cap > (bottom - top) / 3)
        cap = (bottom - top) / 3;
    /* Header cap: brighter at the top, fading into the same navy as the body. */
    for (int j = 0; j < cap; ++j)
    {
        int pct = 30 - j * 18 / (cap > 1 ? cap : 1);
        fill(left, top + j, right - left, 1, 0x0B5275, pct);
    }
    /* A restrained footer cap balances the panel without competing with its text. */
    for (int j = 0; j < cap / 2; ++j)
    {
        int pct = 12 - j * 8 / (cap / 2 > 1 ? cap / 2 : 1);
        fill(left, bottom - cap / 2 + j, right - left, 1, 0x0B5275, pct);
    }
    fill(left + R(5), top + cap, right - left - R(10), 1, 0x16B7E2, 45);
    fill(left + R(5), bottom - cap / 2 - 1, right - left - R(10), 1, 0x16B7E2, 35);
}

static void text_at(TFont* t, int x, int y, const char* s, uint32_t c)
{
    int base = y + t->ascent;
    for (; *s; ++s)
    {
        TGlyph* g = tglyph(t, (unsigned char)*s);
        for (int pass = 0; pass <= t->synth; ++pass)
            for (int j = 0; j < g->h; ++j)
            {
                int py = base + g->yoff + j;
                if (py < 0 || py >= sh.ch)
                    continue;
                for (int i = 0; i < g->w; ++i)
                {
                    int px = x + pass + g->xoff + i;
                    if (px >= 0 && px < sh.cw)
                        blend(&sh.cv[(size_t)py * (size_t)sh.cw + (size_t)px], c, g->bm[j * g->w + i]);
                }
            }
        x += g->adv;
    }
}

static void text_center(TFont* t, int x, int y, int w, int h, const char* s, uint32_t c)
{
    text_at(t, x + (w - text_w(t, s)) / 2, y + (h - t->ascent - t->descent) / 2, s, c);
}

static void wid_add(int id, int x, int y, int w, int h)
{
    if (sh.nwid < (int)(sizeof sh.wid / sizeof sh.wid[0]))
        sh.wid[sh.nwid++] = (Wid){ id, x, y, w, h };
}

static int wid_at(int x, int y)
{
    for (int i = sh.nwid - 1; i >= 0; --i)
    {
        const Wid* w = &sh.wid[i];
        if (x >= w->x && y >= w->y && x < w->x + w->w && y < w->y + w->h)
            return w->id;
    }
    return W_NONE;
}

static void button(int id, int x, int y, int w, int h, const char* label, int red)
{
    int hot = sh.hover == id, down = hot && sh.press == id;
    /* Optional presentation glow stays outside the button's original frame. */
    if (sh.presentation_effects && hot)
    {
        fill(x - 2, y - 2, w + 4, h + 4, sh.menu1, 28);
        fill(x - 1, y - 1, w + 2, h + 2, sh.menu1, 42);
    }
    int ix = x + 3, iy = y + 3, iw = w - 6, ih = h - 6;
    if (sh.presentation_enhanced)
    {
        /* Keep the six title-screen buttons unchanged. Apply the brighter
         * teal/cyan treatment only to the bottom launcher action-bar buttons. */
        int action_bar_button = id == W_SETTINGS || id == W_CONTROLS
            || id == W_PLUG_LOAD || id == W_PLUG_UNLOAD;
        int modal_teal_button = id == W_CLOSE || id == W_OPT_MENU_MINUS
            || id == W_OPT_MENU_PLUS;
        frame(x, y, w, h, 2);
        if (modal_teal_button)
        {
            /* Close and menu-size +/- controls are solid cyan/teal, not
             * merely outlined; preserve their existing hit boxes and labels. */
            uint32_t base = down ? 0x08758D : hot ? 0x0BABC8 : 0x078BA8;
            uint32_t edge = hot ? 0x62E8F7 : 0x20C9F5;
            for (int j = 0; j < ih; ++j)
            {
                int pct = 118 - (j * 18 / (ih > 1 ? ih : 1));
                fill(ix, iy + j, iw, 1, shade(base, pct), 255);
            }
            fill(ix + 2, iy, iw - 4, 1, edge, 255);
            fill(ix + 2, iy + 1, iw - 4, 1, 0x16B7E2, 255);
            fill(ix + 2, iy + ih - 1, iw - 4, 1, 0x06485C, 255);
        }
        else if (action_bar_button)
        {
            uint32_t base = down ? 0x08758D : hot ? 0x0BABC8 : 0x078BA8;
            uint32_t glow = down ? 0x109CB8 : hot ? 0x62E8F7 : 0x16B7E2;
            for (int j = 0; j < ih; ++j)
            {
                int pct = 112 - (j * 20 / (ih > 1 ? ih : 1));
                fill(ix, iy + j, iw, 1, shade(base, pct), 255);
            }
            fill(ix + 2, iy, iw - 4, 1, glow, down ? 210 : 245);
            fill(ix + 2, iy + 1, iw - 4, 1, 0x12A5C6, hot ? 225 : 205);
            fill(ix + 2, iy + ih - 1, iw - 4, 1, 0x06485C, 235);
            fill(x + 1, y + 1, w - 2, 1, 0x16B7E2, 230);
            fill(x + 1, y + h - 2, w - 2, 1, 0x0B7892, 230);
        }
        else
        {
            /* Original blue treatment for every other enhanced button,
             * including all six locked title-screen buttons. */
            uint32_t base = down ? 0x0876A5 : hot ? 0x0B9BCB : 0x0877A9;
            uint32_t glow = down ? 0x20B9E4 : hot ? 0x62E1FF : 0x35CFF7;
            for (int j = 0; j < ih; ++j)
            {
                int pct = 112 - (j * 24 / (ih > 1 ? ih : 1));
                fill(ix, iy + j, iw, 1, shade(base, pct), 255);
            }
            fill(ix + 2, iy, iw - 4, 1, glow, down ? 190 : 235);
            fill(ix + 2, iy + 1, iw - 4, 1, 0x169BC8, hot ? 210 : 175);
            fill(ix + 2, iy + ih - 1, iw - 4, 1, 0x04334F, 235);
        }
    }
    else
    {
        frame(x, y, w, h, 2);
        if (red)
            for (int j = 0; j < ih; ++j)
                fill(ix, iy + j, iw, 1, shade(hot ? sh.menu1 : sh.menu2, (down ? 45 : 85) - 50 * j / (ih > 1 ? ih : 1)), 255);
        else if (hot)
            fill(ix, iy, iw, ih, sh.list_hi, down ? 255 : 150);
    }
    TFont* f = tfont(sh.btn_font, R((float)sh.btn_font_sz), 0);
    uint32_t c = sh.presentation_enhanced ? 0xFFFFFF
        : down ? sh.btn_down : red || hot ? sh.btn_up : sh.dim;
    text_center(f, ix, iy, iw, ih, label, c);
    wid_add(id, x, y, w, h);
}

/* --- the side panel ------------------------------------------------------------------------------- */
/* In status-bar coordinates (ïntf 128, at ui_scale 1): its radar box (8,8)-(184,184) and the cargo
 * box's bottom (552); the gap between the nav and weapon boxes (286..300), a plain metal band. */
static int panel_w(void);
/* A screen taller than the status bar's art: the game leaves black below it. The art's bottom
 * pattern again there, as the side panel has it (only where the game drew nothing). */
static void status_below(int sbx, int h)
{
    if (sh.stretch_in >= 0 && h > sh.strip_h && sbx >= 0 && sbx + sh.sb <= sh.cw)
    {
        /* the last box down to the screen's bottom: over the art's own edge, then where the game
         * drew nothing */
        int en = sh.stretch_end - sh.stretch_edge;
        for (int y = sh.stretch_edge; y < h; ++y)
        {
            int sy = y >= h - en ? sh.stretch_edge + (y - (h - en)) : sh.stretch_in;
            uint32_t* o = &sh.cv[(size_t)y * (size_t)sh.cw + (size_t)sbx];
            const uint32_t* in = &sh.strip[(size_t)sy * (size_t)sh.sb];
            for (int x = 0; x < sh.sb; ++x)
                if (y < sh.strip_h || !(o[x] & 0xFFFFFF))
                    o[x] = enhanced_strip_pixel(in[x]);
        }
        return;
    }
    int b = R(552), span = sh.strip_h - b > R(200) ? R(200) : sh.strip_h - b;
    if (!sh.have_strip || h <= sh.strip_h || span < R(48) || sbx < 0 || sbx + sh.sb > sh.cw)
        return;
    for (int y = sh.strip_h; y < h; ++y)
    {
        int sy = sh.strip_h - span + (y - sh.strip_h) % span;
        uint32_t* o = &sh.cv[(size_t)y * (size_t)sh.cw + (size_t)sbx];
        const uint32_t* in = &sh.strip[(size_t)sy * (size_t)sh.sb];
        for (int x = 0; x < sh.sb; ++x)
            if (!(o[x] & 0xFFFFFF))
                o[x] = enhanced_strip_pixel(in[x]);
    }
}

static void side_panel(int h)
{
    int S = panel_w(); /* the strip's width (sh.sb) and the columns cut off the game's width */
    int t = R(8), l = R(8), r = R(184), b = R(552), sep = R(184), sep_n = R(300) - R(286), box2 = sep + sep_n;
    int side0 = R(16), side_n = R(176) - R(16);
    if (b > h)
        b = h;
    /* art whose last box stretches (find_stretch): the second screen goes down to its edge, at the
     * screen's bottom */
    int en = sh.stretch_in >= 0 && h > sh.strip_h ? sh.stretch_end - sh.stretch_edge : 0;
    if (en)
        b = h - en;
    const uint32_t* silver = left_strip ? left_strip : sh.strip;
    int silver_h = left_strip ? left_strip_h : sh.strip_h;
    uint32_t inside = sh.have_strip && silver_h > R(100) ? silver[(size_t)R(100) * (size_t)sh.sb + (size_t)R(30)] : 0;
    for (int y = 0; y < h; ++y)
        for (int x = 0; x < S; ++x)
        {
            int sx = S - 1 - x; /* mirrored; the columns beyond the strip: its outer edge */
            if (sx >= sh.sb)
                sx = sh.sb - 1;
            uint32_t* o = &sh.cv[(size_t)y * (size_t)sh.cw + (size_t)x];
            int in_screens = y >= t && y < b;
            if (in_screens && y >= sep && y < box2 && sh.have_strip)
            {
                int sy = R(286) + (y - sep);
                *o = silver[(size_t)(sy < silver_h ? sy : silver_h - 1) * (size_t)sh.sb + (size_t)sx];
                continue;
            }
            if (in_screens && sx >= l && sx < r)
            {
                *o = enhanced_strip_pixel(inside); /* preserve bright symbols; recolour dark red UI fill */
                continue;
            }
            if (!sh.have_strip)
            {
                *o = 0x202020;
                continue;
            }
            int sy = in_screens ? side0 + (y - t) % side_n : en && y >= b ? sh.stretch_edge + (y - b) : y;
            if (sy >= silver_h) /* a screen taller than the art: its bottom's pattern again, when it */
            {                      /* has one below the boxes; else black, as the game leaves it */
                int span = silver_h - b > R(200) ? R(200) : silver_h - b;
                if (span < R(48))
                {
                    *o = 0;
                    continue;
                }
                sy = silver_h - span + (sy - silver_h) % span;
            }
            *o = silver[(size_t)sy * (size_t)sh.sb + (size_t)sx];
        }
    if (!sh.have_strip)
    {
        metal(0, 0, S, h, 70);
        fill(S - r, t, r - l, b - t, 0, 255);
        fill(S - r, sep, r - l, sep_n, 0x202020, 255);
    }
    /* the first screen: the shortcuts */
    int x0 = S - r, w = r - l;
    TFont* head = tfont(sh.intf_font, R((float)sh.intf_sub_sz), 0);
    TFont* f = tfont(sh.intf_font, R((float)sh.intf_font_sz), 0);
    int hy = t + R(4);
    text_center(head, x0, hy, w, R(14), "Shortcuts", sh.dim);
    int rh = (sep - hy - R(18) - R(4)) / N_SHORTCUTS, y = hy + R(18);
    for (int i = 0; i < N_SHORTCUTS; ++i, y += rh)
    {
        int id = W_SHORT + i, hot = sh.hover == id, down = hot && sh.press == id;
        int bx = x0 + R(6), bw = w - R(12), bh = rh - R(3);
        if (hot)
            fill(bx, y, bw, bh, sh.list_hi, down ? 255 : 170);
        fill(bx, y + bh, bw, 1, sh.dim, 60);
        text_at(f, bx + R(6), y + (bh - f->ascent - f->descent) / 2, SHORTCUTS[i].name, hot ? sh.bright : sh.list_text);
        int dik = (int)(int16_t)rd16(SHORTCUTS[i].at), sc = input_scancode_of_dik(dik);
        const char* k = sc ? SDL_GetScancodeName((SDL_Scancode)sc) : "";
        if (!strncmp(k, "Left ", 5))
            k += 5;
        text_at(head, bx + bw - R(6) - text_w(head, k), y + (bh - head->ascent - head->descent) / 2, k, sh.dim);
        wid_add(id, bx, y, bw, bh);
    }
    /* the second: the ships in the system, with an IFF outfit (once the game's ship table is read) */
    text_center(f, x0, box2, w, b - box2, "IFF Offline", sh.dim);
}

/* --- the panels ----------------------------------------------------------------------------------- */
static int is_full(void) { return user32_is_fullscreen(); }

static void checkbox_row(int id, int x, int y, int w, int h, const char* label, const char* note, int on)
{
    int hot = sh.hover == id;
    if (hot)
        fill(x, y, w, h, sh.list_hi, sh.press == id ? 255 : 150);
    int bs = R(12), bx = x + R(8), by = y + (h - bs) / 2;
    uint32_t check_edge = sh.presentation_enhanced ? 0x20C9F5 : sh.dim;
    uint32_t check_fill = sh.presentation_enhanced ? 0x0BABC8 : sh.menu1;
    fill(bx, by, bs, bs, check_edge, 255);
    fill(bx + 1, by + 1, bs - 2, bs - 2, sh.presentation_enhanced ? 0x061629 : 0, 255);
    if (on)
        fill(bx + 3, by + 3, bs - 6, bs - 6, check_fill, 255);
    TFont* f = tfont(sh.intf_font, R((float)sh.intf_font_sz), 0);
    TFont* s = tfont(sh.intf_font, R((float)sh.intf_sub_sz), 0);
    text_at(f, bx + bs + R(10), y + (h - f->ascent - f->descent) / 2, label, sh.list_text);
    if (note)
        text_at(s, x + w - R(8) - text_w(s, note), y + (h - s->ascent - s->descent) / 2, note, sh.dim);
    wid_add(id, x, y, w, h);
}

static void plugins_panel(void);

static void modal_panel(void)
{
    darken(45);
    if (sh.modal == M_PLUGINS)
    {
        plugins_panel();
        return;
    }
    /* Settings and Controls use the selected presentation on both the
     * title screen and in-game; the enhancement toggle remains authoritative. */
    int presentation_enabled = sh.presentation_enhanced;
    modal_scale = 1.08f; /* slightly larger Settings and Controls, independent of game dialogs */
    int pw = sh.modal == M_CONTROLS ? R(460) : R(400);
    int rows = sh.modal == M_CONTROLS ? (N_CONTROLS + 1) / 2 : sh.modal == M_SETTINGS ? 7 : 3;
    int rh = sh.modal == M_CONTROLS ? R(20) : R(28);
    int ph = R(48) + rows * rh + R(76) + (sh.modal == M_SETTINGS ? R(18) : 0);
    int px = (sh.cw - pw) / 2, py = (sh.ch - ph) / 2;
    info_panel(px, py, pw, ph, 4);
    wid_add(W_MODAL, px, py, pw, ph);
    TFont* title = tfont(sh.btn_font, R((float)sh.btn_font_sz + 4), 1);
    TFont* f = tfont(sh.intf_font, R((float)sh.intf_font_sz), 0);
    TFont* s = tfont(sh.intf_font, R((float)sh.intf_sub_sz), 0);
    text_center(title, px, py + R(10), pw, R(24), sh.modal == M_CONTROLS ? "CONTROLS" : "SETTINGS", sh.bright);
    fill(px + R(20), py + R(38), pw - R(40), 1, sh.presentation_enhanced ? 0x16B7E2 : sh.menu2, 255);
    int y = py + R(48), ix = px + R(16), iw = pw - R(32);
    if (sh.modal == M_SETTINGS)
    {
        int full = is_full();
        checkbox_row(W_OPT_FULL, ix, y, iw, rh - R(2), "Full screen", "Alt+Enter, Cmd+F", full);
        y += rh;
        checkbox_row(W_OPT_SIDE, ix, y, iw, rh - R(2), "Side panel in space",
            sh.set_side != sh.side_at_start ? "from the next start"
            : sh.set_side && !sh.side ? "the screen is too narrow" : NULL, sh.set_side);
        y += rh;
        checkbox_row(W_OPT_SOUND, ix, y, iw, rh - R(2), "Sound effects", NULL, !sh.set_mute);
        y += rh;
        checkbox_row(W_OPT_ENHANCED, ix, y, iw, rh - R(2), "EVN-Native interface", "blue/cyan theme; off keeps Nova's original colours", presentation_enabled);
        y += rh;
        checkbox_row(W_OPT_EFFECTS, ix, y, iw, rh - R(2), "Visual effects", "optional presentation", sh.presentation_effects);
        y += rh;
        checkbox_row(W_OPT_HUD_REPORT, ix, y, iw, rh - R(2), "HUD diagnostic report", "tap to copy the latest pixel report", 0);
        y += rh;
        checkbox_row(W_OPT_DIALOG_REPORT, ix, y, iw, rh - R(2), "In-game dialog diagnostics", "copy DLOG ID, item pixels and selection changes", 0);
        y += rh;
        const char* profile = presentation_enabled ? "Profile: EVN-NATIVE"
            : sh.presentation_effects ? "Profile: CUSTOM" : "Profile: ORIGINAL";
        text_center(s, px, y + R(2), pw, R(16), profile, sh.bright);
        int bw = R(24), bh = R(20), gap = R(4), vw = R(48);
        int gx = ix + iw - R(8) - (bw * 2 + vw + gap * 2);
        int gy = y + R(20);
        char menu_size[16];
        snprintf(menu_size, sizeof menu_size, "%d%%", sh.game_menu_scale);
        text_at(f, ix + R(8), gy + (bh - f->ascent - f->descent) / 2, "Menu Size (restart)", sh.list_text);
        button(W_OPT_MENU_MINUS, gx, gy, bw, bh, "-", 0);
        text_center(f, gx + bw + gap, gy, vw, bh, menu_size, sh.bright);
        button(W_OPT_MENU_PLUS, gx + bw + gap + vw + gap, gy, bw, bh, "+", 0);
        text_center(s, px, y + R(44), pw, R(16), "Zoom: in the launcher, before you play.", sh.dim);
    }
    else
    {
        int cw = iw / 2;
        for (int i = 0; i < N_CONTROLS; ++i)
        {
            int cx = ix + (i / rows) * cw, cy = y + (i % rows) * rh;
            int dik = (int)(int16_t)rd16(CONTROLS[i].at), sc = input_scancode_of_dik(dik);
            const char* k = sc ? SDL_GetScancodeName((SDL_Scancode)sc) : "-";
            if (!strncmp(k, "Left ", 5))
                k += 5;
            text_at(f, cx + R(8), cy + (rh - f->ascent - f->descent) / 2, CONTROLS[i].name, sh.list_text);
            text_at(f, cx + cw - R(12) - text_w(f, k), cy + (rh - f->ascent - f->descent) / 2, k, sh.menu1);
        }
        y += rows * rh;
        text_center(s, px, y + R(6), pw, R(16), "Arrow keys fly the ship. Change the keys in Set Prefs.", sh.dim);
    }
    int bw = R(96), bh = R(26);
    button(W_CLOSE, px + (pw - bw) / 2, py + ph - bh - R(14), bw, bh, "Close", 1);
    modal_scale = 1.0f;
}

/* --- editions: each game's own plug-ins and pilots ------------------------------------------------
 * The player's folder (EVN_HOME; ~/EV Nova by default; 0: none, and the game's own folders serve)
 * holds a folder per edition (EVN_EDITION; "EV Nova" by default) with Plugins/ (a .rez file or a
 * folder each), Pilots/ and edition.json (the plug-ins chosen, by name). The game finds the chosen
 * ones in its Nova Plug-ins folder - a .rez file mounted there as it is, a folder's .rez files each
 * at the top (ed_mount_flat) - and its Pilots folder is the edition's. Nothing is copied, moved or
 * linked. A change restarts the game, since Nova reads its data once at the start; its Last Pilot
 * opens the same pilot again (on Windows the host's watcher starts it again: SHELL_RESTART_EXIT). */
#define MAX_PLUG 256
static struct
{
    int on;
    char name[64], dir[1024], root[1024];
    char tc[1024];  /* a TC's folder (host), or "": the edition is Nova itself */
    char tc_plugins[1100]; /* the TC's own plug-ins folder ("Plug-Ins" or "Nova Plug-ins"), or "" */
    char* avail[MAX_PLUG];
    char* src[MAX_PLUG]; /* the folder each is in: the edition's Plugins, or the TC's own */
    int navail, chosen[MAX_PLUG], pick[MAX_PLUG], page;
    int argc;
    char** argv;
} ed;

/* Generated button art is private runtime data, not a user-installed plug-in. */
#define EVNB_ARCHIVE "EVN Blue Buttons.rez"
static const int EVNB_PICT_IDS[] = { 7500, 7501, 7502, 7503, 7504, 7505, 7506, 7507, 7508 };
static EvnbPict evnb_picts[sizeof EVNB_PICT_IDS / sizeof EVNB_PICT_IDS[0]];
static int evnb_found[sizeof EVNB_PICT_IDS / sizeof EVNB_PICT_IDS[0]];

static void evnb_collect_from(const char* path)
{
    static const unsigned char pict_type[4] = { 'P', 'I', 'C', 'T' };
    for (size_t i = 0; i < sizeof EVNB_PICT_IDS / sizeof EVNB_PICT_IDS[0]; ++i)
    {
        uint32_t size = 0;
        unsigned char* raw = rez_get(path, pict_type, (int16_t)EVNB_PICT_IDS[i], &size);
        if (!raw) continue;
        size_t blue_size = 0;
        unsigned char* blue = evnb_recolour_pict(raw, size, &blue_size);
        free(raw);
        if (!blue) continue;
        free(evnb_picts[i].data);
        evnb_picts[i].id = (int16_t)EVNB_PICT_IDS[i];
        evnb_picts[i].data = blue;
        evnb_picts[i].n = blue_size;
        evnb_found[i] = 1;
    }
}

static int evnb_generate_buttons(void)
{
    char path[1400];
    int count = 0;
    memset(evnb_picts, 0, sizeof evnb_picts);
    memset(evnb_found, 0, sizeof evnb_found);
    each_game_rez(g_files_guest, evnb_collect_from);
    for (size_t i = 0; i < sizeof EVNB_PICT_IDS / sizeof EVNB_PICT_IDS[0]; ++i)
        if (evnb_found[i]) ++count;
    if (!count)
    {
        rt_log("[shell] blue button generator: no supported red PICT resources found\n");
        return 0;
    }
    snprintf(path, sizeof path, "%s/Plugins/" EVNB_ARCHIVE, ed.dir);
    EvnbPict items[sizeof EVNB_PICT_IDS / sizeof EVNB_PICT_IDS[0]];
    int at = 0;
    for (size_t i = 0; i < sizeof EVNB_PICT_IDS / sizeof EVNB_PICT_IDS[0]; ++i)
        if (evnb_found[i]) items[at++] = evnb_picts[i];
    int ok = evnb_write_rez(path, items, count);
    for (size_t i = 0; i < sizeof EVNB_PICT_IDS / sizeof EVNB_PICT_IDS[0]; ++i)
        free(evnb_picts[i].data), evnb_picts[i].data = NULL;
    rt_log("[shell] blue button generator: %d PICT resources %s (%s)\n", count, ok ? "written" : "failed", path);
    return ok;
}

static int evnb_enhancement_saved(void)
{
    char path[1200];
    snprintf(path, sizeof path, "%s/presentation.json", ed.dir);
    char* data = read_file(path, NULL);
    int enabled = json_bool(data, "enhanced_interface", 0);
    free(data);
    return enabled;
}

/* the plug-ins in a folder, added to the list: .rez files, folders and zips (read in place, as
 * folders: vfile.h); a name already listed (the edition's own, over the TC's) is skipped */
static void ed_scan_add(const char* d)
{
    VfDir* dir = vf_dir_open(d);
    if (!dir)
        return;
    for (const char* e; (e = vf_dir_next(dir)) && ed.navail < MAX_PLUG;)
    {
        if (e[0] == '.' || !strcasecmp(e, EVNB_ARCHIVE))
            continue;
        char p[1400];
        snprintf(p, sizeof p, "%s/%s", d, e);
        PlatStat st;
        size_t len = strlen(e);
        if (!vf_stat(p, &st) || !(st.is_dir || (len > 4 && !strcasecmp(e + len - 4, ".rez"))))
            continue;
        int dup = 0;
        for (int i = 0; i < ed.navail && !dup; ++i)
            dup = !strcmp(ed.avail[i], e);
        if (!dup)
            ed.avail[ed.navail] = strdup(e), ed.src[ed.navail++] = strdup(d);
    }
    vf_dir_close(dir);
}

typedef struct
{
    char *name, *src;
} PlugEnt;
static int plug_cmp(const void* a, const void* b) { return strcasecmp(((const PlugEnt*)a)->name, ((const PlugEnt*)b)->name); }

/* the plug-ins there are, in name order: the edition's Plugins, then a TC's own */
static void ed_list(void)
{
    for (int i = 0; i < ed.navail; ++i)
        free(ed.avail[i]), free(ed.src[i]);
    ed.navail = 0;
    char d[1100];
    snprintf(d, sizeof d, "%s/Plugins", ed.dir);
    ed_scan_add(d);
    if (ed.tc_plugins[0])
        ed_scan_add(ed.tc_plugins);
    PlugEnt e[MAX_PLUG];
    for (int i = 0; i < ed.navail; ++i)
        e[i].name = ed.avail[i], e[i].src = ed.src[i];
    qsort(e, (size_t)ed.navail, sizeof e[0], plug_cmp);
    for (int i = 0; i < ed.navail; ++i)
        ed.avail[i] = e[i].name, ed.src[i] = e[i].src;
}

/* The enabled plug-ins, in the order saved in edition.json. Keep unselected plug-ins
 * afterwards in their normal name order. This makes the saved order the actual mount order,
 * while old configurations (and newly installed plug-ins) retain their familiar defaults. */
static int ed_read(void)
{
    memset(ed.chosen, 0, sizeof ed.chosen);
    char p[1100];
    snprintf(p, sizeof p, "%s/edition.json", ed.dir);
    char* s = read_file(p, NULL);
    int had = s != NULL;
    int order[MAX_PLUG], norder = 0;
    const char* q = s ? strstr(s, "\"plugins\"") : NULL;
    q = q ? strchr(q, '[') : NULL;
    const char* end = q ? strchr(q, ']') : NULL;
    while (q && end)
    {
        const char* a = strchr(q, '"');
        if (!a || a > end)
            break;
        char name[512];
        int n = 0;
        for (++a; *a && *a != '"' && n < 511; ++a)
        {
            if (*a == '\\' && a[1])
                ++a;
            name[n++] = *a;
        }
        name[n] = 0;
        for (int i = 0; i < ed.navail; ++i)
            if (!ed.chosen[i] && !strcmp(ed.avail[i], name))
            {
                ed.chosen[i] = 1;
                if (norder < MAX_PLUG)
                    order[norder++] = i;
                break;
            }
        if (!*a)
            break;
        q = a + 1;
        end = strchr(q, ']');
    }
    free(s);

    if (norder)
    {
        char* names[MAX_PLUG];
        char* sources[MAX_PLUG];
        int enabled[MAX_PLUG] = {0};
        int used[MAX_PLUG] = {0};
        int at = 0;
        for (int i = 0; i < norder; ++i)
        {
            int old = order[i];
            names[at] = ed.avail[old];
            sources[at] = ed.src[old];
            enabled[at] = 1;
            used[old] = 1;
            ++at;
        }
        for (int i = 0; i < ed.navail; ++i)
            if (!used[i])
            {
                names[at] = ed.avail[i];
                sources[at] = ed.src[i];
                ++at;
            }
        memcpy(ed.avail, names, (size_t)ed.navail * sizeof names[0]);
        memcpy(ed.src, sources, (size_t)ed.navail * sizeof sources[0]);
        memcpy(ed.chosen, enabled, (size_t)ed.navail * sizeof enabled[0]);
    }
    return had;
}

static void ed_write(const int* set)
{
    char p[1100];
    snprintf(p, sizeof p, "%s/edition.json", ed.dir);
    FILE* f = fopen(p, "wb");
    if (!f)
    {
        rt_log("[shell] cannot write %s\n", p);
        return;
    }
    fputs("{\n  \"plugins\": [", f);
    int first = 1;
    for (int i = 0; i < ed.navail; ++i)
        if (set[i])
        {
            fputs(first ? "\n    \"" : ",\n    \"", f);
            first = 0;
            for (const char* c = ed.avail[i]; *c; ++c)
            {
                if (*c == '"' || *c == '\\')
                    fputc('\\', f);
                fputc(*c, f);
            }
            fputc('"', f);
        }
    fputs(first ? "]\n}\n" : "\n  ]\n}\n", f);
    fclose(f);
}

static int ed_count(const int* set)
{
    int n = 0;
    for (int i = 0; i < ed.navail; ++i)
        n += set[i] != 0;
    return n;
}

/* A plug-in that is a folder (or a zip, read as one) has its .rez files mounted at the top of the
 * game's plug-ins folder, each named "<plug-in> - <its path>": the game reads only that level (a
 * folder there it lists but never opens). Files under an "Optional" folder are left to the player,
 * as the plug-in's maker meant. */
static int ed_mount_flat(const char* g, const char* prefix, const char* dir, int depth)
{
    VfDir* d = depth < 6 ? vf_dir_open(dir) : NULL;
    if (!d)
        return 0;
    char* names[512];
    int n = 0;
    for (const char* e; (e = vf_dir_next(d)) && n < 512;)
        if (e[0] != '.' && strcasecmp(e, "__MACOSX"))
            names[n++] = strdup(e);
    vf_dir_close(d);
    int mounted = 0;
    for (int i = 0; i < n; ++i)
    {
        char p[1400];
        snprintf(p, sizeof p, "%s%c%s", dir, plat_path_sep, names[i]);
        PlatStat st;
        size_t len = strlen(names[i]);
        if (vf_stat(p, &st) && st.is_dir)
        {
            if (strcasecmp(names[i], "Optional"))
            {
                /* a zip's one folder is often the plug-in's own name: not said twice */
                char sub[300];
                if (depth == 0 && !strcasecmp(names[i], prefix))
                    snprintf(sub, sizeof sub, "%s", prefix);
                else
                    snprintf(sub, sizeof sub, "%s - %s", prefix, names[i]);
                mounted += ed_mount_flat(g, sub, p, depth + 1);
            }
        }
        else if (len > 4 && !strcasecmp(names[i] + len - 4, ".rez"))
        {
            char as[300];
            snprintf(as, sizeof as, "%s - %s", prefix, names[i]);
            vfs_mount_entry(g, as, p);
            ++mounted;
        }
        free(names[i]);
    }
    return mounted;
}

/* The game's plug-ins folder (guest g): .loaded/, an empty folder of the edition's, with each plug-in
 * chosen mounted into it from wherever it is (the edition's Plugins, the TC's own). Older builds
 * linked them there: links are the only thing ever removed from it. */
static void ed_mount(const char* g)
{
    char d[1100];
    snprintf(d, sizeof d, "%s/.loaded", ed.dir);
    plat_mkdir(d);
#ifndef _WIN32
    PlatDir* dir = plat_dir_open(d);
    char* old[MAX_PLUG];
    int n = 0;
    for (const char* e; dir && (e = plat_dir_next(dir)) && n < MAX_PLUG;)
        old[n++] = strdup(e);
    if (dir)
        plat_dir_close(dir);
    for (int i = 0; i < n; ++i)
    {
        char p[1400];
        struct stat st;
        snprintf(p, sizeof p, "%s/%s", d, old[i]);
        if (!lstat(p, &st) && S_ISLNK(st.st_mode))
            unlink(p);
        free(old[i]);
    }
#endif
    vfs_mount(g, d);
    for (int i = 0; i < ed.navail; ++i)
        if (ed.chosen[i])
        {
            char from[1400];
            snprintf(from, sizeof from, "%s%c%s", ed.src[i], plat_path_sep, ed.avail[i]);
            PlatStat st;
            if (!vf_stat(from, &st) || !st.is_dir)
            {
                vfs_mount_entry(g, ed.avail[i], from);
                continue;
            }
            /* the folder's name without .zip (or .evn, .evo, .ev) names its files */
            char prefix[200];
            snprintf(prefix, sizeof prefix, "%s", ed.avail[i]);
            char* dot = strrchr(prefix, '.');
            if (dot && dot != prefix && (!strcasecmp(dot, ".zip") || !strcasecmp(dot, ".evn") ||
                                         !strcasecmp(dot, ".evo") || !strcasecmp(dot, ".ev")))
                *dot = 0;
            int n = ed_mount_flat(g, prefix, from, 0);
            rt_log("[shell] plug-in %s: %d file%s\n", ed.avail[i], n, n == 1 ? "" : "s");
        }
}

/* --- a TC: a game folder of its own, as CE plays one from its .nplay --------------------------- */
#define TC_GUEST "C:\\TC"
/* where the shell and the fonts read the game's data: the TC's (with no Nova Files of its own, the
 * game's, as CE falls back), and where the chosen plug-ins are */

/* an entry of d named like name, any case (a TC from a Mac: "Plug-Ins"); out: its path */
static int find_ci(const char* d, const char* name, char* out, size_t n)
{
    VfDir* dir = vf_dir_open(d);
    if (!dir)
        return 0;
    int found = 0;
    for (const char* e; !found && (e = vf_dir_next(dir));)
        if (!strcasecmp(e, name))
            snprintf(out, n, "%s/%s", d, e), found = 1;
    vf_dir_close(dir);
    return found;
}

/* the .nplay file in a folder, if any */
static int find_nplay(const char* d, char* out, size_t n)
{
    VfDir* dir = vf_dir_open(d);
    if (!dir)
        return 0;
    int found = 0;
    for (const char* e; !found && (e = vf_dir_next(dir));)
    {
        size_t len = strlen(e);
        if (len > 6 && !strcasecmp(e + len - 6, ".nplay"))
            snprintf(out, n, "%s/%s", d, e), found = 1;
    }
    vf_dir_close(dir);
    return found;
}

static int is_tc(const char* d)
{
    char p[1400];
    return find_ci(d, "Nova Files", p, sizeof p) || find_nplay(d, p, sizeof p);
}

/* a .nplay's "name" (JSON), or "" */
static void nplay_name(const char* path, char* out, size_t n)
{
    out[0] = 0;
    char* s = read_file(path, NULL);
    const char* q = s ? strstr(s, "\"name\"") : NULL;
    q = q ? strchr(q + 6, '"') : NULL;
    if (q)
    {
        size_t k = 0;
        for (++q; *q && *q != '"' && k + 1 < n; ++q)
        {
            if (*q == '\\' && q[1])
                ++q;
            out[k++] = *q;
        }
        out[k] = 0;
    }
    free(s);
}

/* The TC asked for: EVN_TC, or the game's second argument, each a TC's folder or its .nplay (CE
 * takes a .nplay's folder). out: its folder; name: the edition it is, from the .nplay. */
static int tc_asked(char* out, size_t n, char* name, size_t nn)
{
    const char* t = getenv("EVN_TC");
    if (!t || !*t)
        t = ed.argc > 2 ? ed.argv[2] : NULL;
    name[0] = 0;
    if (!t || !*t)
        return 0;
    PlatStat st;
    if (!vf_stat(t, &st))
    {
        rt_log("[shell] no TC at %s\n", t);
        return 0;
    }
    char np[1400] = "";
    if (st.is_dir)
    {
        snprintf(out, n, "%s", t);
        find_nplay(out, np, sizeof np);
    }
    else
    {
        snprintf(np, sizeof np, "%s", t);
        snprintf(out, n, "%s", t);
        char* cut = strrchr(out, '/');
        if (cut)
            *cut = 0;
        else
            snprintf(out, n, ".");
    }
    if (np[0])
        nplay_name(np, name, nn);
    if (!name[0]) /* the folder's name */
    {
        const char* b = strrchr(out, '/');
        snprintf(name, nn, "%s", b ? b + 1 : out);
    }
    return 1;
}

/* the TC in a folder: a folder in it (or a zip) with Nova Files or a .nplay, or one a level down
 * (a zip of the TC's folder) */
static int tc_in(const char* d, char* out, size_t n, int depth)
{
    /* An imported edition ZIP is normally extracted directly into its own
     * edition folder. Check that folder itself before searching child folders:
     * Classic and Override both place Nova Files and their .nplay at this level. */
    if (is_tc(d))
    {
        snprintf(out, n, "%s", d);
        return 1;
    }
    VfDir* dir = vf_dir_open(d);
    if (!dir)
        return 0;
    char* names[64];
    int k = 0;
    for (const char* e; (e = vf_dir_next(dir)) && k < 64;)
        if (e[0] != '.' && strcasecmp(e, "Plugins") && strcasecmp(e, "Pilots") && strcasecmp(e, ".loaded"))
            names[k++] = strdup(e);
    vf_dir_close(dir);
    qsort(names, (size_t)k, sizeof names[0], name_cmp);
    int found = 0;
    for (int i = 0; i < k; ++i)
    {
        char p[1400];
        PlatStat st;
        snprintf(p, sizeof p, "%s/%s", d, names[i]);
        if (!found && vf_stat(p, &st) && st.is_dir)
        {
            if (is_tc(p))
                snprintf(out, n, "%s", p), found = 1;
            else if (depth < 1)
                found = tc_in(p, out, n, depth + 1);
        }
        free(names[i]);
    }
    return found;
}

/* the TC in the edition's folder, as downloaded */
static int tc_in_edition(char* out, size_t n) { return tc_in(ed.dir, out, n, 0); }

/* a new edition's Pilots: the TC's own pilots copied in (its sample pilot, its Last Pilot) */
static void seed_pilots(const char* pilots)
{
    char from[1400];
    if (!find_ci(ed.tc, "Pilots", from, sizeof from))
        return;
    PlatDir* dir = plat_dir_open(pilots);
    int empty = 1;
    for (const char* e; dir && (e = plat_dir_next(dir));)
        if (e[0] != '.')
            empty = 0;
    if (dir)
        plat_dir_close(dir);
    if (!empty)
        return;
    VfDir* from_dir = vf_dir_open(from);
    for (const char* e; from_dir && (e = vf_dir_next(from_dir));)
    {
        if (e[0] == '.')
            continue;
        char a[1500], b[1500];
        size_t sz = 0;
        snprintf(a, sizeof a, "%s/%s", from, e);
        snprintf(b, sizeof b, "%s/%s", pilots, e);
        unsigned char* data = vf_load(a, &sz);
        FILE* f = data ? fopen(b, "wb") : NULL;
        if (f)
            fwrite(data, 1, sz, f), fclose(f), rt_log("[shell] the TC's pilot %s copied in\n", e);
        free(data);
    }
    vf_dir_close(from_dir);
}

static void ed_setup(const char* game_guest)
{
    char d[1100], g[300];
    snprintf(g_pilots_guest, sizeof g_pilots_guest, "%s\\Pilots", game_guest);
    snprintf(g, sizeof g, "%s\\Nova Plug-ins", game_guest);
    snprintf(g_files_guest, sizeof g_files_guest, "%s", game_guest);
    snprintf(g_plugins_guest, sizeof g_plugins_guest, "%s", game_guest);
    char tc_name[64];
    int asked = tc_asked(ed.tc, sizeof ed.tc, tc_name, sizeof tc_name);
    const char* home = getenv("EVN_HOME");
    /* the user's folder: HOME, or on Windows USERPROFILE (as the launcher's editions.rs) */
    const char* user = getenv("HOME") && *getenv("HOME") ? getenv("HOME") : getenv("USERPROFILE");
    if (home && !strcmp(home, "0"))
        home = NULL;
    else if (home && *home)
        snprintf(ed.root, sizeof ed.root, "%s", home);
    else if (user && *user)
        snprintf(ed.root, sizeof ed.root, "%s%cEV Nova", user, plat_path_sep), home = ed.root;
    if (home)
    {
        const char* name = getenv("EVN_EDITION");
        snprintf(ed.name, sizeof ed.name, "%s", name && *name ? name : asked ? tc_name : "EV Nova");
        snprintf(ed.dir, sizeof ed.dir, "%s/%s", ed.root, ed.name);
        plat_mkdir(ed.root);
        plat_mkdir(ed.dir);
        if (!asked)
            tc_in_edition(ed.tc, sizeof ed.tc);
        const char* root = game_guest;
        if (ed.tc[0])
        {
            /* as a .nplay does it: the TC's folder is the game's first argument, and CE makes it
             * the current folder, where it looks for Nova Files, Nova Plug-ins and Pilots */
            root = TC_GUEST;
            vfs_mount(TC_GUEST, ed.tc);
            k32_set_args("\"" TC_GUEST "\"");
            char p[1400];
            if (find_ci(ed.tc, "Nova Files", p, sizeof p))
                snprintf(g_files_guest, sizeof g_files_guest, "%s", TC_GUEST);
            if (find_ci(ed.tc, "Nova Plug-ins", p, sizeof p) || find_ci(ed.tc, "Plug-ins", p, sizeof p))
                snprintf(ed.tc_plugins, sizeof ed.tc_plugins, "%s", p);
            snprintf(g_plugins_guest, sizeof g_plugins_guest, "%s", TC_GUEST);
            snprintf(g, sizeof g, "%s\\Nova Plug-ins", TC_GUEST);
        }
        snprintf(d, sizeof d, "%s/Pilots", ed.dir);
        plat_mkdir(d);
        if (ed.tc[0])
            seed_pilots(d);
        snprintf(d, sizeof d, "%s/Plugins", ed.dir);
        plat_mkdir(d);
        ed_list();
        if (!ed_read() && ed.tc_plugins[0])
            for (int i = 0; i < ed.navail; ++i) /* a new TC edition: its own plug-ins, as CE loads them */
                ed.chosen[i] = !strcmp(ed.src[i], ed.tc_plugins);
        ed_mount(g);
        if (evnb_enhancement_saved() && evnb_generate_buttons())
        {
            char blue[1400];
            snprintf(blue, sizeof blue, "%s/Plugins/" EVNB_ARCHIVE, ed.dir);
            vfs_mount_entry(g, "zzz " EVNB_ARCHIVE, blue);
        }
        snprintf(g_pilots_guest, sizeof g_pilots_guest, "%s\\Pilots", root);
        snprintf(g, sizeof g, "%s", g_pilots_guest);
        snprintf(d, sizeof d, "%s/Pilots", ed.dir);
        vfs_mount(g, d);
        ed.on = 1;
        rt_log("[shell] edition %s (%s): %d of its %d plug-ins%s%s\n", ed.name, ed.dir, ed_count(ed.chosen), ed.navail,
            ed.tc[0] ? "; the TC in " : "", ed.tc);
        fonts_use_tc(ed.tc[0] ? TC_GUEST : NULL, g_files_guest);
        return;
    }
    /* no editions: the game's own folder, all of it loaded, as Nova does */
    if (vfs_host_path(g, d, sizeof d))
        ed_scan_add(d);
    for (int i = 0; i < ed.navail; ++i)
        ed.chosen[i] = 1;
}

int shell_pilots_guest_path(char* path, size_t capacity)
{
    if (!path || !capacity || !g_pilots_guest[0])
        return 0;
    int n = snprintf(path, capacity, "%s", g_pilots_guest);
    return n > 0 && (size_t)n < capacity;
}

static void ed_restart(void)
{
#ifndef _WIN32
    rt_log("[shell] restarting with %d plug-ins\n", ed_count(ed.pick));
    /* a scripted run: EVN_INPUT_RESTART is its script after the restart ("a;b": a, then b after
     * the next one) */
    char next[2048];
    snprintf(next, sizeof next, "%s", getenv("EVN_INPUT_RESTART") ? getenv("EVN_INPUT_RESTART") : "");
    char* rest = strchr(next, ';');
    if (rest)
        *rest++ = 0;
    if (next[0])
        setenv("EVN_INPUT", next, 1);
    else
        unsetenv("EVN_INPUT");
    if (rest && *rest)
        setenv("EVN_INPUT_RESTART", rest, 1);
    else
        unsetenv("EVN_INPUT_RESTART");
    fflush(NULL);
    execv(ed.argv[0], ed.argv);
    rt_log("[shell] cannot restart (%s): the plug-ins change at the next start\n", strerror(errno));
#else
    /* no exec: the host's watcher starts the game again (boot.c), and moves a scripted run on to
     * its next script as above */
    if (getenv("EVN_GAME_CHILD"))
    {
        rt_log("[shell] restarting with %d plug-ins\n", ed_count(ed.pick));
        fflush(NULL);
        _Exit(SHELL_RESTART_EXIT);
    }
    rt_log("[shell] cannot restart here: the plug-ins change at the next start\n");
#endif
}

#ifdef _WIN32
#define PLAT_URL_KEEP ":"
#else
#define PLAT_URL_KEEP ""
#endif

static void open_folder(const char* path)
{
    char abs_path[PATH_MAX], url[PATH_MAX * 3 + 16], *o = url;
#ifndef _WIN32
    if (!realpath(path, abs_path))
        snprintf(abs_path, sizeof abs_path, "%s", path);
    o += sprintf(o, "file://");
#else
    /* file:///C:/Users/...: forward slashes, and the drive's colon as it is */
    if (!_fullpath(abs_path, path, sizeof abs_path))
        snprintf(abs_path, sizeof abs_path, "%s", path);
    for (char* c = abs_path; *c; ++c)
        if (*c == '\\')
            *c = '/';
    o += sprintf(o, "file:///");
#endif
    for (const unsigned char* c = (const unsigned char*)abs_path; *c && o < url + sizeof url - 4; ++c)
        o += isalnum(*c) || strchr("/-_.~" PLAT_URL_KEEP, *c) ? sprintf(o, "%c", *c) : sprintf(o, "%%%02X", *c);
    if (!SDL_OpenURL(url))
        rt_log("[shell] cannot open %s: %s\n", url, SDL_GetError());
}

/* the plug-ins' names, without .rez, .zip, .evn, .evo or .ev, as up to two lines (nlines) that fit in w: what does not
 * fit is counted on the last */
static void name_lines(TFont* f, int w, char lines[2][256], int nlines)
{
    lines[0][0] = lines[1][0] = 0;
    int line = 0, shown = 0, total = ed_count(ed.chosen), last = nlines - 1;
    for (int i = 0; i < ed.navail; ++i)
    {
        if (!ed.chosen[i])
            continue;
        char nm[256];
        snprintf(nm, sizeof nm, "%s", ed.avail[i]);
        char* dot = strrchr(nm, '.');
        if (dot && dot != nm && (!strcasecmp(dot, ".rez") || !strcasecmp(dot, ".zip") || !strcasecmp(dot, ".evn")
                || !strcasecmp(dot, ".evo") || !strcasecmp(dot, ".ev")))
            *dot = 0;
        for (; line < nlines; ++line)
        {
            char try_[600];
            snprintf(try_, sizeof try_, "%s%s%s", lines[line], lines[line][0] ? ", " : "", nm);
            char more[32] = "";
            if (line == last && shown + 1 < total)
                snprintf(more, sizeof more, " +%d", total - shown - 1);
            char with[640];
            snprintf(with, sizeof with, "%s%s", try_, more);
            if (text_w(f, with) <= w || !lines[line][0])
            {
                snprintf(lines[line], sizeof lines[line], "%s", try_);
                ++shown;
                break;
            }
        }
        if (line >= nlines)
            break;
    }
    if (shown < total)
    {
        size_t l = strlen(lines[last]);
        snprintf(lines[last] + l, sizeof lines[last] - l, " +%d", total - shown);
    }
}

/* a button that can't be pressed now */
static void button_off(int x, int y, int w, int h, const char* label)
{
    frame(x, y, w, h, 2);
    if (sh.presentation_enhanced)
    {
        fill(x + 3, y + 3, w - 6, h - 6, 0x101F2B, 255);
        fill(x + 4, y + 3, w - 8, 1, 0x31566B, 190);
    }
    TFont* f = tfont(sh.btn_font, R((float)sh.btn_font_sz), 0);
    text_center(f, x + 3, y + 3, w - 6, h - 6,
        label, sh.presentation_enhanced ? 0x7893A3 : sh.btn_grey);
}

/* the main menu: the plug-ins loaded, as one row under the left of the menu's art, level with
 * Settings and Controls under its right, so it keeps off the menu's own buttons (a TC's or a
 * plug-in's art puts them anywhere). left: the art's left; bottom: the screen's; stop: where
 * Settings starts. */
static void plugins_plate(int left, int bottom, int stop)
{
    int m = R(8), bh = R(24), y = bottom - m - bh, x = left + m;
    int lw = R(124), uw = R(80), buttons = ed.on ? m + lw + m + uw : 0;
    int w = stop - m - buttons - x;
    if (w > R(440))
        w = R(440);
    if (w < R(120))
        return;
    /* Enhanced gets an original EVN-Native navy/cyan plate; Original keeps
     * the selected edition's own palette and appearance. */
    uint32_t dark = sh.presentation_enhanced ? 0x06243A : (sh.menu2 >> 1) & 0x7F7F7F;
    uint32_t line = sh.presentation_enhanced ? 0x16B7E2 : sh.menu1;
    uint32_t ink = sh.presentation_enhanced ? 0xFFFFFF : sh.menu1;
    fill(x, y, w, bh, dark, 220);
    fill(x, y, w, 1, line, 240), fill(x, y + bh - 1, w, 1, line, 240);
    fill(x, y + 1, 1, bh - 2, line, 240), fill(x + w - 1, y + 1, 1, bh - 2, line, 240);
    if (sh.presentation_enhanced)
        fill(x + 2, y + 2, w - 4, 1, 0x0B5275, 220);
    TFont* f = tfont(sh.menu_font, sh.menu_font_sz + 1, 0);
    TFont* fb = tfont(sh.menu_font, sh.menu_font_sz + 1, 1);
    int ty = y + (bh - f->ascent - f->descent) / 2, tx = x + R(8);
    text_at(fb, tx, ty, "Plug-ins:", ink);
    tx += text_w(fb, "Plug-ins:") + R(6);
    char lines[2][256];
    name_lines(f, x + w - R(8) - tx, lines, 1);
    text_at(f, tx, ty, ed_count(ed.chosen) ? lines[0] : "None", ink);
    if (!ed.on)
        return;
    int bx = x + w + m;
    button(W_PLUG_LOAD, bx, y, lw, bh, "Load Plug-ins", 1);
    if (ed_count(ed.chosen))
        button(W_PLUG_UNLOAD, bx + lw + m, y, uw, bh, "Unload", 1);
    else
        button_off(bx + lw + m, y, uw, bh, "Unload");
}

#define PL_PER_PAGE 10

static void plugins_panel(void)
{
    int pages = (ed.navail + PL_PER_PAGE - 1) / PL_PER_PAGE;
    if (pages < 1)
        pages = 1;
    if (ed.page >= pages)
        ed.page = pages - 1;
    int first = ed.page * PL_PER_PAGE, rows = ed.navail - first < PL_PER_PAGE ? ed.navail - first : PL_PER_PAGE;
    int rh = R(24), pw = R(480), body = ed.navail ? rows * rh : R(72);
    int ph = R(76) + body + R(30) + (pages > 1 ? R(24) : 0) + R(48);
    int px = (sh.cw - pw) / 2, py = (sh.ch - ph) / 2;
    info_panel(px, py, pw, ph, 4);
    wid_add(W_MODAL, px, py, pw, ph);
    TFont* title = tfont(sh.btn_font, R((float)sh.btn_font_sz + 4), 1);
    TFont* f = tfont(sh.intf_font, R((float)sh.intf_font_sz), 0);
    TFont* s = tfont(sh.intf_font, R((float)sh.intf_sub_sz), 0);
    text_center(title, px, py + R(10), pw, R(24), "PLUG-INS", sh.bright);
    fill(px + R(20), py + R(38), pw - R(40), 1, sh.menu2, 255);
    char line[1300];
    snprintf(line, sizeof line, "For %s. Nova reads them as it starts: the game restarts, same pilot.", ed.name);
    text_center(s, px, py + R(44), pw, R(16), line, sh.dim);
    int y = py + R(68), ix = px + R(16), iw = pw - R(32);
    if (!ed.navail)
    {
        snprintf(line, sizeof line, "No plug-ins for %s yet. Put them in its Plugins folder:", ed.name);
        text_center(f, px, y + R(8), pw, R(20), line, sh.list_text);
        char where[1100];
        const char* home = getenv("HOME");
        size_t hl = home ? strlen(home) : 0;
        snprintf(where, sizeof where, "%s%s/Plugins", hl && !strncmp(ed.dir, home, hl) ? "~" : "",
            hl && !strncmp(ed.dir, home, hl) ? ed.dir + hl : ed.dir);
        text_center(s, px, y + R(34), pw, R(18), where, sh.menu1);
    }
    for (int i = 0; i < rows; ++i)
    {
        int k = first + i;
        char p[1400], note[32];
        PlatStat st;
        snprintf(p, sizeof p, "%s/%s", ed.src[k], ed.avail[k]);
        if (plat_stat(p, &st) && st.is_dir)
            snprintf(note, sizeof note, "folder");
        else
        {
            double kb = (double)(plat_stat(p, &st) ? st.size : 0) / 1024.0;
            if (kb < 1024.0)
                snprintf(note, sizeof note, "%.0f KB", kb < 1.0 ? 1.0 : kb);
            else
                snprintf(note, sizeof note, "%.1f MB", kb / 1024.0);
        }
        checkbox_row(W_PL_ROW + k, ix, y + i * rh, iw, rh - R(2), ed.avail[k], note, ed.pick[k]);
    }
    y += body + R(6);
    if (pages > 1)
    {
        snprintf(line, sizeof line, "Page %d of %d", ed.page + 1, pages);
        text_center(s, px, y, pw, R(20), line, sh.dim);
        if (ed.page > 0)
            button(W_PL_PREV, px + pw / 2 - R(120), y, R(40), R(20), "<", 1);
        if (ed.page + 1 < pages)
            button(W_PL_NEXT, px + pw / 2 + R(80), y, R(40), R(20), ">", 1);
        y += R(24);
    }
    int changed = 0;
    for (int i = 0; i < ed.navail; ++i)
        changed |= !ed.pick[i] != !ed.chosen[i];
    int bh = R(26), by = py + ph - bh - R(14);
    if (changed)
        button(W_PL_APPLY, px + R(16), by, R(150), bh, "Restart with these", 1);
    else
        button_off(px + R(16), by, R(150), bh, "Restart with these");
    button(W_PL_FOLDER, px + (pw - R(130)) / 2, by, R(130), bh, "Show Folder", 1);
    button(W_CLOSE, px + pw - R(16) - R(96), by, R(96), bh, "Cancel", 1);
    (void)f;
}

/* --- the canvas ----------------------------------------------------------------------------------- */
/* The canvas: the game's frame and user32_canvas_extra (the side panel's width, and the columns cut
 * off the game's to make it a multiple of 4). In space, the panel takes all of that; else the frame
 * is centered. */
/* Slightly reduce only game-rendered text whose bounds sit wholly inside Nova's right status strip. */
float shell_hud_text_scale(int left, int right)
{
    if (sh.screen != SCR_PLAY || sh.lw <= 0 || sh.sb <= 0 || right <= left)
        return 1.0f;
    int hud_left = sh.lw - sh.sb;
    return left < sh.lw && right > hud_left ? 0.88f : 1.0f;
}

static int panel_w(void) { return sh.side ? sh.cw - sh.lw : 0; }
static int frame_x(void) { return sh.screen == SCR_PLAY && sh.side ? panel_w() : (sh.cw - sh.lw) / 2; }

#if defined(__ANDROID__)
/* Nova draws dialog buttons directly into the DirectDraw surface, bypassing GDI.
 * Recolour only button-shaped red dialog items in the composed frame. This is
 * presentation-only: the game's backing surface and original artwork stay intact. */
static int enhanced_button_red(uint32_t p)
{
    unsigned r = (p >> 16) & 255u, g = (p >> 8) & 255u, b = p & 255u;
    /* Include anti-aliased edges and the darker red selector shades. */
    return r > 20u && r > g + 7u && r > b + 7u;
}

/* EV Nova CE r4 DLOG/DITL resources from Nova.rez:
 * 1002 Outfit, 1004 Shipyard, 1005 Shipyard Info, 1006 Mission Select,
 * 1012 Mission Info, 1016 Single Mission and 1017 Player Info.
 * The live DialogRecord doesn't expose its resource ID at a documented
 * offset, so identify these fixed-size Nova windows by their DLOG bounds.
 * Width/height ratios tolerate UI scaling without matching unrelated dialogs. */
static int enhanced_nova_dialog_id(int width, int height)
{
    static const struct { int id, w, h; } profiles[] = {
        { 1002, 765, 321 }, { 1004, 765, 323 },
        { 1005, 250, 285 }, { 1006, 510, 201 },
        { 1012, 471, 155 }, { 1016, 441, 317 },
        { 1017, 413, 227 },
    };
    if (width <= 0 || height <= 0)
        return 0;
    int best_id = 0;
    float best_error = 1.0f;
    for (unsigned i = 0; i < sizeof profiles / sizeof profiles[0]; ++i)
    {
        float sx = (float)width / (float)profiles[i].w;
        float sy = (float)height / (float)profiles[i].h;
        float scale = (sx + sy) * 0.5f;
        float error = fabsf(sx - sy) / (scale > 0.01f ? scale : 1.0f);
        if (scale >= 0.5f && scale <= 2.5f && error < best_error)
            best_error = error, best_id = profiles[i].id;
    }
    return best_error <= 0.55f ? best_id : 0;
}

static void enhanced_dialog_buttons(int fx, int w, int h)
{
    static uint32_t dialog_stack[32];
    static unsigned tracked_count;
    static uint32_t last_top;
    static unsigned logged_dialogs;
    static uint32_t last_logged_dialog;

    if (w <= 0 || h <= 0 || fx < 0 ||
        fx > sh.cw || w > sh.cw - fx)
        return;

    uint32_t dialog_count = rd32(0x864F44u);
    uint32_t top = rd32(0x864F40u);
    if (!dialog_count || !top)
    {
        tracked_count = 0;
        last_top = 0;
        memset(dialog_stack, 0, sizeof dialog_stack);
        return;
    }

    /* Nova exposes the active DLOG and modal depth. Remember the previous
     * active DLOG when depth grows, so buttons on menus underneath a modal
     * child receive the same presentation treatment. */
    if (dialog_count > 32u)
    {
        tracked_count = 0;
        memset(dialog_stack, 0, sizeof dialog_stack);
        dialog_stack[0] = top;
        tracked_count = 1;
    }
    else if (!tracked_count)
    {
        tracked_count = dialog_count;
        memset(dialog_stack, 0, sizeof dialog_stack);
        dialog_stack[tracked_count - 1] = top;
    }
    else if (dialog_count > tracked_count)
    {
        dialog_stack[tracked_count - 1] = last_top;
        for (unsigned i = tracked_count; i + 1 < dialog_count; ++i)
            dialog_stack[i] = 0;
        dialog_stack[dialog_count - 1] = top;
        tracked_count = dialog_count;
    }
    else if (dialog_count < tracked_count)
    {
        tracked_count = dialog_count;
        for (unsigned i = tracked_count; i < 32u; ++i)
            dialog_stack[i] = 0;
        dialog_stack[tracked_count - 1] = top;
    }
    else if (dialog_stack[tracked_count - 1] != top)
        dialog_stack[tracked_count - 1] = top;

    last_top = top;

    for (unsigned layer = 0; layer < tracked_count; ++layer)
    {
        uint32_t dialog = dialog_stack[layer];
        if (!dialog)
            continue;
        int duplicate = 0;
        for (unsigned prior = 0; prior < layer; ++prior)
            if (dialog_stack[prior] == dialog)
                duplicate = 1;
        if (duplicate)
            continue;

        /* DLOG bounds are top/left/bottom/right; item rectangles are local to them. */
        int top_y = (int16_t)rd32(dialog + 0x0Cu);
        int left = (int16_t)rd32(dialog + 0x0Eu);
        int bottom = (int16_t)rd32(dialog + 0x10u);
        int right = (int16_t)rd32(dialog + 0x12u);
        uint32_t item_count = rd32(dialog + 0x1Cu);
        uint32_t items = rd32(dialog + 0x2Cu);
        /* Some Nova DLOG templates (notably Mission Select 1006) have
         * negative left/top origins. Validate each translated DITL item below
         * instead of rejecting the whole dialog for its template origin. */
        if (!items || item_count > 256u || right <= left || bottom <= top_y)
            continue;

        uint16_t actual_id = pe_dialog_resource_id(dialog);
        if (dialog_diag_object != dialog || dialog_diag_id != actual_id ||
            dialog_diag_items != item_count)
        {
            dialog_diag_object = dialog;
            memset(dialog_diag_item_red, 0, sizeof dialog_diag_item_red);
            memset(dialog_diag_item_cyan, 0, sizeof dialog_diag_item_cyan);
            memset(dialog_diag_item_red_min, 0, sizeof dialog_diag_item_red_min);
            memset(dialog_diag_item_red_max, 0, sizeof dialog_diag_item_red_max);
            memset(dialog_diag_item_cyan_min, 0, sizeof dialog_diag_item_cyan_min);
            memset(dialog_diag_item_cyan_max, 0, sizeof dialog_diag_item_cyan_max);
            memset(dialog_diag_item_rect, 0, sizeof dialog_diag_item_rect);
            memset(dialog_diag_item_type, 0, sizeof dialog_diag_item_type);
            memset(dialog_diag_item_valid, 0, sizeof dialog_diag_item_valid);
            memset(dialog_diag_item_sampled, 0, sizeof dialog_diag_item_sampled);
        }
        dialog_diag_id = actual_id;
        dialog_diag_items = item_count;
        dialog_diag_depth = (int)dialog_count;
        dialog_diag_width = right - left;
        dialog_diag_height = bottom - top_y;
        /* Diagnostic-only item tracing: use the actual DLOG ID captured when
         * Nova created this dialog. Sample each DITL rectangle and log only
         * its first observation or a change in red/cyan pixel counts, so moving
         * the selection can be identified without flooding the Android log.
         * This does not change the existing presentation/recolouring path. */
        if (actual_id == 1002 || actual_id == 1004 || actual_id == 1005 ||
            actual_id == 1006 || actual_id == 1012 || actual_id == 1016 ||
            actual_id == 1017 || actual_id == 1019 || actual_id == 1020)
        {
            typedef struct DialogItemTrace
            {
                uint32_t object;
                uint16_t id;
                uint16_t count;
                unsigned red[256];
                unsigned cyan[256];
                unsigned char seen[256];
            } DialogItemTrace;
            static DialogItemTrace traces[16];
            static unsigned trace_next;
            static unsigned trace_logs;
            DialogItemTrace* trace = NULL;
            for (unsigned ti = 0; ti < sizeof traces / sizeof traces[0]; ++ti)
                if (traces[ti].object == dialog && traces[ti].id == actual_id)
                {
                    trace = &traces[ti];
                    break;
                }
            if (!trace)
            {
                trace = &traces[trace_next];
                trace_next = (trace_next + 1u) % (sizeof traces / sizeof traces[0]);
                memset(trace, 0, sizeof *trace);
                trace->object = dialog;
                trace->id = actual_id;
                trace->count = (uint16_t)item_count;
                rt_log("[evn-highlight-trace] begin DLOG %u object=%08x items=%u bounds=%dx%d origin=%d,%d\n",
                    actual_id, dialog, item_count, right - left, bottom - top_y, left, top_y);
            }
            for (uint32_t i = 0; i < item_count; ++i)
            {
                uint32_t item = items + i * 0x28u;
                int it = top_y + (int16_t)rd32(item + 0x14u);
                int il = left + (int16_t)rd32(item + 0x16u);
                int ib = top_y + (int16_t)rd32(item + 0x18u);
                int ir = left + (int16_t)rd32(item + 0x1Au);
                int iw = ir - il, ih = ib - it;
                if (iw <= 0 || ih <= 0 || il < 0 || it < 0 ||
                    ir > w || ib > h || (uint64_t)iw * (uint64_t)ih > 100000u)
                {
                    dialog_diag_item_valid[i] = 0;
                    continue;
                }
                unsigned red_pixels = 0, cyan_pixels = 0;
                for (int py = it; py < ib; ++py)
                    for (int px = il; px < ir; ++px)
                    {
                        uint32_t pixel = sh.cv[(size_t)py * (size_t)sh.cw + (size_t)(fx + px)];
                        unsigned pr = (pixel >> 16) & 255u;
                        unsigned pg = (pixel >> 8) & 255u;
                        unsigned pb = pixel & 255u;
                        red_pixels += (unsigned)enhanced_button_red(pixel);
                        cyan_pixels += (unsigned)(pg > pr + 18u && pb > pr + 18u && pg > 45u && pb > 55u);
                    }
                dialog_diag_red = red_pixels;
                dialog_diag_cyan = cyan_pixels;
                dialog_diag_item_red[i] = red_pixels;
                dialog_diag_item_cyan[i] = cyan_pixels;
                if (!dialog_diag_item_sampled[i])
                {
                    dialog_diag_item_red_min[i] = dialog_diag_item_red_max[i] = red_pixels;
                    dialog_diag_item_cyan_min[i] = dialog_diag_item_cyan_max[i] = cyan_pixels;
                    dialog_diag_item_sampled[i] = 1;
                }
                else
                {
                    if (red_pixels < dialog_diag_item_red_min[i]) dialog_diag_item_red_min[i] = red_pixels;
                    if (red_pixels > dialog_diag_item_red_max[i]) dialog_diag_item_red_max[i] = red_pixels;
                    if (cyan_pixels < dialog_diag_item_cyan_min[i]) dialog_diag_item_cyan_min[i] = cyan_pixels;
                    if (cyan_pixels > dialog_diag_item_cyan_max[i]) dialog_diag_item_cyan_max[i] = cyan_pixels;
                }
                dialog_diag_item_rect[i][0] = il;
                dialog_diag_item_rect[i][1] = it;
                dialog_diag_item_rect[i][2] = iw;
                dialog_diag_item_rect[i][3] = ih;
                dialog_diag_item_type[i] = rd32(item + 0x1Cu);
                for (unsigned hi = 0; hi < 5; ++hi)
                    dialog_diag_item_header[i][hi] = rd32(item + hi * 4u);
                dialog_diag_item_header[i][5] = rd32(item + 0x1Cu);
                dialog_diag_item_valid[i] = 1;
                if (!trace->seen[i] || trace->red[i] != red_pixels || trace->cyan[i] != cyan_pixels)
                {
                    ++dialog_diag_changes;
                    if (trace_logs < 512u)
                    {
                        uint32_t raw_type = rd32(item + 0x1Cu);
                        rt_log("[evn-highlight-trace] DLOG %u item=%u rect=%d,%d %dx%d type=%08x red=%u cyan=%u %s\n",
                            actual_id, i, il, it, iw, ih, raw_type, red_pixels, cyan_pixels,
                            trace->seen[i] ? "changed" : "initial");
                        ++trace_logs;
                    }
                    trace->red[i] = red_pixels;
                    trace->cyan[i] = cyan_pixels;
                    trace->seen[i] = 1;
                }
            }
        }

        int resource_id = enhanced_nova_dialog_id(right - left, bottom - top_y);
        /* Keep a bounded trace of live DLOG geometry even when a template does not
         * quite match its resource profile; this is essential for tuning scaled CE dialogs. */
        static unsigned unmatched_dialog_logs;
        if (!resource_id && unmatched_dialog_logs < 24u)
        {
            ++unmatched_dialog_logs;
            rt_log("[evn-blue] unmatched live DLOG bounds %dx%d items=%u origin=%d,%d\n",
                right - left, bottom - top_y, item_count, left, top_y);
        }
        /* Process the known Nova screens; allow the wider scale tolerance above. */
        if (!resource_id)
            continue;

        int log_dialog = dialog != last_logged_dialog && logged_dialogs < 40u;
        if (log_dialog)
        {
            last_logged_dialog = dialog;
            ++logged_dialogs;
            rt_log("[evn-blue] Nova DLOG/DITL resource %d (%s), %u items, bounds %dx%d\n",
                resource_id, resource_id == 1002 ? "Outfitter" :
                resource_id == 1004 ? "Shipyard" :
                resource_id == 1005 ? "Shipyard Info" :
                resource_id == 1006 ? "Mission BBS" :
                resource_id == 1012 ? "Mission Info" :
                resource_id == 1016 ? "Single Mission" : "Player Info",
                item_count, right - left, bottom - top_y);
        }

        for (uint32_t i = 0; i < item_count; ++i)
        {
            uint32_t item = items + i * 0x28u;
            int t = top_y + (int16_t)rd32(item + 0x14u);
            int l = left + (int16_t)rd32(item + 0x16u);
            int b = top_y + (int16_t)rd32(item + 0x18u);
            int r = left + (int16_t)rd32(item + 0x1Au);
            int iw = r - l, ih = b - t;
            int in_dialog = l >= left && t >= top_y && r <= right && b <= bottom &&
                l >= 0 && t >= 0 && r <= w && b <= h;
            int shaped = in_dialog && ih >= (int)(10.0f * sh.ui) &&
                ih <= (int)(64.0f * sh.ui) && iw >= ih;
            /* List selectors/highlights in Mission BBS, Outfitter, Shipyard
             * and Info are DITL rows. Scan every real DITL rectangle rather
             * than relying on a narrow set of button aspect ratios. */
            int selector = in_dialog && ih >= (int)(5.0f * sh.ui) &&
                ih <= (int)(72.0f * sh.ui) && iw >= (int)(18.0f * sh.ui);
            unsigned red = 0, cyan = 0;
            if (shaped || selector)
            {
                for (int y = t; y < b; ++y)
                    for (int x = l; x < r; ++x)
                    {
                        uint32_t p = sh.cv[(size_t)y * (size_t)sh.cw + (size_t)(fx + x)];
                        unsigned pr = (p >> 16) & 255u, pg = (p >> 8) & 255u, pb = p & 255u;
                        red += (unsigned)enhanced_button_red(p);
                        cyan += (unsigned)(pg > pr + 18u && pb > pr + 18u && pg > 45u && pb > 55u);
                    }
            }
            unsigned colour_count = sh.presentation_enhanced ? red : cyan;
            int apply = (shaped || selector) && colour_count >= 3u &&
                colour_count * 1000u >= (unsigned)(iw * ih) * 5u;
            if (log_dialog)
                rt_log("[evn-blue] DLOG %d item %u at %d,%d %dx%d red=%u cyan=%u %s\n",
                    resource_id, i, l, t, iw, ih, red, cyan,
                    apply ? (sh.presentation_enhanced ? "enhanced" : "restored") : "left");
            if (!apply)
                continue;

            for (int y = t; y < b; ++y)
                for (int x = l; x < r; ++x)
                {
                    uint32_t* pixel = &sh.cv[(size_t)y * (size_t)sh.cw + (size_t)(fx + x)];
                    unsigned r0 = (*pixel >> 16) & 255u;
                    unsigned g0 = (*pixel >> 8) & 255u;
                    unsigned b0 = *pixel & 255u;
                    if (sh.presentation_enhanced)
                    {
                        if (!enhanced_button_red(*pixel))
                            continue;
                        unsigned lum = (r0 * 3u + g0 * 5u + b0 * 2u) / 10u;
                        unsigned teal_g = lum >= 145u ? lum * 3u / 4u + 55u : lum * 3u / 4u + 35u;
                        unsigned teal_b = lum >= 145u ? lum * 4u / 5u + 65u : lum * 4u / 5u + 45u;
                        if (teal_g > (lum >= 145u ? 205u : 183u)) teal_g = lum >= 145u ? 205u : 183u;
                        if (teal_b > (lum >= 145u ? 242u : 226u)) teal_b = lum >= 145u ? 242u : 226u;
                        *pixel = ((lum / 10u) << 16) | (teal_g << 8) | teal_b;
                    }
                    else if (g0 > r0 + 18u && b0 > r0 + 18u && g0 > 45u && b0 > 55u)
                    {
                        /* Restore cached cyan/teal selector fills to Nova red.
                         * White lettering is excluded by the channel comparison. */
                        unsigned lum = (g0 * 5u + b0 * 5u) / 10u;
                        unsigned red_back = lum > 235u ? 235u : lum;
                        *pixel = (red_back << 16) | ((red_back / 9u) << 8) | (red_back / 12u);
                    }
                }
        }
    }
}
#endif

static void compose(void)
{
    int w = sh.lw, h = sh.lh, cw = w + user32_canvas_extra();
    size_t n = (size_t)cw * (size_t)h;
    if (n > sh.ccap)
    {
        uint32_t* p = (uint32_t*)realloc(sh.cv, n * 4);
        if (!p)
            return;
        sh.cv = p, sh.ccap = n;
    }
    sh.cw = cw, sh.ch = h, sh.nwid = 0;
    int fx = frame_x();
    for (int y = 0; y < h; ++y)
    {
        uint32_t* row = sh.cv + (size_t)y * (size_t)cw;
        if (fx)
            memset(row, 0, (size_t)fx * 4);
        memcpy(row + fx, sh.last + (size_t)y * (size_t)w, (size_t)w * 4);
        if (cw - fx - w > 0)
            memset(row + fx + w, 0, (size_t)(cw - fx - w) * 4);
    }
    /* The game's own status bar (including the minimap) is on the right of
     * the playfield. Diagnose its actual pixels before broadening the colour
     * rule: keep this limited to the status-bar strip, not the whole frame. */
    if (sh.screen == SCR_PLAY)
    {
        unsigned red_candidates = 0, bright_red_preserved = 0, changed = 0;
        int sbx = fx + w - sh.sb;
        if (sbx < fx) sbx = fx;
        for (int y = 0; y < h; ++y)
            for (int x = sbx; x < fx + w; ++x)
            {
                uint32_t* p = &sh.cv[(size_t)y * (size_t)cw + (size_t)x];
                uint32_t before = *p;
                unsigned r = (before >> 16) & 255u, g = (before >> 8) & 255u, b = before & 255u;
                if (r > 28u && r < 176u && r > g + 18u && r > b + 20u)
                    ++red_candidates;
                else if (r > 176u && r > g + 35u && r > b + 35u)
                    ++bright_red_preserved;
                uint32_t after = enhanced_game_hud_pixel(before, y);
                if (after != before)
                    ++changed;
                *p = after;
            }
        hud_diag_red_candidates = red_candidates;
        hud_diag_bright_red_preserved = bright_red_preserved;
        hud_diag_recoloured = changed;
        hud_diag_strip_w = fx + w - sbx;
        hud_diag_strip_h = h;
        ++hud_diag_frames;
    }
#if defined(__ANDROID__)
    enhanced_dialog_buttons(fx, w, h);
#endif
    int m = R(8), bh = R(24);
    if (sh.screen == SCR_PLAY)
    {
        int sbx = fx + w - sh.sb, bw = (sh.sb - 3 * m) / 2;
        if (sh.side)
        {
            side_panel(h);
            status_below(sbx, h);
        }
        /* Settings and Controls: over the status bar's art, at its bottom */
        button(W_SETTINGS, sbx + m, h - m - bh, bw, bh, "Settings", 0);
        button(W_CONTROLS, sbx + 2 * m + bw, h - m - bh, bw, bh, "Controls", 0);
    }
    else if (sh.screen == SCR_MENU)
    {
        /* the main menu's art (1024 x 768, centered): one row at the screen's bottom (below the art,
         * when the screen is taller), Settings and Controls under its right edge, the plug-ins under
         * its left, out of the way of the art (a TC's runs right down to its bottom) */
        int ax = fx + (w - 1024) / 2, bw = R(92);
        int left = ax > fx ? ax : fx;
        int right = ax + 1024 < fx + w ? ax + 1024 : fx + w, bottom = h;
        /* Keep the title-screen actions clear of the Android touch overlay's JMP
         * control: shift the whole bottom row modestly toward the centre-left. */
#if defined(__ANDROID__)
        int shift = R(96);
#else
        int shift = 0;
#endif
        if (shift > (right - left) / 8)
            shift = (right - left) / 8;
        int menu_right = right - shift;
        button(W_SETTINGS, menu_right - 2 * (bw + m), bottom - m - bh, bw, bh, "Settings", 1);
        button(W_CONTROLS, menu_right - (bw + m), bottom - m - bh, bw, bh, "Controls", 1);
        plugins_plate(left, bottom, menu_right - 2 * (bw + m));
    }
    if (sh.modal)
        modal_panel();
    user32_set_frame_rect(fx, 0, w, h);
}

#if defined(__ANDROID__)
/* The enhancement-only subtitle sits beneath the NOVA wordmark on the title
 * artwork. Draw it into the composed canvas so it scales with the title art
 * on every Android display; compose() rebuilds the canvas each frame, so the
 * text never accumulates and disappears immediately when enhancement is off. */
static void enhanced_title_subtitle(void)
{
    if (!sh.presentation_enhanced || !title_menu_active || sh.screen != SCR_MENU ||
        sh.modal != M_NONE || sh.cw < 1024 || sh.ch < 768)
        return;

    static const char label[] = "EVN NATIVE PROJECT";
    TFont* font = tfont("DejaVu Sans", 20, 0);
    /* A slow, smooth breathing pulse, similar to the Nova wordmark glow. */
    float phase = (float)(SDL_GetTicks() % 2600u) / 2600.0f;
    float pulse = 0.5f - 0.5f * cosf(phase * 6.28318530718f);
    unsigned face_r = 64u + (unsigned)(pulse * 18.0f);
    unsigned face_g = 205u + (unsigned)(pulse * 35.0f);
    unsigned face_b = 220u + (unsigned)(pulse * 35.0f);
    unsigned halo_g = 135u + (unsigned)(pulse * 70.0f);
    unsigned halo_b = 175u + (unsigned)(pulse * 70.0f);
    uint32_t face_colour = (face_r << 16) | (face_g << 8) | face_b;
    uint32_t halo_colour = (halo_g << 8) | halo_b;
    const int spacing = 4;
    int width = 0;
    for (const char* p = label; *p; ++p)
        width += tglyph(font, (unsigned char)*p)->adv;
    width += (int)(sizeof label - 2) * spacing;

    int art_x = (sh.cw - 1024) / 2;
    int art_y = (sh.ch - 768) / 2;
    int x = art_x + (1024 - width) / 2;
    int y = art_y + 350;

    for (const char* p = label; *p; ++p)
    {
        char glyph[2] = { *p, 0 };
        /* Keep the subtitle crisp: no offset halo pixels that can tint
         * the surrounding title artwork or background. */
        text_at(font, x, y, glyph, face_colour);
        x += tglyph(font, (unsigned char)*p)->adv + spacing;
    }
}
#endif

static void show(void)
{
    compose();
#if defined(__ANDROID__)
    enhanced_title_subtitle();
#endif
#if defined(__ANDROID__)
    /* Keep the original 4:3 title screen intact, but replace the empty
     * landscape letterbox area with a subtle procedural starfield. The
     * composed game menu (artwork, plug-ins, Settings and Controls) is drawn
     * over it as one layer. The destination rectangle also preserves accurate
     * touch mapping to the original game coordinates. */
    if (sh.presentation_enhanced && (sh.screen == SCR_MENU || sh.screen == SCR_OTHER) && sh.cw > 0 && sh.ch > 0)
    {
        uint32_t sw = 0, shh = 0;
        user32_screen_size(&sw, &shh);
        if (sw >= 640 && shh >= 480)
        {
            static uint32_t* menu_backdrop;
            static size_t menu_backdrop_cap;
            size_t count = (size_t)sw * (size_t)shh;
            if (count <= SIZE_MAX / sizeof(uint32_t) && count > menu_backdrop_cap)
            {
                uint32_t* p = (uint32_t*)realloc(menu_backdrop, count * sizeof(uint32_t));
                if (p)
                    menu_backdrop = p, menu_backdrop_cap = count;
            }
            if (menu_backdrop && menu_backdrop_cap >= count)
            {
                /* Deep blue-black vertical gradient, then deterministic stars. */
                for (uint32_t y = 0; y < shh; ++y)
                {
                    /* Muted midnight-navy backdrop with restrained blue saturation;
                     * the title artwork and stars remain the visual focus. */
                    unsigned t = (unsigned)((uint64_t)y * 255u / (shh > 1u ? shh - 1u : 1u));
                    /* Restore the original EVN enhancement-default gradient. */
                    unsigned red = 3u + t * 4u / 255u;
                    unsigned green = 10u + t * 10u / 255u;
                    unsigned blue = 20u + t * 19u / 255u;
                    uint32_t pixel = (red << 16) | (green << 8) | blue;
                    for (uint32_t x = 0; x < sw; ++x)
                        menu_backdrop[(size_t)y * sw + x] = pixel;
                }
                uint32_t rng = 0x6D2B79F5u;
                uint32_t stars = (sw * shh) / 1100u;
                if (stars > 2600u) stars = 2600u;
                if (stars < 500u) stars = 500u;
                for (uint32_t i = 0; i < stars; ++i)
                {
                    rng ^= rng << 13; rng ^= rng >> 17; rng ^= rng << 5;
                    uint32_t x = rng % sw;
                    rng ^= rng << 13; rng ^= rng >> 17; rng ^= rng << 5;
                    uint32_t y = rng % shh;
                    rng ^= rng << 13; rng ^= rng >> 17; rng ^= rng << 5;
                    unsigned glow = 90u + (rng & 127u);
                    menu_backdrop[(size_t)y * sw + x] =
                        (glow << 16) | (glow << 8) | (glow + 12u > 255u ? 255u : glow + 12u);
                    if ((rng & 7u) == 0 && x + 1u < sw)
                        menu_backdrop[(size_t)y * sw + x + 1u] =
                            ((glow / 2u) << 16) | ((glow / 2u) << 8) | (glow / 2u + 4u);
                }

                /* The title-screen cyan-spill cleanup below must not treat the
                 * active shell dialog as background artwork. Capture the modal's
                 * composed-canvas bounds once, then preserve every pixel inside it. */
                int modal_x = 0, modal_y = 0, modal_w = 0, modal_h = 0;
                if (sh.modal != M_NONE)
                    for (int i = 0; i < sh.nwid; ++i)
                        if (sh.wid[i].id == W_MODAL)
                        {
                            modal_x = sh.wid[i].x;
                            modal_y = sh.wid[i].y;
                            modal_w = sh.wid[i].w;
                            modal_h = sh.wid[i].h;
                            break;
                        }

                /* Fill the landscape display with the title menu so its options are
                 * readable on handheld screens. Keep non-title splash screens aspect-fitted. */
                int dw = (int)sw, dh = (int)shh, dx = 0, dy = 0;
                if (sh.screen != SCR_MENU && !title_menu_active)
                {
                    float scale_x = (float)sw / (float)sh.cw;
                    float scale_y = (float)shh / (float)sh.ch;
                    float scale = scale_x < scale_y ? scale_x : scale_y;
                    dw = (int)((float)sh.cw * scale + 0.5f);
                    dh = (int)((float)sh.ch * scale + 0.5f);
                    if (dw < 1) dw = 1;
                    if (dh < 1) dh = 1;
                    dx = ((int)sw - dw) / 2;
                    dy = ((int)shh - dh) / 2;
                }
                for (int y = 0; y < dh; ++y)
                {
                    uint32_t sy = (uint32_t)((uint64_t)y * (uint32_t)sh.ch / (uint32_t)dh);
                    for (int x = 0; x < dw; ++x)
                    {
                        uint32_t sx = (uint32_t)((uint64_t)x * (uint32_t)sh.cw / (uint32_t)dw);
                        uint32_t game_pixel = sh.cv[(size_t)sy * (size_t)sh.cw + sx] & 0x00FFFFFFu;
                        /* The game's title background is black. Leave those pixels transparent
                         * over the starfield, while retaining the artwork and menu text. */
                        unsigned red = (game_pixel >> 16) & 0xFFu;
                        unsigned green = (game_pixel >> 8) & 0xFFu;
                        unsigned blue = game_pixel & 0xFFu;

                        /* The title menu's six red button panels and red pilot-detail
                         * lettering are part of the original bitmap artwork, not GDI
                         * controls. Recolour only those known UI regions on Android:
                         * blue panels, white pilot text; the logo, flames, ship icon,
                         * metallic frame and all other artwork remain untouched. */
                        /* Six title bitmap buttons sit in two columns around the
                         * central emblem. Keep the emblem, ship art and white labels intact. */
                        /* The original title artwork is a centred 1024x768 image inside
                         * the wider Android canvas. Convert its artwork-local button bounds
                         * to canvas coordinates before testing pixels. */
                        int title_art_x = (sh.cw - 1024) / 2;
                        int title_art_y = (sh.ch - 768) / 2;
                        /* Recolour each complete bitmap button face independently. The button
                         * anchors are the original 160x64 Nova button rectangles; keeping
                         * each rectangle separate avoids tinting the spaces between them. */
                        int local_x = (int)sx - title_art_x, local_y = (int)sy - title_art_y;

                        /* The launcher action bar is drawn into the same canvas as the
                         * title artwork. Its teal faces are cyan by design, so exclude
                         * those exact rectangles from the title-background spill cleanup.
                         * Otherwise the later starfield compositor mistakes them for
                         * stray background cyan and replaces them with stars. */
                        int title_action_bar_region = 0;
                        {
                            int m = R(8), bh = R(24), bw = R(92);
                            int fx = frame_x(), menu_w = sh.lw;
                            int ax = fx + (menu_w - 1024) / 2;
                            int left = ax > fx ? ax : fx;
                            int right = ax + 1024 < fx + menu_w ? ax + 1024 : fx + menu_w;
                            int shift = R(96);
                            if (shift > (right - left) / 8)
                                shift = (right - left) / 8;
                            int menu_right = right - shift;
                            int action_y = sh.ch - m - bh;
                            int settings_x = menu_right - 2 * (bw + m);
                            int controls_x = menu_right - (bw + m);
                            int stop = settings_x;
                            int plate_x = left + m;
                            int lw = R(124), uw = R(80);
                            int buttons = ed.on ? m + lw + m + uw : 0;
                            int plate_w = stop - m - buttons - plate_x;
                            if (plate_w > R(440)) plate_w = R(440);
                            if ((int)sx >= settings_x && (int)sx < settings_x + bw &&
                                (int)sy >= action_y && (int)sy < action_y + bh)
                                title_action_bar_region = 1;
                            if ((int)sx >= controls_x && (int)sx < controls_x + bw &&
                                (int)sy >= action_y && (int)sy < action_y + bh)
                                title_action_bar_region = 1;
                            if (plate_w >= R(120) &&
                                (int)sx >= plate_x && (int)sx < plate_x + plate_w &&
                                (int)sy >= action_y && (int)sy < action_y + bh)
                                title_action_bar_region = 1;
                            if (ed.on && plate_w >= R(120))
                            {
                                int load_x = plate_x + plate_w + m;
                                int unload_x = load_x + lw + m;
                                if (((int)sx >= load_x && (int)sx < load_x + lw) ||
                                    ((int)sx >= unload_x && (int)sx < unload_x + uw))
                                    if ((int)sy >= action_y && (int)sy < action_y + bh)
                                        title_action_bar_region = 1;
                            }
                        }

                        int title_button_region = 0;
                        int title_lower_button_spill_region = 0;
                        if (title_menu_active)
                        {
                            int lowest_button_y = -32768;
                            for (int i = 0; i < 12; i += 2)
                                if (sh.menu_btn[i + 1] > lowest_button_y)
                                    lowest_button_y = sh.menu_btn[i + 1];
                            for (int i = 0; i < 12; i += 2)
                            {
                                int bx = sh.menu_btn[i], by = sh.menu_btn[i + 1];
                                if (local_x >= bx + 2 && local_x <= bx + 158 &&
                                    local_y >= by + 2 && local_y <= by + 62)
                                    title_button_region = 1;
                                /* The New Pilot / Enter Ship row is the lowest title
                                 * button row. Clear cyan/teal background spill in a
                                 * slightly taller band immediately above each button;
                                 * keep the button face, bounds and hit area untouched. */
                                if (by == lowest_button_y &&
                                    local_x >= bx + 2 && local_x <= bx + 158 &&
                                    local_y >= by - 40 && local_y < by + 2)
                                    title_lower_button_spill_region = 1;
                            }
                        }
                        /* Leave the central emblem (circle) in its original colours. */
                        int emblem_x = (int)sx - (title_art_x + 512);
                        int emblem_y = (int)sy - (title_art_y + 512);
                        if (emblem_x * emblem_x + emblem_y * emblem_y < 86 * 86)
                            title_button_region = 0;
                        /* Pilot details: constrain whitening to the two narrow text
                         * columns visible below the emblem. The central ship graphic and
                         * curved red frame sit outside these bounds and remain untouched. */
                        int title_pilot_text_region =
                            local_y >= 620 && local_y <= 735 &&
                            ((local_x >= 315 && local_x <= 425) ||
                             (local_x >= 625 && local_x <= 755));
                        /* Only recolour saturated red glyph pixels. The previous
                         * permissive test also caught red highlights on the curved
                         * frame, creating the white patches around pilot details. */
                        if (title_pilot_text_region &&
                            red > 36u && red > green + 18u && red > blue + 18u)
                        {
                            game_pixel = 0x00FFFFFFu;
                            red = green = blue = 255u;
                        }

                        /* The small ship illustration between the two pilot-detail
                         * columns is a separate artwork element. Recolour only its
                         * tight bitmap bounds; leave the curved red frame and the
                         * central Nova emblem untouched. */
                        int title_pilot_ship_region =
                            local_y >= 660 && local_y <= 735 &&
                            local_x >= 465 && local_x <= 560;
                        int title_pilot_ship_pixel = 0;
                        if (title_menu_active && title_pilot_ship_region &&
                            red > 18u && red > green + 5u && red > blue + 5u)
                        {
                            /* Use the exact same transform as the six locked
                             * title buttons so the ship artwork matches their cyan. */
                            unsigned br = red / 14u;
                            unsigned bg = red / 2u + 48u;
                            unsigned bb = red * 3u / 4u + 70u;
                            if (bg > 205u) bg = 205u;
                            if (bb > 250u) bb = 250u;
                            game_pixel = (br << 16) | (bg << 8) | bb;
                            red = br; green = bg; blue = bb;
                            title_pilot_ship_pixel = 1;
                        }

                        if (title_button_region &&
                            red > 12u && red > green + 5u && red > blue + 5u)
                        {
                            /* Recolour the complete red button face, including
                             * dark edge bands and anti-aliased red end caps. */
                            unsigned br = red / 14u;
                            unsigned bg = red / 2u + 48u;
                            unsigned bb = red * 3u / 4u + 70u;
                            if (bg > 205u) bg = 205u;
                            if (bb > 250u) bb = 250u;
                            game_pixel = (br << 16) | (bg << 8) | bb;
                            red = br; green = bg; blue = bb;
                        }

                        /* Remove stray cyan/teal pixels from the title-art background.
                         * Preserve the approved button faces, the pilot ship, and the
                         * EVN subtitle; strong cyan elsewhere is background spill. */
                        /* The EVN subtitle is drawn separately over the cleaned
                         * canvas, so it must not exempt a whole rectangle of bitmap
                         * background from spill removal. Protect only actual cyan
                         * title-button and pilot-ship pixels. */
                        int title_modal_region = modal_w > 0 &&
                            (int)sx >= modal_x && (int)sx < modal_x + modal_w &&
                            (int)sy >= modal_y && (int)sy < modal_y + modal_h;
                        /* The pulsing EVN NATIVE PROJECT subtitle is drawn into
                         * sh.cv before this landscape compositor runs. Preserve
                         * only its compact centred line beneath the NOVA wordmark;
                         * otherwise the generic cyan-background filter erases it. */
                        int title_subtitle_region = title_menu_active &&
                            sh.presentation_enhanced && sh.modal == M_NONE &&
                            local_y >= 342 && local_y <= 378 &&
                            local_x >= 250 && local_x <= 774;
                        int title_background_cyan =
                            ((green > red + 18u && blue > red + 18u &&
                              green > 55u && blue > 75u) ||
                             (title_lower_button_spill_region &&
                              green > red + 8u && blue > red + 8u &&
                              green > 45u && blue > 60u)) &&
                            !title_button_region && !title_pilot_ship_pixel &&
                            !title_subtitle_region && !title_modal_region;
                        if ((!title_background_cyan || title_action_bar_region) &&
                            (red > 12u || green > 12u || blue > 27u))
                            menu_backdrop[(size_t)(dy + y) * sw + (uint32_t)(dx + x)] = game_pixel;
                    }
                }
                user32_set_frame_rect(dx, dy, dw, dh);
                user32_present(menu_backdrop, (int)sw, (int)shh);
                return;
            }
        }
    }
#endif
    user32_present(sh.cv, sh.cw, sh.ch);
}

/* --- the panels' loop: the game waits inside its Flip ------------------------------------------- */
static void run_modal(void)
{
    if (sh.in_modal)
        return;
    sh.in_modal = 1;
    k32_clock_stop(1);
    user32_shell_cursor(1);
    rt_log("[shell] %s: the game waits\n", sh.modal == M_CONTROLS ? "Controls" : sh.modal == M_PLUGINS ? "Plug-ins" : "Settings");
    while (sh.modal)
    {
        user32_pump_once();
        show();
        gt_unlock();
        plat_sleep_ms(15);
        gt_lock();
    }
    k32_clock_stop(0);
    sh.in_modal = 0;
    user32_shell_cursor(sh.hover != W_NONE); /* over the button that opened it, or not */
    rt_log("[shell] closed: the game goes on\n");
}

static void activate(int id)
{
    if (id == W_SETTINGS)
        sh.modal = M_SETTINGS;
    else if (id == W_CONTROLS)
        sh.modal = M_CONTROLS;
    else if (id == W_CLOSE)
        sh.modal = M_NONE;
    else if (id == W_PLUG_LOAD)
    {
        ed_list();
        ed_read(); /* reload the saved selection and its explicit load order */
        for (int i = 0; i < ed.navail; ++i)
            ed.pick[i] = ed.chosen[i];
        ed.page = 0;
        sh.modal = M_PLUGINS;
    }
    else if (id == W_PLUG_UNLOAD)
    {
        memset(ed.pick, 0, sizeof ed.pick);
        ed_write(ed.pick);
        ed_restart();
    }
    else if (id == W_PL_APPLY)
    {
        ed_write(ed.pick);
        ed_restart();
    }
    else if (id == W_PL_FOLDER)
    {
        char d[1100];
        snprintf(d, sizeof d, "%s/Plugins", ed.dir);
        open_folder(d);
    }
    else if (id == W_PL_PREV && ed.page > 0)
        --ed.page;
    else if (id == W_PL_NEXT)
        ++ed.page;
    else if (id >= W_PL_ROW && id < W_PL_ROW + ed.navail)
        ed.pick[id - W_PL_ROW] = !ed.pick[id - W_PL_ROW];
    else if (id == W_OPT_FULL)
        user32_request_display(2);
    else if (id == W_OPT_SIDE)
    {
        sh.set_side = !sh.set_side;
        json_save_bool("side_panel", sh.set_side);
    }
    else if (id == W_OPT_SOUND)
    {
        sh.set_mute = !sh.set_mute;
        wave_mute(sh.set_mute);
        json_save_bool("mute", sh.set_mute);
    }
    else if (id == W_OPT_ENHANCED)
    {
        sh.presentation_enhanced = !sh.presentation_enhanced;
#if defined(__ANDROID__)
        apply_presentation_palette();
        if (sh.side)
            load_status_art(g_files_guest);
#endif
        json_save_bool_file(sh.presentation, "enhanced_interface", sh.presentation_enhanced);
    }
    else if (id == W_OPT_EFFECTS)
    {
        sh.presentation_effects = !sh.presentation_effects;
        json_save_bool_file(sh.presentation, "visual_effects", sh.presentation_effects);
    }
    else if (id == W_OPT_HUD_REPORT)
        copy_hud_diagnostic_report();
    else if (id == W_OPT_DIALOG_REPORT)
        copy_dialog_diagnostic_report();
    else if (id == W_OPT_MENU_MINUS || id == W_OPT_MENU_PLUS)
    {
        sh.game_menu_scale += id == W_OPT_MENU_PLUS ? 10 : -10;
        if (sh.game_menu_scale < 100) sh.game_menu_scale = 100;
        if (sh.game_menu_scale > 300) sh.game_menu_scale = 300;
        json_save_int_file(sh.settings, "game_menu_scale", sh.game_menu_scale);
    }
    else if (id >= W_SHORT && id < W_SHORT + N_SHORTCUTS)
    {
        int dik = (int)(int16_t)rd16(SHORTCUTS[id - W_SHORT].at), sc = input_scancode_of_dik(dik);
        rt_log("[shell] shortcut %s: key %s\n", SHORTCUTS[id - W_SHORT].name, sc ? SDL_GetScancodeName((SDL_Scancode)sc) : "(none)");
        if (sc)
            user32_tap_key(sc); /* SDL scancode; the compatibility helper queues a press and release. */
    }
}

/* --- input: the canvas's mouse, and keys, before the game ------------------------------------------ */
static int in_side_panel(int x) { return sh.screen == SCR_PLAY && sh.side && x < panel_w(); }

static int shell_mouse(int what, int x, int y, int button_no)
{
    if (!sh.on)
        return 0;
    unsigned bit = 1u << (button_no & 7);
    int id = wid_at(x, y);
    if (what == 0)
    {
        if (sh.game_down && !sh.modal) /* the game's drag */
            return 0;
        if (id != sh.hover)
        {
            sh.hover = id;
            if (sh.lw && !sh.in_modal)
                show(); /* the hover drawn now, should the game not draw for a while */
        }
        int fx = frame_x(), mine = sh.modal || id || in_side_panel(x);
        user32_shell_cursor(mine || (sh.lw && (x < fx || x >= fx + sh.lw)));
        return mine;
    }
    if (what == 1)
    {
        if (sh.modal || id || in_side_panel(x))
        {
            sh.took |= bit;
            if (button_no == SDL_BUTTON_LEFT)
                sh.press = id;
            return 1;
        }
        sh.game_down |= bit;
        return 0;
    }
    if (!(sh.took & bit)) /* its down was the game's */
    {
        sh.game_down &= ~bit;
        return 0;
    }
    sh.took &= ~bit;
    if (button_no == SDL_BUTTON_LEFT)
    {
        int was = sh.press;
        sh.press = W_NONE;
        if (was && was == id && was != W_MODAL)
            activate(was);
    }
    return 1;
}

/* Only intercept the configured Map key while another gameplay dialog is on top;
 * ordinary map opening/closing in space continues through Nova's original input path.
 */
/* Nova's CE r4 dialog manager keeps a real stack at 0x864f40/0x864f44.
 * The map loop at 0x4A3AA0 creates DLOG 0x07D0 and pushes it onto that stack.
 * Calling it from the game's message pump nests the map over the current dialog;
 * its normal close path pops the map and restores the dialog underneath.
 */
static int map_overlay_key_suppressed;
static int map_overlay_active;
static int map_overlay_open_pending;

static int shell_key(int scancode, int mods, int down)
{
    if (sh.modal)
    {
        if (down && (scancode == SDL_SCANCODE_ESCAPE || scancode == SDL_SCANCODE_RETURN))
            sh.modal = M_NONE;
        return down; /* a key let go is the game's: it may have had it down */
    }

    int map_dik = (int)(int16_t)rd16(SHORTCUTS[0].at);
    int map_scancode = input_scancode_of_dik(map_dik);
    if (map_scancode && scancode == map_scancode)
    {
        /* Consume both edges and repeats. The modal map loop is started at the
         * next guest frame boundary, never from inside SDL's event callback.
         */
        if (!down && map_overlay_key_suppressed)
        {
            map_overlay_key_suppressed = 0;
            return 1;
        }
        if (down && map_overlay_key_suppressed)
            return 1;

        if (down && sh.screen == SCR_PLAY && !map_overlay_active && !map_overlay_open_pending)
        {
            uint32_t dialog_count = rd32(0x864F44u);
            uint32_t dialog_top = rd32(0x864F40u);
            uint32_t map_dialog = rd32(0x7DCF94u);
            if (dialog_count && dialog_top && dialog_top != map_dialog)
            {
                map_overlay_key_suppressed = 1;
                map_overlay_open_pending = 1;
                return 1;
            }
        }
    }
    return sh.prev_key ? sh.prev_key(scancode, mods, down) : 0;
}

static int shell_held(void) { return sh.modal != M_NONE; }

/* --- the screens --------------------------------------------------------------------------------- */
int shell_paced(void) { return !sh.on || sh.screen == SCR_MENU || sh.screen == SCR_PLAY; }

void shell_flip(Guest* g)
{
    if (!sh.on)
        return;
    uint32_t lo = rt_image_base + rt_image_text_rva, hi = lo + rt_image_text_size;
    uint32_t top = gt_self()->stack_hi, sig[64];
    int n = 0;
    for (uint32_t p = g->esp; p + 4 <= top && n < 64; p += 4)
    {
        uint32_t a = rd32(p);
        if (a < lo + 7 || a >= hi)
            continue;
        const uint8_t* c = (const uint8_t*)GUEST_PTR(a);
        if (c[-5] == 0xE8 || (c[-2] == 0xFF && (c[-1] & 0x38) == 0x10) || (c[-3] == 0xFF && (c[-2] & 0x38) == 0x10) ||
            (c[-6] == 0xFF && (c[-5] & 0x38) == 0x10) || (c[-7] == 0xFF && (c[-6] & 0x38) == 0x10))
            sig[n++] = a;
    }
    /* The game's main loop is called from 0x00416f2e (just below 0x004bc5f2): the return address
     * of what it calls names the screen. 0x00486bd7: the main menu; 0x00486bf0 and 0x00486e35: the
     * game (space, the intro's pages over it, and what opens from them); others (fades, the data
     * loading at 0x004aee6a / 0x00416e78, the splash): other. With the title music playing, the
     * menu is called through 0x004ab93a, one frame further down. A dialog with its own loop (New
     * Pilot) has no 0x00416f2e on the stack: the screen under it stays. */
    int screen = sh.screen;
    for (int i = 2; i < n; ++i)
        if (sig[i] == 0x004bc5f2)
        {
            uint32_t a = sig[i - 1], b = sig[i - 2];
            if (a == 0x00416f2e && b == 0x004ab93a && i >= 3) /* through the title music's call: under it */
                b = sig[i - 3];
            if (a == 0x00416f2e)
                screen = b == 0x00486bd7 ? SCR_MENU : b == 0x00486bf0 || b == 0x00486e35 ? SCR_PLAY : SCR_OTHER;
            else if (a == 0x00416e78 || a == 0x0041654f || (a >= 0x00416d00 && a < 0x00416f00))
                screen = SCR_OTHER;
            break;
        }
#if defined(__ANDROID__)
    /* New Pilot and other title dialogs can look like SCR_OTHER in the stack
     * trace. Latch title state once reached; only gameplay clears the shortcut. */
    int was_title_menu_active = title_menu_active;
    if (screen == SCR_MENU)
        title_menu_active = 1;
    else if (screen == SCR_PLAY)
        title_menu_active = 0;
    if (title_menu_active != was_title_menu_active)
        SDL_SendAndroidMessage(0x8001u, title_menu_active ? 1 : 0);
#endif
    if (screen != sh.screen)
    {
        rt_log("[shell] screen: %s\n", screen == SCR_MENU ? "main menu" : screen == SCR_PLAY ? "the game" : "other");
        sh.hover = sh.press = W_NONE;
    }
    sh.screen = screen;

    /* Enter Nova's modal map loop only after the current SDL event dispatch has
     * returned to the guest frame loop. Running it from shell_key re-entered the
     * message pump and could leave the game frozen behind the map.
     */
    if (map_overlay_open_pending && !map_overlay_active)
    {
        map_overlay_open_pending = 0;
        uint32_t dialog_count = rd32(0x864F44u);
        uint32_t dialog_top = rd32(0x864F40u);
        uint32_t map_dialog = rd32(0x7DCF94u);
        if (sh.screen == SCR_PLAY && dialog_count && dialog_top && dialog_top != map_dialog)
        {
            map_overlay_active = 1;
            rt_log("[shell] opening galaxy map at guest frame boundary (depth %u)\n", dialog_count);
            guest_call(0x004A3AA0u, 0, NULL);
            map_overlay_active = 0;
        }
    }
}

void shell_present(const uint32_t* px, int w, int h)
{
    if (!sh.on)
    {
        user32_present(px, w, h);
        return;
    }
    size_t n = (size_t)w * (size_t)h;
    if (n > sh.lcap)
    {
        uint32_t* p = (uint32_t*)realloc(sh.last, n * 4);
        if (!p)
            return;
        sh.last = p, sh.lcap = n;
    }
    memcpy(sh.last, px, n * 4);
    sh.lw = w, sh.lh = h;
    show();
    if (sh.modal)
        run_modal();
}

/* the player switched between full screen and a window (Cmd+F, Settings): the next start opens the
 * same way, and the launcher's Display shows it */
static void shell_display(int full) { json_save_bool("window", !full); }

/* --- start ------------------------------------------------------------------------------------------ */
static float read_ui_scale(const char* game_guest)
{
    char g[300], p[1024];
    snprintf(g, sizeof g, "%s\\ddraw.ini", game_guest);
    char* s = vfs_host_path(g, p, sizeof p) ? read_file(p, NULL) : NULL;
    float ui = 1.0f;
    int in_section = 0;
    for (char* line = s ? strtok(s, "\r\n") : NULL; line; line = strtok(NULL, "\r\n"))
    {
        while (*line == ' ' || *line == '\t')
            ++line;
        if (*line == '[')
            in_section = !strncasecmp(line, "[EV Nova]", 9);
        else if (in_section && !strncasecmp(line, "ui_scale", 8))
        {
            const char* v = strchr(line, '=');
            if (v && atof(v + 1) >= 0.5)
                ui = (float)atof(v + 1);
        }
    }
    free(s);
    return ui;
}

/* The size in use this run: the ui_scale the game started with. Bitmap artwork is scaled
 * to it in pe.c, as CE's renderer does not apply ui_scale to it. */
float shell_game_menu_scale(void) { return sh.on && sh.ui >= 0.5f ? sh.ui : 1.0f; }

/* Keep the status bar and side panels at the device scale, independent of menu zoom. */
float shell_hud_scale(void) { return sh.on && sh.shell_ui >= 0.5f ? sh.shell_ui : 1.0f; }

/* CE has already laid out the DLOG/DITL at ui_scale: nothing left to resize. */
float shell_game_menu_geometry_scale(void) { return 1.0f; }

/* The Android cog submenu calls this same live setting used by native Settings. */
void shell_set_game_menu_scale(int value)
{
    if (value < 100) value = 100;
    if (value > 300) value = 300;
    sh.game_menu_scale = value;
    if (sh.on && sh.settings[0])
        json_save_int_file(sh.settings, "game_menu_scale", value);
}

void shell_init(const char* game_guest, int argc, char** argv)
{
    if (rt_image_timestamp != CE_R4)
    {
        rt_log("[shell] not Community Edition r4: no side panel or buttons\n");
        return;
    }
    sh.on = 1;
    ed.argc = argc, ed.argv = argv;
    ed_setup(game_guest);
    /* The game can enlarge its original dialogs independently. Keep the Android shell's
     * status strip, action bar and Settings/Controls at their original geometry. */
    sh.ui = read_ui_scale(game_guest);
    game_guest = g_files_guest; /* the game's data: a TC's own */
    /* settings.json: in the player's folder, else beside the game's (EVN_SETTINGS: another file) */
    char gd[1024];
    if (getenv("EVN_SETTINGS"))
        snprintf(sh.settings, sizeof sh.settings, "%s", getenv("EVN_SETTINGS"));
    else if (ed.on)
        snprintf(sh.settings, sizeof sh.settings, "%s/settings.json", ed.root);
    else if (vfs_host_path(game_guest, gd, sizeof gd))
    {
        size_t len = strlen(gd);
        while (len > 1 && (gd[len - 1] == '/' || gd[len - 1] == '\\'))
            gd[--len] = 0;
        char* cut = strrchr(gd, '/');
        if (cut)
            *cut = 0;
        else
            strcpy(gd, ".");
        snprintf(sh.settings, sizeof sh.settings, "%s/settings.json", gd);
    }
    char* set = read_file(sh.settings, NULL);
    sh.set_side = json_bool(set, "side_panel", 1);
    sh.set_mute = json_bool(set, "mute", 0);
    #if defined(__ANDROID__)
    float menu_scale = json_num(set, "game_menu_scale", 150.0f);
#else
    float menu_scale = json_num(set, "game_menu_scale", 120.0f);
#endif
    if (menu_scale < 100.0f) menu_scale = 100.0f;
    if (menu_scale > 300.0f) menu_scale = 300.0f;
    sh.game_menu_scale = (int)(menu_scale + 0.5f);
    if (ed.on)
    {
        snprintf(sh.presentation, sizeof sh.presentation, "%s/presentation.json", ed.dir);
        char* presentation = read_file(sh.presentation, NULL);
        sh.presentation_enhanced = json_bool(presentation, "enhanced_interface", 0);
        sh.presentation_effects = json_bool(presentation, "visual_effects", 0);
        free(presentation);
    }
    else
    {
        sh.presentation[0] = 0;
        sh.presentation_enhanced = sh.presentation_effects = 0;
    }
    /* the launcher's Display choices: a window or full screen, and the zoom */
    float z = json_num(set, "zoom", 0.0f);
#if defined(__ANDROID__)
    /* The Android title screen is designed around a 1024 x 768 menu. Showing it in a
     * centered desktop-style window leaves it tiny with large black margins on a
     * landscape handheld. Keep Android in immersive full-screen mode; desktop builds
     * continue to honour the player's saved window preference. */
    user32_set_windowed(0);
#else
    user32_set_windowed(json_bool(set, "window", 0));
#endif
    free(set);
    sh.side_at_start = sh.set_side;
    /* The zoom: the screen's pixels to one of the game's. Auto (0, the default) is the screen's own
     * density, so the game is the size everything else on the screen is: on a 4K screen that looks
     * like 1920 x 1080 it's given 1920 x 1080, every pixel of it drawn as 2 x 2 of the screen's,
     * sharp. 1 gives it every pixel (3840 x 2160), so it shows more of space, everything at half the
     * size; 2 or 3 enlarge it on a screen that has no density of its own. The game is kept at least
     * 1024 x 768, its menus' size. CE's ui_scale (ddraw.ini) can't stand in for a zoom: it enlarges
     * the dialogs, the status bar and every font, but not the main menu's art, which its text then
     * overlaps. EVN_ZOOM sets the zoom (a test run's); EVN_SCREEN gives the game that size, at the
     * screen's own density. EVN_UI_SCALE sets ui_scale. */
    const char* ze = getenv("EVN_ZOOM");
    if (ze && *ze)
        z = (float)atof(ze);
    if (z < 1.0f || z > 8.0f || getenv("EVN_SCREEN"))
        z = 0.0f;
    user32_set_zoom(z);
    uint32_t gw, gh, ghz;
    user32_desktop_mode(&gw, &gh, &ghz);
    sh.zoom = user32_zoom();
    if (sh.zoom > 1.0f && gw && gh && (gw < 1024 || gh < 768))
    {
        float k = fmaxf(1024.0f / (float)gw, 768.0f / (float)gh);
        sh.zoom = fmaxf(1.0f, sh.zoom / k);
        user32_set_zoom(sh.zoom);
    }
    float ui_file = sh.ui;
    const char* us = getenv("EVN_UI_SCALE");
#if defined(__ANDROID__)
    /* Android handheld screens benefit from slightly larger in-game dialogs and interface text.
     * Keep an explicit EVN_UI_SCALE override available for testing and other devices. */
    if ((!us || !*us) && sh.ui < 1.50f)
        sh.ui = 1.50f;
#endif
    if (us && atof(us) >= 0.5)
        sh.ui = (float)atof(us);
    /* The shell (side panel width, buttons, Settings) keeps the device's scale. */
    sh.shell_ui = sh.ui;
#if defined(EV_HOOK_DIALOG_SCALE)
    /* Game Menu Size is the game's ui_scale, so CE lays out its dialogs, lists, grids and fonts
     * at one size. Read once, at start. EVN_UI_SCALE still wins, for testing. */
    if (!us || atof(us) < 0.5)
        sh.ui = (float)sh.game_menu_scale / 100.0f;
#endif
    if (sh.ui != ui_file)
    {
        char v[32];
        snprintf(v, sizeof v, "%.2f", (double)sh.ui);
        evn_ini_override("EV Nova", "ui_scale", v);
    }
    sh.sb = R(194);
    const char* env = getenv("EVN_SIDE_PANEL");
    int want = env && *env ? *env != '0' : sh.set_side;
    uint32_t sw, shh;
    user32_screen_size(&sw, &shh);
    /* the game's menus are 1024 wide: room for those, and the panel */
    if (want && (int)sw - sh.sb >= 1024)
    {
        sh.side = sh.sb;
        user32_reserve_width(sh.side);
    }
    rt_log("[shell] screen %u x %u at zoom %.2f%s, %s, ui_scale %.2f: %s\n", sw, shh, (double)sh.zoom,
        z > 0.0f ? "" : " (the screen's own)", user32_is_windowed() ? "a window" : "full screen", (double)sh.ui,
        sh.side ? "a side panel in space" : want ? "too narrow for the side panel" : "no side panel");
    load_look(game_guest);
    if (sh.side)
        load_status_art(game_guest);
    wave_mute(sh.set_mute);
    user32_canvas_mouse = shell_mouse;
    user32_on_display = shell_display;
    sh.prev_key = user32_key_hook;
    user32_key_hook = shell_key;
    user32_input_held = shell_held;
}
