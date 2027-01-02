/* Makes blue versions of the game's own red button art, so no artwork is shipped: each PICT is
 * rewritten with its red pixels turned blue, and the results are saved as a .rez plug-in.
 * Self-contained; included by shell.c. */
#ifndef EVN_BLUE_H
#define EVN_BLUE_H
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static inline unsigned evnb_16(const unsigned char* p) { return (unsigned)p[0] << 8 | p[1]; }

/* Red excess moves to blue and some green, a little brightened. Greys and white stay as they are. */
static inline int evnb_colour(unsigned* r, unsigned* g, unsigned* b)
{
    if (*r <= *g + 10 || *r <= *b + 10)
        return 0;
    unsigned base = (*g + *b) / 2, excess = *r - base;
    /* Cyan/teal matched to the EVN action bar (#16B7E2), not saturated royal blue. */
    unsigned nr = base / 3, ng = base + excess * 70 / 100, nb = base + excess * 88 / 100;
    if (ng > 255) ng = 255;
    if (nb > 255) nb = 255;
    *r = nr > 255 ? 255 : nr, *g = ng > 255 ? 255 : ng, *b = nb > 255 ? 255 : nb;
    return 1;
}

typedef struct { unsigned char* p; size_t n, cap; int bad; } EvnbBuf;

static inline void evnb_put(EvnbBuf* o, const void* d, size_t n)
{
    if (o->bad)
        return;
    if (n > SIZE_MAX - o->n)
        {
            o->bad = 1;
            return;
        }
    if (o->n + n > o->cap)
    {
        size_t need = o->n + n;
        if (need > (SIZE_MAX - 256) / 2)
        {
            o->bad = 1;
            return;
        }
        size_t cap = need * 2 + 256;
        unsigned char* p = (unsigned char*)realloc(o->p, cap);
        if (!p)
        {
            o->bad = 1;
            return;
        }
        o->p = p, o->cap = cap;
    }
    memcpy(o->p + o->n, d, n);
    o->n += n;
}

/* PackBits over units of u bytes; returns the bytes written, at most cap */
static inline size_t evnb_unpack(const unsigned char* s, size_t n, size_t u, unsigned char* out, size_t cap)
{
    if ((!s && n) || (!out && cap) || !u)
        return 0;
    size_t i = 0, o = 0;
    while (i < n)
    {
        unsigned c = s[i++];
        if (c < 128)
        {
            size_t len = (c + 1) * u;
            if (o > cap || len > n - i || len > cap - o)
                return 0;
            memcpy(out + o, s + i, len), i += len, o += len;
        }
        else if (c > 128)
        {
            if (o > cap || u > n - i || (size_t)(257 - c) > (cap - o) / u)
                return 0;
            for (unsigned k = 0; k < 257 - c; ++k, o += u)
                memcpy(out + o, s + i, u);
            i += u;
        }
    }
    return o;
}

/* literal runs only: simple, and always valid PackBits */
static inline size_t evnb_pack(const unsigned char* s, size_t n, size_t u, unsigned char* out)
{
    if ((!s && n) || (!out && n) || !u || n % u)
        return 0;
    size_t i = 0, o = 0, units = n / u;
    while (i < units)
    {
        size_t k = units - i > 128 ? 128 : units - i;
        out[o++] = (unsigned char)(k - 1);
        memcpy(out + o, s + i * u, k * u);
        o += k * u, i += k;
    }
    return o;
}

