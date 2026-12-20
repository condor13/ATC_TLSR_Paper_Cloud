// Pet scene: static art from pet_art.h (house, tree, lantern, bunny...) plus
// weather drawn here (sky, sun, moon, stars, clouds, rain, snow, fog, wind).
// Drawn on the mockup grid: rows of the 80 row drawing, the scene then moves up
// 2 rows to make room for the cobbles (see Firmware/tools/pet_art.py).
#include <stdint.h>
#include <string.h>
#include "pet.h"
#include "pet_art.h"
#include "pager.h"

#define G(y) ((y)-2) // mockup row -> canvas row

enum
{
    PH_DAY,
    PH_DAWN,
    PH_DUSK,
    PH_NIGHT
};

static const uint8_t bayer[4][4] = {{0, 8, 2, 10}, {12, 4, 14, 6}, {3, 11, 1, 9}, {15, 7, 13, 5}};

// Sunrise / sunset (minutes) per month when the phone has not sent any: ~48 N
static const uint16_t sun_table[12][2] = {
    {470, 1010}, {440, 1050}, {395, 1090}, {400, 1180}, {355, 1215}, {330, 1245},
    {345, 1240}, {380, 1200}, {420, 1145}, {460, 1090}, {440, 1000}, {470, 985}};

static uint8_t *cv;
static uint32_t rnd_state;

static uint32_t rnd(void)
{
    uint32_t x = rnd_state;
    x ^= x << 13;
    x ^= x >> 17;
    x ^= x << 5;
    rnd_state = x;
    return x;
}

static int rnd_range(int lo, int hi) // lo .. hi-1
{
    return lo + (int)(rnd() % (uint32_t)(hi - lo));
}

static void put(int x, int y, uint8_t v)
{
    if ((unsigned)x >= PET_W || (unsigned)y >= PET_H)
        return;
    int i = y * PET_W + x;
    int s = (i & 3) * 2;
    cv[i >> 2] = (cv[i >> 2] & ~(3 << s)) | (v << s);
}

static int get(int x, int y)
{
    if ((unsigned)x >= PET_W || (unsigned)y >= PET_H)
        return -1;
    return pet_get(cv, x, y);
}

// mockup coordinates
static void gput(int x, int y, uint8_t v) { put(x, G(y), v); }
static int gget(int x, int y) { return get(x, G(y)); }
static int paper(int x, int y) { return gget(x, y) == PET_PAPER; }

static void layer_each(uint8_t id, int dx, int dy, void (*fn)(int, int, uint8_t, uint8_t))
{
    const pet_layer_t *l = &pet_layers[id];
    const uint8_t *p = pet_art_data + l->offset;
    int n = l->w * l->h;
    int col = 0, row = 0;
    while (n > 0)
    {
        uint8_t b = *p++;
        uint8_t v = b >> 6;
        int run = (b & 63) + 1;
        n -= run;
        while (run--)
        {
            if (v != 3)
                fn(l->x + col + dx, l->y + row + dy, v, l->mode);
            if (++col == l->w)
            {
                col = 0;
                row++;
            }
        }
    }
}

static void blit_px(int x, int y, uint8_t v, uint8_t mode)
{
    if (mode == 0 || get(x, y) == PET_PAPER)
        put(x, y, v);
}

static void blit(uint8_t id, int dx, int dy)
{
    layer_each(id, dx, dy, blit_px);
}

// ------------------------------------------------------------------ inputs

uint8_t pet_set_weather(const uint8_t *d, int len)
{
    if (len < PET_WEATHER_LEN)
        return 0;
    pet_weather_t w;
    w.valid = 1;
    w.kind = d[0];
    w.intensity = d[1] > 3 ? 3 : d[1];
    w.cloud = d[2] > 100 ? 100 : d[2];
    w.wind = d[3];
    w.gust = d[4];
    w.wind_x = (int8_t)d[5];
    w.feels = (int8_t)d[6];
    w.humidity = d[7];
    w.visibility = d[8];
    w.sunrise = d[9] | (d[10] << 8);
    w.sunset = d[11] | (d[12] << 8);
    w.temp_min = (int8_t)d[13];
    w.temp_max = (int8_t)d[14];
    w.rain_chance = d[15];
    w.uv = d[16];
    w.snow_cm = d[17];
    w.moon = d[18] % 30;
    w.season = d[19] <= PET_WINTER ? d[19] : 0xFF;
    w.is_day = d[20];
    if (w.sunrise >= 1440 || w.sunset >= 1440 || w.sunset <= w.sunrise)
        w.sunrise = w.sunset = 0; // polar day / night or unknown: use the table
    pet_weather = w;
    return 1;
}

