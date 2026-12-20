#include <stdint.h>
#include "tl_common.h"
#include "main.h"
#include "epd.h"
#include "epd_spi.h"
#include "epd_bw_213.h"
#include "epd_bwr_213.h"
#include "epd_bwr_350.h"
#include "epd_bwy_350.h"
#include "epd_bw_213_ice.h"
#include "epd_bwr_154.h"
#include "drivers.h"
#include "stack/ble/ble.h"

#include "battery.h"

#include "OneBitDisplay.h"
#include "TIFF_G4.h"
extern const uint8_t ucMirror[];
#include "fonts_inter.h"
#include "pager.h"
#include "buttons.h"
#include "icons_material.h"
#include "flash.h"
#include "pet.h"

extern settings_struct settings;

RAM uint8_t epd_model = 0; // 0 = Undetected, 1 = BW213, 2 = BWR213, 3 = BWR154, 4 = BW213ICE, 5 = BWR350
const char *epd_model_string[] = {"NC", "BW213", "BWR213", "BWR154", "213ICE", "BWR350", "BWY350"};
RAM uint8_t epd_update_state = 0;

const char *BLE_conn_string[] = {"", "B"};
RAM uint8_t epd_temperature_is_read = 0;
RAM uint8_t epd_temperature = 0;

uint8_t epd_buffer[epd_buffer_size];
uint8_t epd_temp[epd_buffer_size]; // for OneBitDisplay to draw into
OBDISP obd;                        // virtual display structure
TIFFIMAGE tiff;
// The pet scene is composed in the TIFF decoder's memory: the two never run at the same time
typedef char pet_canvas_fits_in_tiff[sizeof(TIFFIMAGE) >= PET_CANVAS_BYTES ? 1 : -1];

// With this we can force a display if it wasnt detected correctly
void set_EPD_model(uint8_t model_nr)
{
    epd_model = model_nr;
}

// Here we detect what E-Paper display is connected
_attribute_ram_code_ void EPD_detect_model(void)
{
    EPD_init();
    // system power
    EPD_POWER_ON();

    WaitMs(10);
    // Reset the EPD driver IC
    gpio_write(EPD_RESET, 0);
    WaitMs(10);
    gpio_write(EPD_RESET, 1);
    WaitMs(10);

    // Here we neeed to detect it
    if (EPD_BWR_213_detect())
    {
        epd_model = 2;
    }
    else if (EPD_BWR_154_detect())// Right now this will never trigger, the 154 is same to 213BWR right now.
    {
        epd_model = 3;
    }
    else if (EPD_BW_213_ice_detect())
    {
        epd_model = 4;
    }
    else
    {
        epd_model = 1;
    }

    EPD_POWER_OFF();
}

_attribute_ram_code_ uint8_t EPD_read_temp(void)
{
    if (epd_temperature_is_read)
        return epd_temperature;

    if (!epd_model)
        EPD_detect_model();

    EPD_init();
    // system power
    EPD_POWER_ON();
    WaitMs(5);
    // Reset the EPD driver IC
    gpio_write(EPD_RESET, 0);
    WaitMs(10);
    gpio_write(EPD_RESET, 1);
    WaitMs(10);

    if (epd_model == 1)
        epd_temperature = EPD_BW_213_read_temp();
    else if (epd_model == 2)
        epd_temperature = EPD_BWR_213_read_temp();
    else if (epd_model == 3)
        epd_temperature = EPD_BWR_154_read_temp();
    else if (epd_model == 4)
        epd_temperature = EPD_BW_213_ice_read_temp();
    else if (epd_model == 5)
        epd_temperature = EPD_BWR_350_read_temp();
    else if (epd_model == 6)
        epd_temperature = EPD_BWY_350_read_temp();

    EPD_POWER_OFF();

    epd_temperature_is_read = 1;

    return epd_temperature;
}

_attribute_ram_code_ void EPD_Display(unsigned char *image, int size, uint8_t full_or_partial)
{
    if (!epd_model)
        EPD_detect_model();

    EPD_init();
    // system power
    EPD_POWER_ON();
    WaitMs(5);
    // Reset the EPD driver IC
    gpio_write(EPD_RESET, 0);
    WaitMs(10);
    gpio_write(EPD_RESET, 1);
    WaitMs(10);

    if (epd_model == 1)
        epd_temperature = EPD_BW_213_Display(image, size, full_or_partial);
    else if (epd_model == 2)
        epd_temperature = EPD_BWR_213_Display(image, size, full_or_partial);
    else if (epd_model == 3)
        epd_temperature = EPD_BWR_154_Display(image, size, full_or_partial);
    else if (epd_model == 4)
        epd_temperature = EPD_BW_213_ice_Display(image, size, full_or_partial);
    else if (epd_model == 5)
        epd_temperature = EPD_BWR_350_Display(image, size, full_or_partial);
    else if (epd_model == 6)
        epd_temperature = EPD_BWY_350_Display(image, size, full_or_partial);

    epd_temperature_is_read = 1;
    epd_update_state = 1;
}

