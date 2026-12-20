#include <stdint.h>
#include "tl_common.h"
#include "main.h"
#include "pager.h"
#include "epd.h"
#include "led.h"
#include "time.h"
#include "battery.h"
#include "flash.h"
#include "pet.h"
#include "led.h"
#include "buttons.h"
#include "ble.h"

extern uint16_t battery_mv; // last reading, app.c
extern settings_struct settings;
extern uint8_t epd_model;

// After this many partial refreshes a full refresh is forced to clear ghosting.
#define PAGER_FULL_REFRESH_EVERY 10

RAM pager_state_t pager;
RAM pager_ambient_t pager_ambient = {0xFF, 0, -128, {0}};
RAM uint8_t pager_info[PAGER_INFO_LEN];
RAM static uint8_t pager_dirty;        // message changed, needs drawing
RAM static uint8_t pager_want_full;    // next draw should be a full refresh
RAM static uint8_t pager_clock_dirty;  // clock screen needs drawing
RAM static uint8_t pager_clock_full;   // ... with a full refresh
RAM static uint8_t pager_partial_count;
RAM static uint8_t pager_last_hour = 0xFF;
RAM static uint8_t settings_save_pending;
RAM static int body_len;
RAM static uint8_t pager_idle_min; // minutes on the clock screen without a message or a tap
RAM static uint8_t pager_pet_on;   // the pet scene replaces the clock
RAM pet_weather_t pet_weather;
RAM static uint8_t pager_info_on;  // the info screen (both buttons held)
RAM static uint8_t pager_mood;     // 1 petted, 2 fed: a heart over the bunny this minute

typedef struct
{
    uint8_t kind, icon;
    char title[PAGER_TITLE_MAX + 1];
    char body[PAGER_BODY_MAX + 1];
} pager_saved_t;
RAM static pager_saved_t pager_hist[PAGER_HISTORY]; // [0] = newest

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