static int month_of(uint32_t t) // 1..12
{
    int32_t z = t / 86400 + 719468;
    uint32_t doe = (uint32_t)(z % 146097);
    uint32_t yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    uint32_t doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    uint32_t mp = (5 * doy + 2) / 153;
    return mp < 10 ? mp + 3 : mp - 9;
}

static void sun_times(uint32_t t, int *rise, int *set)
{
    if (pet_weather.valid && pet_weather.sunset)
    {
        *rise = pet_weather.sunrise;
        *set = pet_weather.sunset;
        return;
    }
    int m = month_of(t) - 1;
    *rise = sun_table[m][0];
    *set = sun_table[m][1];
}

static int day_phase(uint32_t t)
{
    int rise, set;
    sun_times(t, &rise, &set);
    int m = (t / 60) % 1440;
    if (m >= rise - 40 && m < rise + 40)
        return PH_DAWN;
    if (m >= set - 40 && m < set + 40)
        return PH_DUSK;
    return (m >= rise && m < set) ? PH_DAY : PH_NIGHT;
}

static void (*solo_plot)(int, int, uint8_t);
static int solo_dx, solo_dy;
static void solo_px(int x, int y, uint8_t v, uint8_t mode)
{
    (void)mode;
    solo_plot(x + solo_dx, y + solo_dy, v);
}

void pet_draw_bunny(int x, int y, uint32_t t, int8_t temp, void (*plot)(int x, int y, uint8_t v))
{
    const pet_layer_t *b = &pet_layers[ART_BUNNY];
    int feels = pet_weather.valid ? pet_weather.feels : (temp != -128 ? temp : 15);
    uint8_t stormy = pet_weather.valid && (pet_weather.kind == PET_WX_THUNDER || pet_weather.kind == PET_WX_HAIL);
    solo_plot = plot;
    solo_dx = x - b->x;
    solo_dy = y - b->y;
    layer_each(ART_BUNNY, 0, 0, solo_px);
    if (t > 1600000000UL && day_phase(t) == PH_NIGHT && !stormy)
        layer_each(ART_BUNNY_SLEEP, 0, 0, solo_px);
    if (stormy)
        layer_each(ART_BUNNY_SCARED, 0, 0, solo_px);
    if (feels <= 5 || (pet_weather.valid && pet_weather.snow_cm))
        layer_each(ART_BUNNY_SCARF, 0, 0, solo_px);
}

static int moon_age(uint32_t t)
{
    if (pet_weather.valid)
        return pet_weather.moon;
    // days since the new moon of 2000-01-06 18:14 UTC, modulo 29.53 days (42524 minutes)
    uint32_t mins = t / 60;
    uint32_t ref = 947182440UL / 60; // 2000-01-06 18:14 UTC
    if (mins < ref)
        return 0;
    return ((mins - ref) % 42524) / 1440;
}

// ------------------------------------------------------------------ sky

static void draw_dither_sky(void)
{
    for (int y = 0; y < 62; y++)
        for (int x = 0; x < PET_W; x++)
            if (bayer[y & 3][x & 3] * 124 < 11 * (62 - y))
                gput(x, y, PET_INK);
}

static void draw_stars(int count)
{
    for (int i = 0; i < count; i++)
    {
        int x = rnd_range(2, PET_W - 2), y = rnd_range(1, 48);
        int k = rnd() % 100;
        if (k < 60)
            gput(x, y, PET_INK);
        else if (k < 85)
        {
            gput(x, y, PET_INK);
            gput(x + 1, y, PET_INK);
            gput(x - 1, y, PET_INK);
            gput(x, y + 1, PET_INK);
            gput(x, y - 1, PET_INK);
        }
        else // sparkle
        {
            for (int d = 1; d <= 2; d++)
            {
                gput(x + d, y, PET_INK);
                gput(x - d, y, PET_INK);
                gput(x, y + d, PET_INK);
                gput(x, y - d, PET_INK);
            }
            gput(x, y, PET_PAPER);
        }
    }
}