_attribute_ram_code_ void epd_set_sleep(void)
{
    if (!epd_model)
        EPD_detect_model();

    if (epd_model == 1)
        EPD_BW_213_set_sleep();
    else if (epd_model == 2)
        EPD_BWR_213_set_sleep();
    else if (epd_model == 3)
        EPD_BWR_154_set_sleep();
    else if (epd_model == 4)
        EPD_BW_213_ice_set_sleep();
    else if (epd_model == 5)
        EPD_BWR_350_set_sleep();
    else if (epd_model == 6)
        EPD_BWY_350_set_sleep();

    EPD_POWER_OFF();
    epd_update_state = 0;
}

_attribute_ram_code_ uint8_t epd_state_handler(void)
{
    switch (epd_update_state)
    {
    case 0:
        // Nothing todo
        break;
    case 1: // check if refresh is done and sleep epd if so
        if (epd_model == 1)
        {
            if (!EPD_IS_BUSY())
                epd_set_sleep();
        }
        else
        {
            if (EPD_IS_BUSY())
                epd_set_sleep();
        }
        break;
    }
    return epd_update_state;
}

// Rotate the drawing buffer into panel order. xor 0xFF turns drawn pixels black
// (black RAM: 1 = white), 0x00 keeps them set (inverse screens, red RAM).
_attribute_ram_code_ void FixBuffer(uint8_t *pSrc, uint8_t *pDst, uint16_t width, uint16_t height, uint8_t xor)
{
    int x, y;
    uint8_t *s, *d;
    for (y = 0; y < (height / 8); y++)
    { // byte rows
        d = &pDst[y];
        s = &pSrc[y * width];
        for (x = 0; x < width; x++)
        {
            d[x * (height / 8)] = ucMirror[s[width - 1 - x]] ^ xor; // flip (and invert)
        }                                                      // for x
    }                                                          // for y
}

_attribute_ram_code_ void TIFFDraw(TIFFDRAW *pDraw)
{
    uint8_t uc = 0, ucSrcMask, ucDstMask, *s, *d;
    int x, y;

    s = pDraw->pPixels;
    y = pDraw->y;                          // current line
    d = &epd_buffer[(249 * 16) + (y / 8)]; // rotated 90 deg clockwise
    ucDstMask = 0x80 >> (y & 7);           // destination mask
    ucSrcMask = 0;                         // src mask
    for (x = 0; x < pDraw->iWidth; x++)
    {
        // Slower to draw this way, but it allows us to use a single buffer
        // instead of drawing and then converting the pixels to be the EPD format
        if (ucSrcMask == 0)
        { // load next source byte
            ucSrcMask = 0x80;
            uc = *s++;
        }
        if (!(uc & ucSrcMask))
        { // black pixel
            d[-(x * 16)] &= ~ucDstMask;
        }
        ucSrcMask >>= 1;
    }
}

_attribute_ram_code_ void epd_display_tiff(uint8_t *pData, int iSize)
{
    // test G4 decoder
    memset(epd_buffer, 0xff, epd_buffer_size); // clear to white
    TIFF_openRAW(&tiff, 250, 122, BITDIR_MSB_FIRST, pData, iSize, TIFFDraw);
    TIFF_setDrawParameters(&tiff, 65536, TIFF_PIXEL_1BPP, 0, 0, 250, 122, NULL);
    TIFF_decode(&tiff);
    TIFF_close(&tiff);
    EPD_Display(epd_buffer, epd_buffer_size, 1);
}

extern uint8_t mac_public[6];
_attribute_ram_code_ void epd_display_char(uint8_t data)
{
    int i;
    for (i = 0; i < epd_buffer_size; i++)
    {
        epd_buffer[i] = data;
    }
    EPD_Display(epd_buffer, epd_buffer_size, 1);
}

_attribute_ram_code_ void epd_clear(void)
{
    memset(epd_buffer, 0x00, epd_buffer_size);
}


// ---------------------------------------------------------------------------
// Screens: minimal, Inter typeface, hairline rules, Material icons.
//
// Every screen is a paint function that draws with three inks: INK_FG (black,
// or white on inverse screens), INK_ACC (red on three colour panels, otherwise
// like INK_FG) and INK_KO (cut out of an INK_ACC shape). On a three colour
// panel the paint function runs twice: once for the black RAM and, from inside
// the driver, once more for the red RAM, so no third frame buffer is needed.
// ---------------------------------------------------------------------------