/* one bitmap opcode's data at d[*at]; appends the recoloured data to o */
static inline int evnb_bitmap(const unsigned char* d, size_t n, size_t* at, unsigned op, EvnbBuf* o, unsigned* changed)
{
    size_t p = *at, start = p;
    if (p > n)
        return 0;
    if (op == 0x9A || op == 0x9B)
    {
        if (n - p < 4)
            return 0;
        p += 4; /* baseAddr */
    }
    if (n - p < 46)
        return 0;
    size_t rb = evnb_16(d + p) & 0x3FFF;
    int h = (int16_t)evnb_16(d + p + 6) - (int16_t)evnb_16(d + p + 2);
    int w = (int16_t)evnb_16(d + p + 8) - (int16_t)evnb_16(d + p + 4);
    p += 10;
    unsigned pack = evnb_16(d + p + 2), depth = evnb_16(d + p + 18), cc = evnb_16(d + p + 20);
    p += 36;
    if (w <= 0 || h <= 0 || w > 4096 || h > 4096 || !rb)
        return 0;
    int indexed = op == 0x98 || op == 0x99;
    size_t pal = 0, colours = 0;
    if (indexed)
    {
        if (n - p < 8)
            return 0;
        colours = (size_t)evnb_16(d + p + 6) + 1u;
        pal = p + 8;
        if (colours > (n - p - 8) / 8)
            return 0;
        p += 8 + colours * 8;
    }
    if (n - p < 18)
        return 0;
    p += 18; /* source and destination rects, mode */
    if (op == 0x99 || op == 0x9B)
    {
        if (n - p < 2)
            return 0;
        size_t mask_n = evnb_16(d + p);
        if (mask_n < 2 || mask_n > n - p)
            return 0;
        p += mask_n; /* the mask region */
    }
    if (p > n)
        return 0;
    size_t head = o->n;
    evnb_put(o, d + start, p - start);
    if (o->bad)
        return 0;
    if (indexed) /* only the colour table changes */
        for (size_t i = 0; i < colours; ++i)
        {
            unsigned char* e = o->p + head + (pal - start) + i * 8;
            unsigned r = e[2], g = e[4], b = e[6];
            if (evnb_colour(&r, &g, &b))
            {
                e[2] = e[3] = (unsigned char)r, e[4] = e[5] = (unsigned char)g, e[6] = e[7] = (unsigned char)b;
                ++*changed;
            }
        }
    else if (!((depth == 16 && (pack == 1 || pack == 3 || !pack)) || (depth == 32 && (pack == 1 || pack == 4 || !pack) && (cc == 3 || cc == 4))))
        return 0;
    unsigned char* row = (unsigned char*)malloc(rb + 4);
    unsigned char* packed = (unsigned char*)malloc(rb + rb / 128 + 4);
    int ok = row && packed;
    int raw = rb < 8 || (!indexed && pack == 1);
    size_t unit = !indexed && depth == 16 ? 2 : 1;
    for (int y = 0; ok && y < h; ++y)
    {
        size_t len = rb, at_data = p;
        if (!raw)
        {
            size_t lb = rb > 250 ? 2 : 1;
            if (p > n || lb > n - p)
            {
                ok = 0;
                break;
            }
            len = lb == 2 ? evnb_16(d + p) : d[p];
            at_data = p + lb;
        }
        if (at_data > n || len > n - at_data)
        {
            ok = 0;
            break;
        }
        if (indexed)
        {
            evnb_put(o, d + p, at_data + len - p);
            p = at_data + len;
            continue;
        }
        size_t got = len;
        if (raw)
            memcpy(row, d + at_data, len);
        else
            got = evnb_unpack(d + at_data, len, unit, row, rb);
        p = at_data + len;
        if (depth == 16)
        {
            ok = got >= (size_t)w * 2;
            for (int x = 0; ok && x < w; ++x)
            {
                unsigned v = evnb_16(row + 2 * x);
                unsigned r = ((v >> 10) & 31) * 255 / 31, g = ((v >> 5) & 31) * 255 / 31, b = (v & 31) * 255 / 31;
                if (evnb_colour(&r, &g, &b))
                {
                    v = (v & 0x8000) | (r >> 3) << 10 | (g >> 3) << 5 | (b >> 3);
                    row[2 * x] = (unsigned char)(v >> 8), row[2 * x + 1] = (unsigned char)v;
                    ++*changed;
                }
            }
        }
        else
        {
            /* packed rows are planar (all reds, all greens, all blues); unpacked ones are xRGB */
            size_t step = raw ? 4 : 1, rs = raw ? 1 : (cc - 3) * (size_t)w;
            size_t sw = (size_t)w;
            size_t gs = raw ? 2u : rs + sw, bs = raw ? 3u : gs + sw;
            ok = got >= (raw ? (size_t)w * 4 : (size_t)w * cc);
            for (int x = 0; ok && x < w; ++x)
            {
                unsigned r = row[rs + (size_t)x * step], g = row[gs + (size_t)x * step], b = row[bs + (size_t)x * step];
                if (evnb_colour(&r, &g, &b))
                {
                    row[rs + (size_t)x * step] = (unsigned char)r, row[gs + (size_t)x * step] = (unsigned char)g;
                    row[bs + (size_t)x * step] = (unsigned char)b;
                    ++*changed;
                }
            }
        }
        if (!ok)
            break;
        if (raw)
            evnb_put(o, row, got);
        else
        {
            size_t m = evnb_pack(row, got, unit, packed);
            unsigned char l[2] = { (unsigned char)(m >> 8), (unsigned char)m };
            if (rb > 250)
                evnb_put(o, l, 2);
            else if (m <= 255)
                evnb_put(o, l + 1, 1);
            else
                ok = 0;
            evnb_put(o, packed, m);
        }
    }
    free(row), free(packed);
    *at = p;
    return ok && !o->bad;
}