static uint8_t isqrt(uint16_t v)
{
    uint8_t r = 0;
    while ((r + 1) * (r + 1) <= v)
        r++;
    return r;
}

static uint8_t in_disc100(int dx, int dy, int r2x100)
{
    return (dx * dx + dy * dy) * 100 <= r2x100;
}

// cos(2 pi age / 29.53) x 64
static const int8_t moon_cos[30] = {64, 63, 58, 51, 42, 31, 19, 5, -8, -22, -34, -45, -53, -60, -63,
                                    -64, -62, -57, -49, -40, -28, -15, -2, 12, 25, 37, 47, 55, 61, 64};

// Drawn in day colours: the whole night scene is inverted, so ink = pale moon
static void draw_moon(int age)
{
    const int cx = 128, cy = 16, r = 11;
    int c = moon_cos[age % 30];
    uint8_t waxing = age < 15;
    uint8_t face = age >= 9 && age <= 21;
    for (int dy = -r; dy <= r; dy++)
    {
        int hw = isqrt(r * r - dy * dy);
        for (int dx = -r; dx <= r; dx++)
        {
            if (!in_disc100(dx, dy, r * r * 100))
                continue;
            int x = cx + dx, y = cy + dy;
            uint8_t edge = !in_disc100(dx, dy, (r - 1) * (r - 1) * 100 + 100);
            uint8_t lit = waxing ? dx * 64 > c * hw : dx * 64 < -c * hw;
            if (age == 15 || age == 14)
                lit = 1;
            if (lit)
            {
                uint8_t crater = in_disc100(dx - 5, dy + 6, 484) || in_disc100(dx + 7, dy - 5, 225) || in_disc100(dx - 6, dy - 7, 144);
                gput(x, y, (crater && bayer[G(y) & 3][x & 3] < 8) ? PET_PAPER : PET_INK);
            }
            else
                gput(x, y, (edge || bayer[G(y) & 3][x & 3] < 2) ? PET_INK : PET_PAPER);
        }
    }
    if (face) // sleepy eyes and a small "o"
    {
        static const int8_t f[][2] = {{-6, -1}, {-5, 0}, {-4, 0}, {-3, -1}, {1, -1}, {2, 0}, {3, 0}, {4, -1}, {-1, 4}, {0, 4}, {-1, 5}, {0, 5}};
        for (unsigned i = 0; i < sizeof(f) / sizeof(f[0]); i++)
            if (gget(cx + f[i][0], cy + f[i][1]) == PET_INK)
                gput(cx + f[i][0], cy + f[i][1], PET_PAPER);
    }
}

static void cloud(uint8_t id, uint8_t dark, int cx, int cy)
{
    // the cloud layers are drawn around (60, 30) in canvas rows
    blit(id, cx - 60, G(cy) - 30);
    if (dark)
        blit(id + 1, cx - 60, G(cy) - 30);
}

static void draw_birds(void)
{
    static const uint8_t b[3][2] = {{92, 12}, {100, 17}, {108, 10}};
    for (int i = 0; i < 3; i++)
    {
        int x = b[i][0], y = b[i][1];
        gput(x - 2, y - 1, PET_INK);
        gput(x - 1, y, PET_INK);
        gput(x + 1, y, PET_INK);
        gput(x + 2, y - 1, PET_INK);
    }
}

// Little swooshes across the sky, curling at the downwind end
static void draw_wind(int count, int dir)
{
    for (int i = 0; i < count; i++)
    {
        int len = rnd_range(8, 14);
        int x = rnd_range(4, PET_W - 20), y = rnd_range(4, 34);
        for (int k = 0; k < len; k++)
            if (paper(x + k, y))
                gput(x + k, y, PET_INK);
        int e = dir > 0 ? x + len : x - 1;
        gput(e, y - 1, PET_INK);
        gput(e, y - 2, PET_INK);
        gput(e - dir, y - 3, PET_INK);
        gput(e - 2 * dir, y - 2, PET_INK);
    }
}

// ------------------------------------------------------------------ weather

static int clampi(int v, int lo, int hi)
{
    return v < lo ? lo : v > hi ? hi : v;
}