#define UI_MARGIN 6
#define UI_HEADER_BASE 15 // baseline of the small header text
#define UI_RULE_Y 21      // hairline under the header
#define UI_MAX_LINES 10

#define INK_FG 0
#define INK_ACC 1
#define INK_KO 2

static const GFXfont *const ui_small = &Inter_SemiBold_14;
static const GFXfont *const ui_clock = &InterDisplay_SemiBold_54;
static const GFXfont *const ui_body[] = {&InterDisplay_SemiBold_32, &Inter_Medium_23, &Inter_Medium_17};
static const char *const ui_weekday[] = {"SUNDAY", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY"};
static const char *const ui_month[] = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"};

// State of the refresh being drawn (only used during one epd_display* call)
static uint16_t ui_w, ui_h, ui_vh;
static uint8_t ui_red;        // accents go to the red layer
static uint8_t ui_pass;       // 0 = black layer, 1 = red layer
static uint32_t ui_red_sig;   // hash of what the red layer holds (pass 0)
static void (*ui_red_painter)(void);
static uint32_t ui_time;
static uint16_t ui_batt_mv;
static int ui_temp;
RAM static uint32_t ui_last_red_sig; // red layer on the panel now

// Drawing resolution of the detected panel (height rounded up to whole bytes)
static void epd_get_resolution(uint16_t *w, uint16_t *h)
{
    *w = 250;
    *h = 128; // 122 real pixel, but needed to have a full byte
    if (epd_model == 3)
    {
        *w = 200;
        *h = 200;
    }
    else if (epd_model == 4)
    {
        *w = 212;
        *h = 104;
    }
    // models 5/6 (3.5") are placeholders and use the 2.13" layout for now
}

void epd_get_size(uint16_t *w, uint16_t *h)
{
    epd_get_resolution(w, h);
    if (*h == 128)
        *h = 122;
}

uint8_t epd_has_red(void)
{
    return epd_model == 2 || epd_model == 3; // BWR 2.13" and 1.54"
}

// Pixel colour of an ink in the current pass, -1 = not drawn in this pass
static int ui_ink(uint8_t ink)
{
    if (!ui_red)
        return ink == INK_KO ? 0 : 1;
    if (ui_pass == 0)
        return ink == INK_FG ? 1 : -1;
    return ink == INK_ACC ? 1 : (ink == INK_KO ? 0 : -1);
}

static void ui_sig(uint8_t ink, int a, int b)
{
    if (ink != INK_FG && ui_pass == 0)
        ui_red_sig = ui_red_sig * 31 + (uint32_t)(a * 1009 + b * 7 + ink + 1);
}

static int text_width(const GFXfont *font, const char *s, int len)
{
    int w = 0;
    for (int i = 0; i < len; i++)
    {
        uint8_t c = s[i];
        if (c < font->first || c > font->last)
            continue;
        w += font->glyph[c - font->first].xAdvance;
    }
    return w;
}

// Height of capital letters above the baseline, used for top alignment
static int cap_height(const GFXfont *font)
{
    uint8_t c = ('H' >= font->first && 'H' <= font->last) ? 'H' : '0';
    return -font->glyph[c - font->first].yOffset;
}

static void draw_text(const GFXfont *font, int x, int y, const char *s, int len, uint8_t ink)
{
    char buff[72];
    if (len < 0)
        len = strlen(s);
    if (len > (int)sizeof(buff) - 1)
        len = sizeof(buff) - 1;
    memcpy(buff, s, len);
    buff[len] = 0;
    for (int i = 0; i < len; i++)
        ui_sig(ink, x + i, y * 131 + buff[i]);
    int c = ui_ink(ink);
    if (c >= 0)
        obdWriteStringCustom(&obd, (GFXfont *)font, x, y, buff, c);
}

static void draw_icon(const GFXfont *font, int x, int base, uint8_t icon, uint8_t ink)
{
    char s = icon;
    if (icon)
        draw_text(font, x, base, &s, 1, ink);
}

static void draw_hline(int x0, int x1, int y)
{
    int c = ui_ink(INK_FG);
    if (c >= 0)
        obdDrawLine(&obd, x0, y, x1, y, c, 0);
}

static void draw_rect(int x0, int y0, int x1, int y1, uint8_t filled, uint8_t ink)
{
    ui_sig(ink, x0 + y0 * 7, x1 + y1 * 13 + filled);
    int c = ui_ink(ink);
    if (c >= 0)
        obdRectangle(&obd, x0, y0, x1, y1, c, filled);
}

static void draw_disc(int cx, int cy, int r, uint8_t filled, uint8_t ink)
{
    ui_sig(ink, cx + r * 3, cy + filled);
    int c = ui_ink(ink);
    if (c < 0)
        return;
    for (int y = -r; y <= r; y++)
        for (int x = -r; x <= r; x++)
        {
            int d = x * x + y * y;
            if (d <= r * r + r && (filled || d >= (r - 1) * (r - 1) + (r - 1)))
                obdSetPixel(&obd, cx + x, cy + y, c, 0);
        }
}

// Battery outline with a proportional fill, right edge at x, top at y
static void draw_battery(int x, int y, uint8_t level, uint8_t ink)
{
    int w = 19, h = 9;
    draw_rect(x - w, y, x - 2, y + h - 1, 0, ink);
    draw_rect(x - 1, y + 3, x, y + h - 4, 1, ink);
    int fill = (w - 5) * level / 100;
    if (fill > 0)
        draw_rect(x - w + 2, y + 2, x - w + 2 + fill - 1, y + h - 3, 1, ink);
}

// Accent pill with the text cut out, right edge at x_right. Returns its width.
static int draw_pill(int x_right, int base, const char *text, int len)
{
    int tw = text_width(ui_small, text, len);
    int r = 7;
    int w = tw + 10;
    if (w < 2 * r + 1)
        w = 2 * r + 1;
    int top = base - 12;
    int x0 = x_right - w + 1;
    draw_disc(x0 + r, top + r, r, 1, INK_ACC);
    draw_disc(x_right - r, top + r, r, 1, INK_ACC);
    draw_rect(x0 + r, top, x_right - r, top + 2 * r, 1, INK_ACC);
    draw_text(ui_small, x0 + (w - tw) / 2, base, text, len, INK_KO);
    return w;
}

// Truncate s (len chars) so that it fits max_w, returns the new length
static int fit_width(const GFXfont *font, const char *s, int len, int max_w)
{
    while (len > 0 && text_width(font, s, len) > max_w)
        len--;
    return len;
}

// days since 1970-01-01 -> civil date (Howard Hinnant's algorithm)
static void civil_from_days(int32_t z, int *y, int *m, int *d)
{
    z += 719468;
    int32_t era = (z >= 0 ? z : z - 146096) / 146097;
    uint32_t doe = (uint32_t)(z - era * 146097);
    uint32_t yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    int32_t yy = (int32_t)yoe + era * 400;
    uint32_t doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    uint32_t mp = (5 * doy + 2) / 153;
    *d = doy - (153 * mp + 2) / 5 + 1;
    *m = mp < 10 ? mp + 3 : mp - 9;
    *y = yy + (*m <= 2);
}

#define TIME_IS_SET(t) ((t) > 1600000000UL) // phone has synced the clock

static int format_clock(char *buff, uint32_t t)
{
    if (!TIME_IS_SET(t))
        return sprintf(buff, "--:--");
    return sprintf(buff, "%02d:%02d", (int)((t / 3600) % 24), (int)((t / 60) % 60));
}

// Draw one screen: black layer now, red layer when the driver asks for it.
static void ui_render(void (*paint)(void), uint8_t full_or_partial)
{
    if (!epd_model)
        EPD_detect_model();
    epd_get_resolution(&ui_w, &ui_h);
    ui_vh = (ui_h == 128) ? 122 : ui_h;
    ui_red = epd_has_red() && settings.red_accents;
    ui_pass = 0;
    ui_red_sig = 0;
    obdCreateVirtualDisplay(&obd, ui_w, ui_h, epd_temp);
    obdFill(&obd, 0, 0);
    paint();
    FixBuffer(epd_temp, epd_buffer, ui_w, ui_h, settings.inverse ? 0x00 : 0xFF);
    ui_red_painter = 0;
    if (ui_red)
    {
        // the partial waveform leaves red pixels alone, so a new red layer
        // needs a full refresh
        if (ui_red_sig != ui_last_red_sig)
            full_or_partial = 1;
        ui_last_red_sig = ui_red_sig;
        if (ui_red_sig)
            ui_red_painter = paint;
    }
    else
        ui_last_red_sig = 0;
    EPD_Display(epd_buffer, ui_w * ui_h / 8, full_or_partial);
    ui_red_painter = 0;
}

_attribute_ram_code_ uint8_t epd_load_red_plane(int size)
{
    if (ui_red_painter)
    {
        // the black RAM is loaded already, so epd_buffer can be reused
        ui_pass = 1;
        obdFill(&obd, 0, 0);
        ui_red_painter();
        ui_pass = 0;
        FixBuffer(epd_temp, epd_buffer, ui_w, ui_h, 0x00);
        EPD_LoadImage(epd_buffer, size, 0x26);
        return 1;
    }
    EPD_WriteCmd(0x26);
    for (int i = 0; i < size; i++)
        EPD_WriteData(0x00);
    return 0;
}

// Header of the idle screens: date left; unread, connection and battery right
static void paint_status_header(void)
{
    char buff[48];
    int n;
    int w = ui_w;
    uint8_t level = get_battery_level(ui_batt_mv);
    uint8_t low = level <= PAGER_BATTERY_LOW;

    int x = w - UI_MARGIN;
    draw_battery(x, UI_HEADER_BASE - 9, level, low ? INK_ACC : INK_FG);
    x -= 19;
    if (low)
    {
        n = sprintf(buff, "LOW");
        x -= 4 + text_width(ui_small, buff, n);
        draw_text(ui_small, x, UI_HEADER_BASE, buff, n, INK_ACC);
    }
    x -= 8;
    draw_disc(x - 3, UI_HEADER_BASE - 5, 3, ble_get_connected(), INK_FG);
    x -= 6 + 7;
    if (pager.unread)
    {
        n = pager.unread > 99 ? sprintf(buff, "99+") : sprintf(buff, "%d", pager.unread);
        x -= draw_pill(x, UI_HEADER_BASE, buff, n) + 6;
    }

    // date, or a hint until the phone has set the clock
    if (TIME_IS_SET(ui_time))
    {
        int y, m, d;
        civil_from_days(ui_time / 86400, &y, &m, &d);
        n = sprintf(buff, "%s %d %s", ui_weekday[(ui_time / 86400 + 4) % 7], d, ui_month[m - 1]);
    }
    else
        n = sprintf(buff, "OPEN THE APP TO SET TIME");
    n = fit_width(ui_small, buff, n, x - UI_MARGIN);
    draw_text(ui_small, UI_MARGIN, UI_HEADER_BASE, buff, n, INK_FG);
}

// Footer right: phone battery, weather icon, temperature. Returns the free x.
static int paint_footer_right(int base)
{
    char buff[16];
    int n, x;
    int w = ui_w;
    uint8_t weather = pager_ambient.weather_icon && pager_ambient.weather_temp != -128;
    n = sprintf(buff, "%d", weather ? pager_ambient.weather_temp : ui_temp);
    x = w - UI_MARGIN - 7 - text_width(ui_small, buff, n);
    draw_text(ui_small, x, base, buff, n, INK_FG);
    draw_disc(w - UI_MARGIN - 3, base - cap_height(ui_small) + 2, 2, 0, INK_FG); // degree sign
    if (weather)
    {
        x -= 19;
        draw_icon(&Icons_16, x, base + 3, pager_ambient.weather_icon, INK_FG);
    }
    if (pager_ambient.phone_battery <= 100)
    {
        uint8_t phone_low = pager_ambient.phone_battery <= PAGER_BATTERY_LOW;
        n = sprintf(buff, "%d%%", pager_ambient.phone_battery);
        x -= 10 + text_width(ui_small, buff, n);
        draw_text(ui_small, x, base, buff, n, phone_low ? INK_ACC : INK_FG);
        x -= 15;
        draw_icon(&Icons_16, x, base + 3, ICON_PHONE, phone_low ? INK_ACC : INK_FG);
    }
    return x;
}

// One pixel of the art in pet.c: ink, red (accent ink) or paper (left alone)
static void plot_art(int x, int y, uint8_t v)
{
    if (v == PET_PAPER)
        return;
    uint8_t ink = v == PET_RED ? INK_ACC : INK_FG;
    if (ink != INK_FG && ui_pass == 0)
        ui_red_sig = ui_red_sig * 31 + (uint32_t)(x * 1009 + y * 7 + 3);
    int c = ui_ink(ink);
    if (c >= 0)
        obdSetPixel(&obd, x, y, c, 0);
}

// Idle screen: date + status, clock with the bunny, next event, name, phone + weather
static void paint_clock(void)
{
    char buff[48];
    int n;
    int w = ui_w, vh = ui_vh;

    paint_status_header();

    // clock, centred between header and footer (above the event line)
    int footer_rule = vh - 24;
    int ch = cap_height(ui_clock);
    int space = footer_rule - UI_RULE_Y;
    int event_h = (pager_ambient.event[0] && space >= ch + 26) ? 18 : 0;
    int clock_base = UI_RULE_Y + (space - event_h + ch) / 2;
    n = format_clock(buff, ui_time);
    draw_text(ui_clock, UI_MARGIN - 2, clock_base, buff, n, INK_FG);

    // the bunny waits on the right, standing on the footer rule
    int bunny_x = w - UI_MARGIN - 2 - PET_BUNNY_W;
    pet_draw_bunny(bunny_x, footer_rule - PET_BUNNY_H, ui_time, pager_ambient.weather_temp, plot_art);

    if (event_h)
    {
        int eb = footer_rule - 6;
        draw_icon(&Icons_16, UI_MARGIN, eb + 3, ICON_EVENT, INK_FG);
        int len = fit_width(ui_small, pager_ambient.event, strlen(pager_ambient.event), bunny_x - 6 - UI_MARGIN - 21);
        draw_text(ui_small, UI_MARGIN + 21, eb, pager_ambient.event, len, INK_FG);
    }

    // footer: label left; phone battery, weather and temperature right
    draw_hline(UI_MARGIN, w - 1 - UI_MARGIN, footer_rule);
    int base = vh - 7;
    int x = paint_footer_right(base);
    const char *label = settings.label;
    if (!label[0])
    {
        sprintf(buff, "ESL_%02X%02X%02X", mac_public[2], mac_public[1], mac_public[0]);
        label = buff;
    }
    n = fit_width(ui_small, label, strlen(label), x - 8 - UI_MARGIN);
    draw_text(ui_small, UI_MARGIN, base, label, n, INK_FG);
}

#define PET_TOP 18 // screen row of the scene's first row

// The pet's street, composed in pet.c. Night scenes are drawn light on dark.
// Red: the red layer on three colour panels, a 50 % dither otherwise.
static void draw_pet_scene(void)
{
    uint8_t *cv = (uint8_t *)&tiff;
    uint8_t night = pet_compose(cv, ui_time, pager.unread, pager_ambient.weather_icon, pager_ambient.weather_temp, pager_pet_mood());
    for (int y = 0; y < PET_H; y++)
        for (int x = 0; x < PET_W; x++)
        {
            uint8_t v = pet_get(cv, x, y);
            if (night && v != PET_RED)
                v ^= 1;
            int sy = PET_TOP + y;
            if (v == PET_INK)
            {
                if (ui_pass == 0)
                    obdSetPixel(&obd, x, sy, 1, 0);
            }
            else if (v == PET_RED)
            {
                if (!ui_red)
                {
                    if ((x + y) & 1)
                        obdSetPixel(&obd, x, sy, 1, 0);
                }
                else if (ui_pass == 0)
                    ui_red_sig = ui_red_sig * 31 + (uint32_t)(x * 1009 + y * 7 + 3);
                else
                    obdSetPixel(&obd, x, sy, 1, 0);
            }
        }
}

// Pet screen: header as on the clock screen, the scene, then the time where the
// name was and the day's low / high
static void paint_pet(void)
{
    char buff[24];
    int n;
    paint_status_header();
    draw_pet_scene();
    int base = ui_vh - 7;
    int x = paint_footer_right(base);
    const GFXfont *f = ui_body[2];
    n = format_clock(buff, ui_time);
    draw_text(f, UI_MARGIN, base, buff, n, INK_FG);
    int cx = UI_MARGIN + text_width(f, buff, n) + 12;
    if (pet_weather.valid && pet_weather.temp_min != -128 && pet_weather.temp_max != -128)
    {
        n = sprintf(buff, "lo %d  hi %d", pet_weather.temp_min, pet_weather.temp_max);
        if (cx + text_width(ui_small, buff, n) < x - 8)
            draw_text(ui_small, cx, base, buff, n, INK_FG);
    }
}

static const char *pad_name(uint8_t pad)
{
    return pad == PAD_RED ? "red" : pad == PAD_GREEN ? "green" : "blue";
}

// Info screen (both buttons held): firmware, name, battery, button wiring
static void paint_info(void)
{
    char buff[48];
    int n;
    int w = ui_w;
    paint_status_header();
    const GFXfont *f = ui_small;
    int lh = cap_height(f) + 9;
    int y = UI_RULE_Y + 6 + cap_height(f);
    uint8_t level = get_battery_level(ui_batt_mv);
    const char *batt = settings.battery_type == BATTERY_LIPO ? "LiPo" : settings.battery_type == BATTERY_COIN ? "coin" : "auto";
    const char *lines[5];
    char l0[40], l1[40], l2[40], l3[40], l4[40];
    sprintf(l0, "Firmware %d.%d  %dx%d", PAGER_FW_MAJOR, PAGER_FW_MINOR, ui_w, ui_vh);
    sprintf(l1, "ESL_%02X%02X%02X  %s", mac_public[2], mac_public[1], mac_public[0], settings.label);
    sprintf(l2, "Battery %d.%02d V  %d%%  %s", ui_batt_mv / 1000, (ui_batt_mv % 1000) / 10, level, batt);
    if (settings.hw_buttons & HW_BUTTONS)
    {
        uint8_t up, down;
        buttons_pads(settings.hw_buttons, &up, &down);
        if (settings.hw_buttons & HW_SWAP)
        {
            uint8_t t = up;
            up = down;
            down = t;
        }
        sprintf(l3, "Buttons: up %s, down %s", pad_name(up), pad_name(down));
        sprintf(l4, "%s", (settings.hw_buttons & HW_COMMON_BLUE) ? "Common on blue, any key closes" : "Any button closes");
    }
    else
    {
        sprintf(l3, "LED fitted, no buttons");
        sprintf(l4, "Any button closes");
    }
    lines[0] = l0; lines[1] = l1; lines[2] = l2; lines[3] = l3; lines[4] = l4;
    for (int i = 0; i < 5 && y <= ui_vh - 4; i++, y += lh)
    {
        n = fit_width(f, lines[i], strlen(lines[i]), w - 2 * UI_MARGIN);
        draw_text(f, UI_MARGIN, y, lines[i], n, i == 4 ? INK_ACC : INK_FG);
    }
}

static void paint_idle(void)
{
    if (pager_info_showing())
        paint_info();
    else if (pager_pet_showing() && ui_w == PET_W && ui_vh == 122)
        paint_pet();
    else
        paint_clock();
}

_attribute_ram_code_ void epd_display(uint32_t time_is, uint16_t battery_mv, int16_t temperature, uint8_t full_or_partial)
{
    if (epd_update_state)
        return;
    ui_time = time_is;
    ui_batt_mv = battery_mv;
    ui_temp = EPD_read_temp(); // before drawing: reading it powers the panel
    ui_render(paint_idle, full_or_partial);
}

// Greedy word wrap. Fills starts/lens with up to max_lines lines and returns the
// number of lines needed for the whole text (may be larger than max_lines).
static int wrap_text(const GFXfont *font, const char *text, int max_w,
                     int *starts, int *lens, int max_lines, uint8_t *split_word)
{
    int lines = 0;
    *split_word = 0;
    int pos = 0;
    int n = strlen(text);
    while (pos < n)
    {
        while (pos < n && text[pos] == ' ')
            pos++;
        if (pos >= n)
            break;
        int end = pos;
        int last_break = -1;
        int width = 0;
        while (end < n && text[end] != '\n')
        {
            width += text_width(font, text + end, 1);
            if (width > max_w)
                break;
            end++;
            if (end == n || text[end] == ' ' || text[end] == '\n')
                last_break = end;
        }
        if (end < n && text[end] != '\n' && text[end] != ' ')
        {
            if (last_break > pos)
                end = last_break;
            else
                *split_word = 1; // a word wider than the line
        }
        if (end == pos)
            end++;
        if (lines < max_lines)
        {
            starts[lines] = pos;
            lens[lines] = end - pos;
        }
        lines++;
        pos = end;
        if (pos < n && text[pos] == '\n')
            pos++;
    }
    return lines;
}

// Text in the largest body font where all of it fits the box (top-aligned);
// if even the smallest font overflows, the last line ends in "...".
static void draw_fitted(const char *text, int x, int top, int box_w, int box_h, uint8_t vcenter)
{
    int starts[UI_MAX_LINES], lens[UI_MAX_LINES];
    const GFXfont *font = 0;
    int lines = 0, max_lines = 0, line_h = 0, ch = 0, descent = 0;
    for (unsigned i = 0; i < sizeof(ui_body) / sizeof(ui_body[0]); i++)
    {
        font = ui_body[i];
        ch = cap_height(font);
        line_h = font->yAdvance * 85 / 100;
        const GFXglyph *g = &font->glyph['g' - font->first];
        descent = g->height + g->yOffset; // below the baseline
        max_lines = 1 + (box_h - ch - descent) / line_h;
        if (max_lines > UI_MAX_LINES)
            max_lines = UI_MAX_LINES;
        if (max_lines < 1)
            max_lines = 1;
        uint8_t split;
        lines = wrap_text(font, text, box_w, starts, lens, UI_MAX_LINES, &split);
        if (lines <= max_lines && !split)
            break;
    }

    int shown = lines > max_lines ? max_lines : lines;
    if (vcenter && shown > 0)
    {
        int used = ch + (shown - 1) * line_h;
        top += (box_h - used) / 2;
    }
    for (int i = 0; i < shown; i++)
    {
        int base = top + ch + i * line_h;
        int len = lens[i];
        if (i == shown - 1 && lines > shown) // truncated: end with an ellipsis
        {
            char last[72];
            if (len > (int)sizeof(last) - 4)
                len = sizeof(last) - 4;
            memcpy(last, text + starts[i], len);
            while (len > 0 && text_width(font, last, len) + text_width(font, "...", 3) > box_w)
                len--;
            while (len > 0 && last[len - 1] == ' ')
                len--;
            memcpy(last + len, "...", 3);
            draw_text(font, x, base, last, len + 3, INK_FG);
        }
        else
            draw_text(font, x, base, text + starts[i], len, INK_FG);
    }
}

// Message screen: [dot][icon] SENDER ...... [+2] 13:37 / hairline / body in the
// largest size that fits. Calls: big handset, caller name, number below.
static void paint_message(void)
{
    char buff[PAGER_TITLE_MAX + 1];
    int n;
    int w = ui_w, vh = ui_vh;
    uint8_t call = pager.kind != PAGER_KIND_NOTE;

    // header right: clock, then how many more are waiting on the phone
    n = format_clock(buff, ui_time);
    int xr = w - UI_MARGIN - text_width(ui_small, buff, n);
    draw_text(ui_small, xr, UI_HEADER_BASE, buff, n, INK_FG);
    xr -= 8;
    if (pager.hist_pos) // looking back through the kept messages
    {
        n = sprintf(buff, "%d/%d", pager.hist_pos, pager.hist_count);
        xr -= draw_pill(xr, UI_HEADER_BASE, buff, n) + 6;
    }
    else if (pager.unread > 1)
    {
        n = pager.unread > 99 ? sprintf(buff, "+99") : sprintf(buff, "+%d", pager.unread - 1);
        xr -= draw_pill(xr, UI_HEADER_BASE, buff, n) + 6;
    }

    // header left: alert dot, icon, title in capitals
    int x = UI_MARGIN;
    if (pager.alert)
    {
        draw_disc(x + 3, UI_HEADER_BASE - 5, 3, 1, INK_ACC);
        x += 12;
    }
    uint8_t icon = pager.kind == PAGER_KIND_CALL ? ICON_CALL : pager.kind == PAGER_KIND_MISSED ? ICON_MISSED : pager.icon;
    if (icon)
    {
        draw_icon(&Icons_16, x, UI_HEADER_BASE + 2, icon, pager.kind == PAGER_KIND_MISSED ? INK_ACC : INK_FG);
        x += 21;
    }
    const char *title = pager.kind == PAGER_KIND_CALL ? "INCOMING CALL" : pager.kind == PAGER_KIND_MISSED ? "MISSED CALL" : pager.title;
    n = 0;
    for (; title[n] && n < PAGER_TITLE_MAX; n++) // small caps look: upper case
        buff[n] = (title[n] >= 'a' && title[n] <= 'z') ? title[n] - 32 : title[n];
    n = fit_width(ui_small, buff, n, xr - 4 - x);
    draw_text(ui_small, x, UI_HEADER_BASE, buff, n, call && pager.kind == PAGER_KIND_MISSED ? INK_ACC : INK_FG);
    draw_hline(UI_MARGIN, w - 1 - UI_MARGIN, UI_RULE_Y);

    int body_top = UI_RULE_Y + 7;
    int body_h = vh - body_top - 3;
    if (!call)
    {
        draw_fitted(pager.body, UI_MARGIN, body_top, w - 2 * UI_MARGIN, body_h, 0);
        return;
    }

    // call: handset left, caller name (title) right, number / detail (body) below
    int icon_base = body_top + (body_h + 40) / 2;
    draw_icon(&Icons_40, UI_MARGIN - 2, icon_base, pager.kind == PAGER_KIND_CALL ? 1 : 2,
              pager.kind == PAGER_KIND_MISSED ? INK_ACC : INK_FG);
    int tx = UI_MARGIN + 46;
    int tw = w - tx - UI_MARGIN;
    int name_h = body_h;
    if (pager.body[0])
    {
        name_h -= 20;
        int len = strlen(pager.body);
        int nl = 0;
        while (nl < len && pager.body[nl] != '\n')
            nl++;
        len = fit_width(ui_small, pager.body, nl, tw);
        draw_text(ui_small, tx, vh - 8, pager.body, len, INK_FG);
    }
    draw_fitted(pager.title[0] ? pager.title : "Unknown", tx, body_top, tw, name_h, 1);
}

void epd_display_message(uint32_t time_is, uint8_t full_or_partial)
{
    if (epd_update_state)
        return;
    ui_time = time_is;
    ui_render(paint_message, full_or_partial);
}
