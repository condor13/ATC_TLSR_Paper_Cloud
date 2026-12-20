#include <stdint.h>
#include "tl_common.h"
#include "drivers.h"
#include "stack/ble/ble.h"
#include "drivers/8258/flash.h"
#include "led.h"
#include "main.h"
#include "flash.h"
#include "buttons.h"

extern settings_struct settings;

// The RGB LED is common anode: a colour lights while its pin drives low. "Off"
// means not driven at all (input with a pull-up), so a button soldered to a LED
// pad can never short a pin that drives high, whatever the setting says.
static void pin_idle(GPIO_PinTypeDef pin, GPIO_PullTypeDef pull)
{
    gpio_set_func(pin, AS_GPIO);
    gpio_setup_up_down_resistor(pin, pull);
    gpio_write(pin, 0);
    gpio_set_output_en(pin, 0);
    gpio_set_input_en(pin, 1);
}

static void led_pin(GPIO_PinTypeDef pin, uint8_t on)
{
    gpio_write(pin, 0);
    gpio_set_output_en(pin, on);
}

static const GPIO_PinTypeDef pad_pin[3] = {LED_RED, LED_GREEN, LED_BLUE};

// Also called again once the settings are loaded, and when the hardware setting changes
_attribute_ram_code_ void init_led(void)
{
    uint8_t hw = settings.hw_buttons;
    uint8_t wake = PAD_RED | PAD_GREEN | PAD_BLUE; // pads whose press (low) wakes the chip
    if (hw & HW_BUTTONS)
    {
        uint8_t up, down;
        buttons_pads(hw, &up, &down);
        uint8_t used = up | down;
        uint8_t blue_common = (hw & HW_COMMON_BLUE) && !(used & PAD_BLUE);
        // common on the blue pad: weak pull-ups against its drive; common on GND:
        // stronger pull-ups, less noise
        for (int i = 0; i < 3; i++)
            pin_idle(pad_pin[i], (used & (1 << i)) ? (blue_common ? PM_PIN_PULLUP_1M : PM_PIN_PULLUP_10K) : PM_PIN_PULLUP_1M);
        if (blue_common)
        {
            gpio_setup_up_down_resistor(LED_BLUE, PM_PIN_PULLDOWN_100K);
            gpio_set_output_en(LED_BLUE, 1); // low: the buttons' ground
        }
        wake = used;
    }
    else
    {
        for (int i = 0; i < 3; i++)
            pin_idle(pad_pin[i], PM_PIN_PULLUP_1M);
    }
    for (int i = 0; i < 3; i++)
        cpu_set_gpio_wakeup(pad_pin[i], 0, (wake >> i) & 1);
}

uint8_t led_fitted(void)
{
    return !(settings.hw_buttons & HW_BUTTONS);
}

_attribute_ram_code_ void set_led_color(uint8_t color)
{
    if (!led_fitted())
        return;
    led_pin(LED_RED, color == 1);
    led_pin(LED_GREEN, color == 2);
    led_pin(LED_BLUE, color == 3);
}