static void draw_rain(int count, int len, int wind_x)
{
    for (int i = 0; i < count; i++)
    {
        int x = rnd_range(0, PET_W), y = rnd_range(0, 76);
        uint8_t ok = 1;
        for (int k = 0; k < len && ok; k++)
            ok = paper(x + k * wind_x / 25, y + k);
        if (!ok)
            continue;
        for (int k = 0; k < len; k++)
            gput(x + k * wind_x / 25, y + k, PET_INK);
    }
}

static void draw_hail(int count)
{
    for (int i = 0; i < count; i++)
    {
        int x = rnd_range(0, PET_W), y = rnd_range(0, i < count / 4 ? 79 : 76);
        if (i < count / 4)
            y = 78; // lying on the ground
        if (paper(x, y) && paper(x + 1, y) && paper(x, y - 1) && paper(x + 1, y - 1))
        {
            gput(x, y, PET_INK);
            gput(x + 1, y, PET_INK);
            gput(x, y - 1, PET_INK);
            gput(x + 1, y - 1, PET_INK);
        }
    }
}

static void draw_splashes(void)
{
    for (int x = 110; x < PET_W; x += 9)
        if (paper(x, 78) && paper(x - 1, 77) && paper(x + 1, 77))
        {
            gput(x - 1, 77, PET_INK);
            gput(x + 1, 77, PET_INK);
        }
    // a puddle by the lantern
    for (int x = 108; x <= 121; x++)
        gput(x, 79, PET_INK);
    for (int x = 111; x <= 118; x++)
        gput(x, 78, PET_PAPER);
    gput(110, 78, PET_INK);
    gput(119, 78, PET_INK);
}

static void draw_snowfall(int count, int wind_x)
{
    int dir = wind_x > 0 ? 1 : -1;
    uint8_t windy = wind_x >= 20 || wind_x <= -20;
    for (int i = 0; i < count; i++)
    {
        int x = rnd_range(0, PET_W), y = rnd_range(0, 75);
        if (rnd() % 100 < 35)
        {
            gput(x + 1, y, PET_INK);
            gput(x - 1, y, PET_INK);
            gput(x, y + 1, PET_INK);
            gput(x, y - 1, PET_INK);
            gput(x, y, PET_PAPER);
        }
        else
        {
            gput(x, y, PET_INK);
            if (windy) // blown sideways: a short streak behind
                gput(x - dir, y - 1, PET_INK);
        }
    }
}

static void draw_drift(int count, uint8_t season, int wind_x)
{
    int x0 = (wind_x >= 20 || wind_x <= -20) ? 100 : 150;
    for (int i = 0; i < count; i++)
    {
        int x = rnd_range(x0, 248), y = rnd_range(20, 78);
        if (!paper(x, y))
            continue;
        if (season == PET_SPRING)
            gput(x, y, PET_RED); // petals
        else
        {
            uint8_t v = season == PET_AUTUMN ? PET_RED : PET_INK;
            gput(x, y, v);
            gput(x + (wind_x < 0 ? -1 : 1), y, v);
            gput(x, y + 1, PET_INK);
        }
    }
}

static void draw_fog(int heavy)
{
    int a = heavy ? 4 : 2, b = heavy ? 2 : 1;
    for (int y = 0; y < 80; y++)
    {
        int band = (y / 7) % 3;
        if (band == 1)
            continue;
        int lim = band == 0 ? a : b;
        for (int x = 0; x < PET_W; x++)
            if (bayer[y & 3][x & 3] < lim && paper(x, y))
                gput(x, y, PET_INK);
    }
}

static void draw_patch(int unread)
{
    for (int x = 174; x < 197; x++)
    {
        gput(x, 79, PET_INK);
        if (x % 3 == 0)
            gput(x, 78, PET_INK);
    }
    for (int k = 0; k < unread && k < 4; k++)
        blit(ART_CARROT, 175 + k * 6, G(74));
}

// ------------------------------------------------------------------ scene

