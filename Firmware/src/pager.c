#include <stdint.h>
#include "tl_common.h"
#include "main.h"
#include "pager.h"
#include "epd.h"
#include "led.h"
#include "time.h"
#include "battery.h"

extern uint16_t battery_mv; // last reading, app.c

// After this many partial refreshes a full refresh is forced to clear ghosting.
#define PAGER_FULL_REFRESH_EVERY 10

RAM pager_state_t pager;
RAM static uint8_t pager_dirty;        // message changed, needs drawing
RAM static uint8_t pager_want_full;    // next draw should be a full refresh
RAM static uint8_t pager_clock_dirty;  // dismissed, redraw the clock screen
RAM static uint8_t pager_partial_count;
RAM static int body_len;

// Only printable ASCII exists in the fonts: map everything else to a space
// (the phone side transliterates accents etc. before sending).
static int copy_printable(char *dst, int dst_free, const uint8_t *src, int len)
{
    int n = 0;
    for (int i = 0; i < len && n < dst_free; i++)
    {
        uint8_t c = src[i];
        if (c == '\n')
            dst[n++] = '\n';
        else if (c >= 0x20 && c <= 0x7e)
            dst[n++] = c;
        else if (c >= 0x80 && (c & 0xC0) == 0x80)
            continue; // UTF-8 continuation byte, skip
        else
            dst[n++] = (c >= 0x80) ? '?' : ' ';
    }
    return n;
}

void pager_begin(const uint8_t *title, int len)
{
    int n = copy_printable(pager.title, PAGER_TITLE_MAX, title, len);
    pager.title[n] = 0;
    pager.body[0] = 0;
    body_len = 0;
}

void pager_append(const uint8_t *text, int len)
{
    body_len += copy_printable(pager.body + body_len, PAGER_BODY_MAX - body_len, text, len);
    pager.body[body_len] = 0;
}

void pager_show(uint8_t flags)
{
    pager.active = 1;
    pager_dirty = 1;
    pager_clock_dirty = 0;
    if (flags & PAGER_FLAG_FULL_REFRESH)
        pager_want_full = 1;
    if (flags & PAGER_FLAG_ALERT)
        pager.alert = 1;
}

void pager_set_message(const uint8_t *title, int title_len, const uint8_t *body, int body_len_in, uint8_t flags)
{
    pager_begin(title, title_len);
    pager_append(body, body_len_in);
    pager_show(flags);
}

void pager_dismiss(void)
{
    pager.active = 0;
    pager.alert = 0;
    pager_dirty = 0;
    pager_clock_dirty = 1;
}

void pager_ack(void)
{
    if (pager.alert && pager.active)
        pager_dirty = 1; // remove the unread dot from the header
    pager.alert = 0;
}

uint8_t pager_is_active(void)
{
    return pager.active;
}

// Called once a minute by the main loop so the clock in the header stays current.
void pager_minute_tick(void)
{
    if (pager.active)
        pager_dirty = 1;
}

void pager_handler(void)
{
    // Unacknowledged alert: short red flash every 2 seconds
    if (pager.alert && time_reached_period(Timer_CH_2, 2))
    {
        set_led_color(1);
        WaitMs(2);
        set_led_color(0);
    }

    if (epd_state_handler()) // display still busy with the previous refresh
        return;

    if (pager_clock_dirty)
    {
        pager_clock_dirty = 0;
        epd_display(get_time(), battery_mv, 0, 1);
        return;
    }

    if (!pager_dirty)
        return;
    pager_dirty = 0;

    uint8_t full = pager_want_full || (pager_partial_count >= PAGER_FULL_REFRESH_EVERY);
    pager_want_full = 0;
    pager_partial_count = full ? 0 : pager_partial_count + 1;
    epd_display_message(pager.title, pager.body, get_time(), pager.alert, full);
}