/* A version 2 PICT with its reds made blue; NULL if it has no red or is a kind we don't read. */
static inline unsigned char* evnb_recolour_pict(const unsigned char* d, size_t n, size_t* out_n)
{
    EvnbBuf o = { 0 };
    unsigned changed = 0;
    size_t p = 10;
    if (!d || !out_n || n < 16)
        return NULL;
    evnb_put(&o, d, p);
    while (p + 2 <= n)
    {
        unsigned op = evnb_16(d + p);
        size_t s = p + 2, len = 0;
        evnb_put(&o, d + p, 2);
        if (op == 0x00FF)
        {
            if (!changed || o.bad)
                break;
            if (o.n > UINT16_MAX)
            {
                free(o.p);
                return NULL;
            }
            o.p[0] = (unsigned char)(o.n >> 8);
            o.p[1] = (unsigned char)o.n;
            *out_n = o.n;
            return o.p;
        }
        if (op == 0x98 || op == 0x99 || op == 0x9A || op == 0x9B)
        {
            if (!evnb_bitmap(d, n, &s, op, &o, &changed))
                break;
            p = s + (s & 1); /* opcodes start on even offsets */
            if (o.n & 1)
                evnb_put(&o, "", 1);
            continue;
        }
        if (op == 0x0011 || op == 0x00A0)
            len = 2;
        else if (op == 0x0C00)
            len = 24;
        else if ((op == 0x0001) && s + 2 <= n)
            len = evnb_16(d + s);
        else if (op == 0x00A1 && s + 4 <= n)
            len = 4 + evnb_16(d + s + 2);
        else if (op == 0x001A || op == 0x001B || op == 0x001D || op == 0x001F)
            len = 6;
        else if (op != 0x0000 && op != 0x001E)
            break;
        len += len & 1;
        if (s + len > n)
            break;
        evnb_put(&o, d + s, len);
        p = s + len;
    }
    free(o.p);
    return NULL;
}

/* The menu highlight colours in cölr 128 (0x00RRGGBB): the outfitter/shipyard grid (bright, dim),
 * the list highlight and the escort highlight. Returns how many were red and are now teal. */
static inline int evnb_recolour_colr(unsigned char* c, size_t n)
{
    static const size_t at[] = { 86, 90, 150, 154 };
    int changed = 0;
    for (size_t i = 0; i < sizeof at / sizeof at[0]; ++i)
    {
        if (!c || at[i] + 4 > n)
            continue;
        unsigned char* e = c + at[i];
        unsigned r = e[1], g = e[2], b = e[3];
        if (evnb_colour(&r, &g, &b))
            e[1] = (unsigned char)r, e[2] = (unsigned char)g, e[3] = (unsigned char)b, ++changed;
    }
    return changed;
}

/* A resource for the generated .rez: a PICT, or (colr set) a colr. PICTs must come first. */
typedef struct { int16_t id; unsigned char* data; size_t n; int colr; } EvnbPict;

static inline void evnb_le(unsigned char* p, uint32_t v) { p[0] = (unsigned char)v, p[1] = (unsigned char)(v >> 8), p[2] = (unsigned char)(v >> 16), p[3] = (unsigned char)(v >> 24); }
static inline void evnb_be(unsigned char* p, uint32_t v) { p[0] = (unsigned char)(v >> 24), p[1] = (unsigned char)(v >> 16), p[2] = (unsigned char)(v >> 8), p[3] = (unsigned char)v; }

