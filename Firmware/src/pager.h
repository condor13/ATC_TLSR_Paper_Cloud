#pragma once
#include <stdint.h>

// Pager mode: the phone pushes short text messages which are rendered on the
// e-paper. Rendering never happens inside a BLE/NFC callback: the callbacks only
// store the text and mark it dirty, and pager_handler() (main loop) draws the
// newest message once the display is idle. Bursts of updates therefore coalesce.

#define PAGER_TITLE_MAX 32
#define PAGER_BODY_MAX 256

// Flags for pager_show() / BLE opcodes 0x12 and 0x16
#define PAGER_FLAG_FULL_REFRESH 0x01 // full (flashing) refresh instead of partial
#define PAGER_FLAG_ALERT 0x02        // blink the LED until acknowledged

typedef struct
{
    uint8_t active;                     // a message is on screen (clock screen suspended)
    uint8_t alert;                      // unacknowledged alert, LED blinks
    char title[PAGER_TITLE_MAX + 1];
    char body[PAGER_BODY_MAX + 1];
} pager_state_t;

void pager_begin(const uint8_t *title, int len);
void pager_append(const uint8_t *text, int len);
void pager_show(uint8_t flags);
void pager_set_message(const uint8_t *title, int title_len, const uint8_t *body, int body_len, uint8_t flags);
void pager_dismiss(void);
void pager_ack(void);
uint8_t pager_is_active(void);
void pager_minute_tick(void);
void pager_handler(void);
