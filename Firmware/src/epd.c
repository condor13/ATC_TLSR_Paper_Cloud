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

_attribute_ram_code_ void FixBuffer(uint8_t *pSrc, uint8_t *pDst, uint16_t width, uint16_t height)
{
    int x, y;
    uint8_t *s, *d;
    for (y = 0; y < (height / 8); y++)
    { // byte rows
        d = &pDst[y];
        s = &pSrc[y * width];
        for (x = 0; x < width; x++)
        {
            d[x * (height / 8)] = ~ucMirror[s[width - 1 - x]]; // invert and flip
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
// Screens: minimal black on white, Inter typeface, hairline rules.
// ---------------------------------------------------------------------------

#define UI_MARGIN 6
#define UI_HEADER_BASE 15 // baseline of the small header text
#define UI_RULE_Y 21      // hairline under the header
#define UI_MAX_LINES 10

static const GFXfont *const ui_small = &Inter_SemiBold_14;
static const GFXfont *const ui_clock = &InterDisplay_SemiBold_64;
static const GFXfont *const ui_body[] = {&InterDisplay_SemiBold_32, &Inter_Medium_23, &Inter_Medium_17};
static const char *const ui_weekday[] = {"SUNDAY", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY"};
static const char *const ui_month[] = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"};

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

static void draw_text(const GFXfont *font, int x, int y, const char *s, int len, uint8_t color)
{
    char buff[72];
    if (len < 0)
        len = strlen(s);
    if (len > (int)sizeof(buff) - 1)
        len = sizeof(buff) - 1;
    memcpy(buff, s, len);
    buff[len] = 0;
    obdWriteStringCustom(&obd, (GFXfont *)font, x, y, buff, color);
}

static void draw_hline(int x0, int x1, int y)
{
    obdDrawLine(&obd, x0, y, x1, y, 1, 0);
}

static void draw_disc(int cx, int cy, int r, uint8_t filled)
{
    for (int y = -r; y <= r; y++)
        for (int x = -r; x <= r; x++)
        {
            int d = x * x + y * y;
            if (d <= r * r + r && (filled || d >= (r - 1) * (r - 1) + (r - 1)))
                obdSetPixel(&obd, cx + x, cy + y, 1, 0);
        }
}

// Battery outline with a proportional fill, right edge at x, top at y
static void draw_battery(int x, int y, uint8_t level)
{
    int w = 19, h = 9;
    obdRectangle(&obd, x - w, y, x - 2, y + h - 1, 1, 0);
    obdRectangle(&obd, x - 1, y + 3, x, y + h - 4, 1, 1);
    int fill = (w - 5) * level / 100;
    if (fill > 0)
        obdRectangle(&obd, x - w + 2, y + 2, x - w + 2 + fill - 1, y + h - 3, 1, 1);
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

static void ui_begin(uint16_t *w, uint16_t *h, uint16_t *visible_h)
{
    if (!epd_model)
        EPD_detect_model();
    epd_get_resolution(w, h);
    *visible_h = (*h == 128) ? 122 : *h;
    obdCreateVirtualDisplay(&obd, *w, *h, epd_temp);
    obdFill(&obd, 0, 0); // white
}

static void ui_end(uint16_t w, uint16_t h, uint8_t full_or_partial)
{
    FixBuffer(epd_temp, epd_buffer, w, h);
    EPD_Display(epd_buffer, w * h / 8, full_or_partial);
}

// Idle screen: date + status, big clock, name and temperature
_attribute_ram_code_ void epd_display(uint32_t time_is, uint16_t battery_mv, int16_t temperature, uint8_t full_or_partial)
{
    if (epd_update_state)
        return;
    uint16_t w, h, vh;
    ui_begin(&w, &h, &vh);
    char buff[40];
    int n;

    // top row: date left, battery + connection right
    if (TIME_IS_SET(time_is))
    {
        int y, m, d;
        civil_from_days(time_is / 86400, &y, &m, &d);
        n = sprintf(buff, "%s %d %s", ui_weekday[(time_is / 86400 + 4) % 7], d, ui_month[m - 1]);
    }
    else
        n = sprintf(buff, "OPEN THE APP TO SET TIME");
    draw_text(ui_small, UI_MARGIN, UI_HEADER_BASE, buff, n, 1);
    draw_battery(w - UI_MARGIN, UI_HEADER_BASE - 9, get_battery_level(battery_mv));
    draw_disc(w - UI_MARGIN - 30, UI_HEADER_BASE - 5, 3, ble_get_connected());

    // big clock, vertically centred between header and footer
    int footer_rule = vh - 24;
    n = format_clock(buff, time_is);
    int ch = cap_height(ui_clock);
    int clock_base = UI_RULE_Y + (footer_rule - UI_RULE_Y + ch) / 2;
    draw_text(ui_clock, UI_MARGIN - 2, clock_base, buff, n, 1);

    // footer: name left, temperature right
    draw_hline(UI_MARGIN, w - 1 - UI_MARGIN, footer_rule);
    int base = vh - 7;
    n = sprintf(buff, "ESL_%02X%02X%02X", mac_public[2], mac_public[1], mac_public[0]);
    draw_text(ui_small, UI_MARGIN, base, buff, n, 1);
    n = sprintf(buff, "%d", EPD_read_temp());
    int tw = text_width(ui_small, buff, n);
    int tx = w - UI_MARGIN - 7 - tw;
    draw_text(ui_small, tx, base, buff, n, 1);
    draw_disc(w - UI_MARGIN - 3, base - cap_height(ui_small) + 2, 2, 0); // degree sign

    ui_end(w, h, full_or_partial);
}

// Greedy word wrap. Fills starts/lens with up to max_lines lines and returns the
// number of lines needed for the whole text (may be larger than max_lines).
static int wrap_text(const GFXfont *font, const char *text, int max_w,
                     int *starts, int *lens, int max_lines)
{
    int lines = 0;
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
        if (end < n && text[end] != '\n' && last_break > pos)
            end = last_break;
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

// Message screen: SENDER ............ 13:37 / hairline / body in the largest
// size that fits. A dot before the sender marks an unacknowledged alert.
void epd_display_message(const char *title, const char *body, uint32_t time_is, uint8_t alert, uint8_t full_or_partial)
{
    if (epd_update_state)
        return;
    uint16_t w, h, vh;
    ui_begin(&w, &h, &vh);
    char buff[PAGER_TITLE_MAX + 1];
    int n;

    // header
    n = format_clock(buff, time_is);
    int clock_w = text_width(ui_small, buff, n);
    draw_text(ui_small, w - UI_MARGIN - clock_w, UI_HEADER_BASE, buff, n, 1);
    int x = UI_MARGIN;
    if (alert)
    {
        draw_disc(x + 3, UI_HEADER_BASE - 5, 3, 1);
        x += 12;
    }
    n = 0;
    for (; title[n] && n < PAGER_TITLE_MAX; n++) // small caps look: upper case
        buff[n] = (title[n] >= 'a' && title[n] <= 'z') ? title[n] - 32 : title[n];
    int title_max = w - UI_MARGIN - clock_w - 10 - x;
    while (n > 0 && text_width(ui_small, buff, n) > title_max)
        n--;
    draw_text(ui_small, x, UI_HEADER_BASE, buff, n, 1);
    draw_hline(UI_MARGIN, w - 1 - UI_MARGIN, UI_RULE_Y);

    // body: pick the largest font where everything fits
    int starts[UI_MAX_LINES], lens[UI_MAX_LINES];
    int body_w = w - 2 * UI_MARGIN;
    int body_top = UI_RULE_Y + 7;
    int body_h = vh - body_top - 3;
    const GFXfont *font = 0;
    int lines = 0, max_lines = 0, line_h = 0, ch = 0;
    for (unsigned i = 0; i < sizeof(ui_body) / sizeof(ui_body[0]); i++)
    {
        font = ui_body[i];
        ch = cap_height(font);
        line_h = font->yAdvance * 85 / 100;
        const GFXglyph *g = &font->glyph['g' - font->first];
        int descent = g->height + g->yOffset; // below the baseline
        max_lines = 1 + (body_h - ch - descent) / line_h;
        if (max_lines > UI_MAX_LINES)
            max_lines = UI_MAX_LINES;
        lines = wrap_text(font, body, body_w, starts, lens, UI_MAX_LINES);
        if (lines <= max_lines)
            break;
    }

    int shown = lines > max_lines ? max_lines : lines;
    for (int i = 0; i < shown; i++)
    {
        int base = body_top + ch + i * line_h;
        int len = lens[i];
        if (i == shown - 1 && lines > shown) // truncated: end with an ellipsis
        {
            char last[72];
            if (len > (int)sizeof(last) - 4)
                len = sizeof(last) - 4;
            memcpy(last, body + starts[i], len);
            while (len > 0 && text_width(font, last, len) + text_width(font, "...", 3) > body_w)
                len--;
            while (len > 0 && last[len - 1] == ' ')
                len--;
            memcpy(last + len, "...", 3);
            draw_text(font, UI_MARGIN, base, last, len + 3, 1);
        }
        else
            draw_text(font, UI_MARGIN, base, body + starts[i], len, 1);
    }

    ui_end(w, h, full_or_partial);
}