static uint8_t kind_from_icon(uint8_t icon)
{
    switch (icon)
    {
    case ICON_SUN:
        return PET_WX_CLEAR;
    case ICON_PARTLY:
        return PET_WX_PARTLY;
    case ICON_CLOUD:
        return PET_WX_CLOUDY;
    case ICON_RAIN:
        return PET_WX_RAIN;
    case ICON_SNOW:
        return PET_WX_SNOW;
    case ICON_STORM:
        return PET_WX_THUNDER;
    case ICON_FOG:
        return PET_WX_FOG;
    }
    return PET_WX_UNKNOWN;
}

// A small red heart with an ink outline, top left at mockup (x, y)
static void draw_heart(int x, int y)
{
    static const char *const rows[8] = {
        ".##...##.", "#rr#.#rr#", "#rrr#rrr#", "#rrrrrrr#",
        ".#rrrrr#.", "..#rrr#..", "...#r#...", "....#....",
    };
    for (int j = 0; j < 8; j++)
        for (int i = 0; i < 9; i++)
        {
            char c = rows[j][i];
            if (c != '.')
                gput(x + i, y + j, c == 'r' ? PET_RED : PET_INK);
        }
}

uint8_t pet_compose(uint8_t *canvas, uint32_t t, uint8_t unread, uint8_t weather_icon, int8_t temp, uint8_t mood)
{
    const pet_weather_t *w = &pet_weather;
    cv = canvas;
    memset(cv, 0, PET_CANVAS_BYTES);
    rnd_state = (t / 3600) * 2654435761UL ^ 0x5bd1e995UL; // same picture for the whole hour
    if (!rnd_state)
        rnd_state = 1;

    int phase = day_phase(t);
    uint8_t night = phase == PH_NIGHT;
    uint8_t lit = phase == PH_DUSK || night;
    int month = month_of(t);
    uint8_t season = (w->valid && w->season <= PET_WINTER) ? w->season : (uint8_t)(((month + 9) / 3) % 4); // Mar = spring
    uint8_t kind = w->valid ? w->kind : kind_from_icon(weather_icon);
    int intensity = w->valid ? w->intensity : 1;
    int feels = w->valid ? w->feels : (temp != -128 ? temp : 15);
    int wind_x = w->valid ? clampi(w->wind_x, -60, 60) : 0;
    int gust = w->valid ? w->gust : 0;
    int cover;
    if (w->valid)
        cover = w->cloud;
    else
        cover = kind == PET_WX_CLEAR ? 0 : kind == PET_WX_PARTLY ? 35 : kind == PET_WX_UNKNOWN ? 20 : 95;

    uint8_t stormy = kind == PET_WX_THUNDER || kind == PET_WX_HAIL;
    uint8_t rainy = kind == PET_WX_DRIZZLE || kind == PET_WX_RAIN || kind == PET_WX_FREEZING || stormy;
    uint8_t snowing = kind == PET_WX_SNOW;
    uint8_t precip = rainy || snowing;
    uint8_t snow_ground = snowing || (w->valid && w->snow_cm > 0);
    uint8_t fog = kind == PET_WX_FOG ? 2 : 0;
    if (w->valid && w->visibility < 10)
        fog = 2;
    else if (w->valid && (w->visibility < 40 || (w->humidity >= 97 && !precip)))
        fog = fog ? fog : 1;
    uint8_t clear_sky = cover < 70 && !precip && fog < 2;

    // sky
    if ((phase == PH_DAWN || phase == PH_DUSK) && !fog)
        draw_dither_sky();
    else if (cover >= 80 && !night && !fog && !snowing) // overcast: a faint grey sky
        for (int y = 0; y < 40; y++)
            for (int x = 0; x < PET_W; x++)
                if (bayer[y & 3][x & 3] < (y < 20 ? 2 : 1))
                    gput(x, y, PET_INK);
    if (night && cover < 50 && !precip)
        draw_stars(38 * (50 - cover) / 50 + 4);
    if (clear_sky)
    {
        if (phase == PH_DAY)
            blit(ART_SUN, 0, 0);
        else if (night)
            draw_moon(moon_age(t));
        else
            blit(ART_LOW_SUN, 0, 0);
    }
    if (cover >= 15)
    {
        uint8_t dark = precip || cover >= 90;
        if (cover < 45)
            cloud(ART_CLOUD_MID, dark, 136, 22);
        else
            cloud(ART_CLOUD_BIG, dark, 126, 19);
    }
    if (phase == PH_DAWN && !precip)
        draw_birds();
    int wind = w->valid ? w->wind : 0;
    if (wind >= 25 || gust >= 45)
        draw_wind(clampi(2 + (wind - 25) / 12, 2, 5), wind_x < 0 ? -1 : 1);
    if (rainy && kind != PET_WX_HAIL)
    {
        uint8_t drizzle = kind == PET_WX_DRIZZLE;
        draw_rain(drizzle ? 70 : 80 + 35 * intensity, (drizzle ? 2 : 3) + (intensity >= 2), wind_x);
    }

    // street
    blit(ART_HOUSE, 0, 0);
    blit(season == PET_AUTUMN ? ART_ITEM_PUMPKIN : season == PET_WINTER ? ART_ITEM_CANDLE : ART_ITEM_FLOWERS, 0, 0);
    if (season == PET_WINTER && phase != PH_DAY)
        gput(55, 65, PET_RED);
    if (lit)
        blit(ART_HOUSE_LIT, 0, 0);
    if (snow_ground)
        blit(ART_HOUSE_SNOW, 0, 0);
    if (snowing || kind == PET_WX_FREEZING || (snow_ground && season == PET_WINTER))
        blit(ART_HOUSE_ICICLES, 0, 0);
    if (season == PET_WINTER || phase != PH_DAY || snowing || feels < 8)
        blit(ART_HOUSE_SMOKE, clampi(wind_x / 5, -8, 8), 0);
    blit(ART_TREE_SPRING + 2 * season, 0, 0);
    if (snow_ground)
        blit(ART_TREE_SPRING_SNOW + 2 * season, 0, 0);
    blit(ART_LANTERN, 0, 0);
    if (lit)
        blit(ART_LANTERN_LIT, 0, 0);
    if (snow_ground)
        blit(ART_LANTERN_SNOW, 0, 0);
    if (stormy)
    {
        blit(ART_BOLT, 97, G(25));
        if (intensity >= 1 || kind == PET_WX_HAIL)
            blit(ART_BOLT, 133, G(28));
    }
    if (!snow_ground && (season == PET_SPRING || season == PET_AUTUMN || wind >= 30))
        draw_drift((season == PET_AUTUMN ? 14 : 9) + wind / 4, season, wind_x);
    if (rainy && kind != PET_WX_DRIZZLE)
        draw_splashes();
    if (snow_ground)
        blit(ART_SNOWDRIFT, 0, 0);
    draw_patch(unread);

    // the bunny
    uint8_t asleep = night && !stormy;
    uint8_t scared = stormy || gust >= 70;
    uint8_t scarf = snow_ground || feels <= 5;
    if (rainy)
        blit((stormy || gust >= 50) ? ART_UMBRELLA_FLIP : ART_UMBRELLA_UP, 0, 0);
    else if (!snowing && w->valid && w->rain_chance >= 50)
        blit(ART_UMBRELLA_CLOSED, -45, 0); // leaning on the lantern side, just in case
    blit(ART_BUNNY, 0, 0);
    if (asleep)
        blit(ART_BUNNY_SLEEP, 0, 0);
    if (scared)
        blit(ART_BUNNY_SCARED, 0, 0);
    if (scarf)
        blit(ART_BUNNY_SCARF, 0, 0);
    if (rainy)
    {
        gput(162, 72, PET_INK); // paw on the handle
        gput(163, 72, PET_INK);
    }
    if (!asleep && !precip && phase == PH_DAY && w->valid && w->uv >= 6)
        blit(ART_SUNGLASSES, 0, 0);
    if (!asleep && !precip && feels >= 28)
        blit(ART_FAN, 0, 0);
    if (asleep && !mood)
        blit(ART_ZZZ, 0, 0);
    if (mood) // petted: a heart beside its head; fed: two (left, clear of the umbrella)
        draw_heart(133, 46);
    if (mood >= 2)
        draw_heart(135, 35);

    // in front
    if (snowing)
        draw_snowfall(40 + 30 * intensity, wind_x);
    if (kind == PET_WX_HAIL)
        draw_hail(60 + 20 * intensity);
    if (fog)
        draw_fog(fog == 2);
    blit(ART_COBBLES, 0, 0);
    if (!snow_ground)
        blit(ART_GRASS_SPRING + season, 0, 0);
    return night;
}