/* A BRGR .rez holding PICTs and an optional cölr palette, written atomically. */
static inline int evnb_write_rez(const char* path, const EvnbPict* it, int count)
{
    if (!path || !*path || !it || count <= 0 || (uint64_t)count > (UINT32_MAX - 32u) / 266u)
        return 0;
    size_t path_n = strlen(path);
    char tmp[1400];
    if (path_n > sizeof tmp - 5u)
        return 0;
    memcpy(tmp, path, path_n);
    memcpy(tmp + path_n, ".tmp", 5);
    uint64_t entries64 = (uint64_t)(unsigned)count + 1u;
    uint64_t map_size64 = 32u + 266u * (uint64_t)(unsigned)count;
    uint64_t data_off64 = 37u + 12u * entries64;
    if (map_size64 > UINT32_MAX || data_off64 > UINT32_MAX)
        return 0;
    for (int i = 0; i < count; ++i)
    {
        if (!it[i].data || !it[i].n || it[i].n > UINT32_MAX || data_off64 + it[i].n > UINT32_MAX)
            return 0;
        data_off64 += it[i].n;
    }
    if (data_off64 + map_size64 > UINT32_MAX)
        return 0;
    int has_pict = 0, has_colr = 0;
    for (int i = 0; i < count; ++i)
        *(it[i].colr ? &has_colr : &has_pict) = 1;
    map_size64 -= 12u * (uint64_t)(2 - has_pict - has_colr);
    uint32_t entries = (uint32_t)entries64, map_size = (uint32_t)map_size64;
    uint32_t map_off = (uint32_t)data_off64, off = (uint32_t)(37u + 12u * entries64);
    FILE* f = fopen(tmp, "wb");
    if (!f)
        return 0;
    unsigned char h[24], e[12] = { 0 }, m[32], r[266];
    memcpy(h, "BRGR", 4);
    evnb_le(h + 4, 1), evnb_le(h + 8, 12u + 12u * entries + 13u);
    evnb_le(h + 12, 1), evnb_le(h + 16, 1), evnb_le(h + 20, entries);
    int ok = fwrite(h, 1, sizeof h, f) == sizeof h;
    for (int i = 0; i < count; ++i)
    {
        evnb_le(e, off), evnb_le(e + 4, (uint32_t)it[i].n);
        ok = ok && fwrite(e, 1, 12, f) == 12;
        off += (uint32_t)it[i].n;
    }
    evnb_le(e, map_off), evnb_le(e + 4, map_size);
    evnb_le(e + 8, 12u + 12u * entries);
    ok = ok && fwrite(e, 1, 12, f) == 12;
    ok = ok && fwrite("resource.map", 1, 13, f) == 13;
    for (int i = 0; i < count; ++i)
        ok = ok && fwrite(it[i].data, 1, it[i].n, f) == it[i].n;
    int picts = 0;
    while (picts < count && !it[picts].colr) ++picts;
    int colrs = count - picts, types = (picts > 0) + (colrs > 0);
    uint32_t list = 8u + 12u * (uint32_t)types;
    evnb_be(m, 8), evnb_be(m + 4, (uint32_t)types);
    size_t at = 8;
    if (picts)
    {
        memcpy(m + at, "PICT", 4);
        evnb_be(m + at + 4, list), evnb_be(m + at + 8, (uint32_t)picts);
        at += 12;
    }
    if (colrs)
    {
        memcpy(m + at, "c\x9A" "lr", 4);
        evnb_be(m + at + 4, list + 266u * (uint32_t)picts), evnb_be(m + at + 8, (uint32_t)colrs);
        at += 12;
    }
    ok = ok && fwrite(m, 1, at, f) == at;
    for (int i = 0; i < count; ++i)
    {
        memset(r, 0, sizeof r);
        evnb_be(r, (uint32_t)i + 1u);
        memcpy(r + 4, it[i].colr ? "c\x9A" "lr" : "PICT", 4);
        r[8] = (unsigned char)((uint16_t)it[i].id >> 8);
        r[9] = (unsigned char)it[i].id;
        ok = ok && fwrite(r, 1, sizeof r, f) == sizeof r;
    }
    if (fclose(f) != 0) ok = 0;
    if (ok) ok = rename(tmp, path) == 0;
    if (!ok) remove(tmp);
    return ok;
}
#endif