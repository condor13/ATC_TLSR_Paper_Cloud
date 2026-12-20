#include <stdint.h>
#include "tl_common.h"
#include "drivers.h"
#include "main.h"
#include "flash.h"
#include "led.h"
#include "pager.h"
#include "buttons.h"

extern settings_struct settings;

#define LONG_US 700000
#define BOTH_LONG_US 2500000
#define MIN_PRESS_US 30000 // shorter is contact bounce
#define PROBE_EVERY_US 200000

RAM static uint8_t b_prev;      // pins seen low last time (bit0 red pad, bit1 green pad)
RAM static uint8_t b_held;      // every pin seen low during this press
RAM static uint8_t b_long;      // the long press of this press has fired
RAM static uint8_t b_blue_seen; // LED mode: the press was seen with the blue pad driven low
RAM static uint32_t b_t0, b_probe;
RAM uint8_t buttons_presses;

static uint8_t read_pins(void)
{
    return (gpio_read(LED_RED) ? 0 : 1) | (gpio_read(LED_GREEN) ? 0 : 2);
}

uint8_t buttons_raw(void)
{
    return read_pins() | (gpio_read(LED_BLUE) ? 0 : 4);
}

static uint8_t sample(void)
{
    if (settings.hw_buttons & HW_BUTTONS)
        return read_pins();
    // LED mode (the LEDs are off whenever this runs): only "both held" matters,
    // it switches to buttons. Their common may be GND or the blue pad, so also
    // look with the blue pad pulled low for a moment (a blue LED would not show it).
    uint8_t r = read_pins();
    if (r == 3)
    {
        b_blue_seen = 0;
        return 3;
    }
    if (!b_prev && !clock_time_exceed(b_probe, PROBE_EVERY_US))
        return 0;
    b_probe = clock_time();
    gpio_write(LED_BLUE, 0);
    gpio_set_output_en(LED_BLUE, 1);
    sleep_us(20);
    r = read_pins();
    gpio_set_output_en(LED_BLUE, 0);
    if (r == 3)
    {
        b_blue_seen = 1;
        return 3;
    }
    return 0;
}

static void fire(uint8_t mask, uint8_t is_long)
{
    if (!(settings.hw_buttons & HW_BUTTONS))
    {
        if (mask == 3 && is_long)
        {
            settings.hw_buttons = HW_BUTTONS | (b_blue_seen ? HW_COMMON_BLUE : 0);
            init_led();
            pager_hardware_changed();
            pager_button(BTN_BOTH | BTN_LONG); // shows the info screen
        }
        return;
    }
    uint8_t ev = mask;
    if ((settings.hw_buttons & HW_SWAP) && mask != 3)
        ev = mask ^ 3;
    pager_button(ev | (is_long ? BTN_LONG : 0));
}

uint8_t buttons_poll(void)
{
    uint8_t s = sample();
    if (s && !b_prev)
    {
        b_t0 = clock_time();
        buttons_presses++;
        b_held = 0;
        b_long = 0;
    }
    if (s)
    {
        b_held |= s;
        if (!b_long && clock_time_exceed(b_t0, b_held == 3 ? BOTH_LONG_US : LONG_US))
        {
            b_long = 1;
            fire(b_held, 1);
        }
    }
    else if (b_prev && !b_long && b_held != 3 && clock_time_exceed(b_t0, MIN_PRESS_US))
        fire(b_held, 0);
    b_prev = s;
    return s != 0;
}