// Redraw whatever is on screen now (after a setting or the badge changed)
static void redraw_current(void)
{
    if (pager.active)
        pager_dirty = 1;
    else
        pager_clock_dirty = 1;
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

void pager_show_ex(uint8_t flags, uint8_t kind, uint8_t icon, uint8_t unread)
{
    pager.active = 1;
    pager.kind = kind <= PAGER_KIND_MISSED ? kind : PAGER_KIND_NOTE;
    pager.icon = icon <= ICON_LAST ? icon : ICON_NONE;
    pager.unread = unread;
    pager.age_min = 0;
    pager.hist_pos = 0;
    pager_info_on = 0;
    if (pager.kind != PAGER_KIND_CALL) // a ringing call is not worth keeping
    {
        memmove(&pager_hist[1], &pager_hist[0], sizeof(pager_saved_t) * (PAGER_HISTORY - 1));
        pager_hist[0].kind = pager.kind;
        pager_hist[0].icon = pager.icon;
        memcpy(pager_hist[0].title, pager.title, sizeof(pager.title));
        memcpy(pager_hist[0].body, pager.body, sizeof(pager.body));
        if (pager.hist_count < PAGER_HISTORY)
            pager.hist_count++;
    }
    pager_dirty = 1;
    pager_clock_dirty = 0;
    if (flags & PAGER_FLAG_FULL_REFRESH)
        pager_want_full = 1;
    if (flags & PAGER_FLAG_ALERT)
        pager.alert = 1;
}

void pager_show(uint8_t flags)
{
    pager_show_ex(flags, PAGER_KIND_NOTE, ICON_NONE, 0);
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
    pager.hist_pos = 0;
    pager_dirty = 0;
    pager_clock_dirty = 1;
    pager_idle_min = 0;
    if (pager_pet_on)
    {
        pager_pet_on = 0;
        pager_clock_full = 1;
    }
}

void pager_wake(void)
{
    pager_idle_min = 0;
    if (pager_pet_on && !pager.active)
    {
        pager_pet_on = 0;
        pager_clock_dirty = 1;
        pager_clock_full = 1; // most pixels change
    }
}

uint8_t pager_pet_showing(void)
{
    return pager_pet_on;
}

// <scene: 21 bytes, see pet.h / README>
void pager_set_scene(const uint8_t *data, int len)
{
    if (pet_set_weather(data, len) && !pager.active)
        pager_clock_dirty = 1; // the clock screen's bunny sleeps at night too
}

void pager_ack(void)
{
    if (pager.alert && pager.active)
        pager_dirty = 1; // remove the unread dot from the header
    pager.alert = 0;
}

void pager_set_unread(uint8_t unread)
{
    if (pager.unread == unread)
        return;
    pager.unread = unread;
    redraw_current();
}

void pager_set_setting(uint8_t key, const uint8_t *value, int len)
{
    switch (key)
    {
    case PAGER_SET_INVERSE:
        if (len < 1)
            return;
        settings.inverse = value[0] ? 1 : 0;
        pager_want_full = 1; // every pixel flips, do it cleanly
        pager_clock_full = 1;
        break;
    case PAGER_SET_AUTO_CLEAR:
        if (len < 1)
            return;
        settings.auto_clear_min = value[0];
        break;
    case PAGER_SET_LABEL:
    {
        int n = copy_printable(settings.label, PAGER_LABEL_MAX, value, len);
        settings.label[n] = 0;
        break;
    }
    case PAGER_SET_RED:
        if (len < 1)
            return;
        settings.red_accents = value[0] ? 1 : 0;
        pager_want_full = 1;
        pager_clock_full = 1;
        break;
    case PAGER_SET_BATTERY:
        if (len < 1 || value[0] > BATTERY_LIPO)
            return;
        settings.battery_type = value[0];
        break;
    case PAGER_SET_HARDWARE:
        if (len < 1 || value[0] > HW_ALL || (value[0] & HW_PADS_MASK) == HW_PADS_MASK)
            return;
        settings.hw_buttons = value[0];
        init_led();
        break;
    case PAGER_SET_PET:
        if (len < 1)
            return;
        settings.pet_delay_min = value[0];
        if (!value[0] && pager_pet_on)
        {
            pager_pet_on = 0;
            pager_clock_full = 1;
        }
        pager_idle_min = 0;
        break;
    default:
        return;
    }
    settings_save_pending = 1; // flash erase is too slow for a BLE callback
    redraw_current();
}

// <phone battery %> <weather icon> <weather temp, int8> <next event text>
void pager_set_ambient(const uint8_t *data, int len)
{
    if (len < 3)
        return;
    pager_ambient.phone_battery = data[0];
    pager_ambient.weather_icon = (data[1] >= ICON_SUN && data[1] <= ICON_LAST) ? data[1] : 0;
    pager_ambient.weather_temp = (int8_t)data[2];
    int n = copy_printable(pager_ambient.event, PAGER_EVENT_MAX, data + 3, len - 3);
    pager_ambient.event[n] = 0;
    if (!pager.active)
        pager_clock_dirty = 1; // partial refresh, the phone sends this rarely
}

uint8_t pager_is_active(void)
{
    return pager.active;
}

uint8_t pager_info_showing(void)
{
    return pager_info_on;
}

uint8_t pager_pet_mood(void)
{
    return pager_mood;
}

void pager_hardware_changed(void)
{
    settings_save_pending = 1;
}

static void send_event(uint8_t ev)
{
    if (ble_get_connected())
        ble_send_event(ev);
}

// Show the n-th newest kept message (1 = newest)
static void show_kept(uint8_t n)
{
    if (n < 1 || n > pager.hist_count)
        return;
    pager_saved_t *m = &pager_hist[n - 1];
    pager.kind = m->kind;
    pager.icon = m->icon;
    memcpy(pager.title, m->title, sizeof(pager.title));
    memcpy(pager.body, m->body, sizeof(pager.body));
    pager.active = 1;
    pager.alert = 0;
    pager.age_min = 0;
    pager.hist_pos = n;
    pager_dirty = 1;
    pager_clock_dirty = 0;
}

// Up / Down (BTN_*), short or long. Clock: Up pet, Down last messages. Message: Up older,
// Down newer, hold Down clear. Call: Up silence, hold Down decline. Pet: Up pat, hold Up
// feed (clears the unread count), Down clock. Both held: info screen.
RAM static uint8_t pager_last_button;

void pager_button(uint8_t ev)
{
    pager_last_button = ev;
    pager_idle_min = 0;
    if (pager_info_on)
    {
        pager_info_on = 0;
        if (pager.active)
            pager_dirty = pager_want_full = 1;
        else
            pager_clock_dirty = pager_clock_full = 1;
        return;
    }
    if (ev == (BTN_BOTH | BTN_LONG))
    {
        pager_info_on = 1;
        pager_clock_dirty = 1; // drawn by the idle painter
        pager_clock_full = 1;
        pager_dirty = 0;
        return;
    }
    if (pager.alert && !(ev & BTN_LONG) && pager.kind != PAGER_KIND_CALL)
    {
        pager_ack(); // the first press only acknowledges
        return;
    }

    if (pager.active && pager.kind == PAGER_KIND_CALL)
    {
        if (ev == (BTN_DOWN | BTN_LONG))
        {
            send_event(PAGER_EV_REJECT_CALL);
            pager_dismiss();
        }
        else if (ev == BTN_UP)
        {
            send_event(PAGER_EV_SILENCE);
            pager_ack();
        }
        return;
    }

    if (pager.active)
    {
        uint8_t pos = pager.hist_pos ? pager.hist_pos : 1;
        if (ev == BTN_UP)
            show_kept(pos + 1);
        else if (ev == BTN_DOWN)
            show_kept(pos - 1);
        else if (ev == (BTN_DOWN | BTN_LONG))
        {
            if (!pager.hist_pos)
                send_event(PAGER_EV_DISMISSED);
            pager_dismiss();
        }
        return;
    }

    if (pager_pet_on)
    {
        if (ev == BTN_DOWN)
        {
            pager_pet_on = 0;
            pager_clock_dirty = pager_clock_full = 1;
        }
        else if (ev == BTN_UP)
        {
            pager_mood = 1;
            pager_clock_dirty = 1;
        }
        else if (ev == (BTN_UP | BTN_LONG))
        {
            pager_mood = 2;
            pager.unread = 0;
            send_event(PAGER_EV_FED);
            pager_clock_dirty = 1;
        }
        return;
    }

    // clock screen
    if (ev == BTN_UP)
    {
        pager_pet_on = 1;
        pager_clock_dirty = pager_clock_full = 1;
    }
    else if (ev == BTN_DOWN)
        show_kept(1);
}

// Called by the main loop whenever the minute changes.
void pager_minute_tick(void)
{
    uint8_t hour = (get_time() / 3600) % 24;
    if (pager_info_on || pager_mood)
    {
        pager_info_on = 0;
        pager_mood = 0;
        pager_clock_full = 1;
        if (pager.active)
            pager_want_full = 1;
    }
    if (pager.active)
    {
        if (pager.age_min < 255)
            pager.age_min++;
        // incoming calls stay until the phone ends them
        if (settings.auto_clear_min && pager.kind != PAGER_KIND_CALL && pager.age_min >= settings.auto_clear_min)
            pager_dismiss();
        else
            pager_dirty = 1; // header clock
        return;
    }
    pager_clock_dirty = 1;
    if (pager_idle_min < 255)
        pager_idle_min++;
    if (!pager_pet_on && settings.pet_delay_min && pager_idle_min >= settings.pet_delay_min)
    {
        pager_pet_on = 1;
        pager_clock_full = 1;
    }
    if (hour != pager_last_hour)
        pager_clock_full = 1; // once an hour, to clear ghosting
    pager_last_hour = hour;
}

static void pager_info_refresh(void)
{
    uint16_t w, h;
    epd_get_size(&w, &h);
    pager_info[0] = PAGER_PROTO_VERSION;
    pager_info[1] = PAGER_FW_MAJOR;
    pager_info[2] = PAGER_FW_MINOR;
    pager_info[3] = epd_model;
    pager_info[4] = epd_has_red() ? 3 : 2;
    pager_info[5] = w & 0xFF;
    pager_info[6] = w >> 8;
    pager_info[7] = h;
    pager_info[8] = settings.inverse;
    pager_info[9] = settings.auto_clear_min;
    pager_info[10] = get_battery_level(battery_mv);
    pager_info[11] = settings.red_accents;
    memset(pager_info + 12, 0, PAGER_LABEL_MAX);
    memcpy(pager_info + 12, settings.label, strlen(settings.label));
    pager_info[32] = settings.battery_type;
    pager_info[33] = battery_mv & 0xFF;
    pager_info[34] = battery_mv >> 8;
    pager_info[35] = settings.pet_delay_min;
    pager_info[36] = settings.hw_buttons;
    pager_info[37] = buttons_raw();      // button test: pads low now
    pager_info[38] = buttons_presses;    // presses seen since boot
    pager_info[39] = pager_last_button; // last button event acted on
}

// Called with every new battery reading (main loop)
void pager_battery_reading(uint16_t mv)
{
    if (settings.battery_type == BATTERY_AUTO && mv >= PAGER_LIPO_SEEN_MV)
    {
        settings.battery_type = BATTERY_LIPO; // remembered, also once the cell runs low
        settings_save_pending = 1;
        redraw_current();
    }
}

void pager_handler(void)
{
    // Unacknowledged alert: short red flash every 2 seconds (every second for a call)
    if (pager.alert && time_reached_period(Timer_CH_2, pager.kind == PAGER_KIND_CALL ? 1 : 2))
    {
        set_led_color(1);
        WaitMs(2);
        set_led_color(0);
    }

    if (settings_save_pending)
    {
        settings_save_pending = 0;
        save_settings_to_flash();
    }
    pager_info_refresh();

    if (epd_state_handler()) // display still busy with the previous refresh
        return;

    if (pager_clock_dirty)
    {
        pager_clock_dirty = 0;
        uint8_t full = pager_clock_full;
        pager_clock_full = 0;
        epd_display(get_time(), battery_mv, 0, full);
        return;
    }

    if (!pager_dirty)
        return;
    pager_dirty = 0;

    uint8_t full = pager_want_full || (pager_partial_count >= PAGER_FULL_REFRESH_EVERY);
    pager_want_full = 0;
    pager_partial_count = full ? 0 : pager_partial_count + 1;
    epd_display_message(get_time(), full);
}
