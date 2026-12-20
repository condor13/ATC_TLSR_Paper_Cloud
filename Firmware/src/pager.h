#pragma once
#include <stdint.h>

// Pager mode: the phone pushes short text messages which are rendered on the
// e-paper. Rendering never happens inside a BLE/NFC callback: the callbacks only
// store the text and mark it dirty, and pager_handler() (main loop) draws the
// newest state once the display is idle. Bursts of updates therefore coalesce.

#define PAGER_TITLE_MAX 32
#define PAGER_BODY_MAX 256
#define PAGER_EVENT_MAX 40

#define PAGER_PROTO_VERSION 2
#define PAGER_FW_MAJOR 2
#define PAGER_FW_MINOR 5

// Flags for pager_show() / BLE opcodes 0x12, 0x16 and 0x17
#define PAGER_FLAG_FULL_REFRESH 0x01 // full (flashing) refresh instead of partial
#define PAGER_FLAG_ALERT 0x02        // blink the LED until acknowledged

// Message kinds (opcode 0x17)
#define PAGER_KIND_NOTE 0
#define PAGER_KIND_CALL 1   // incoming call, title = caller
#define PAGER_KIND_MISSED 2 // missed call, title = caller

// Icons: the character code in Icons_16 (icons_material.h). The phone picks one.
#define ICON_NONE 0
#define ICON_CHAT 1
#define ICON_MAIL 2
#define ICON_CALL 3
#define ICON_MISSED 4
#define ICON_EVENT 5
#define ICON_BELL 6
#define ICON_ALARM 7
#define ICON_DELIVERY 8
#define ICON_GROUP 9
#define ICON_MUSIC 10
#define ICON_MONEY 11
#define ICON_PLACE 12
#define ICON_WARNING 13
#define ICON_BATTERY 14
#define ICON_NEWS 15
#define ICON_VIDEO 16
#define ICON_LOCK 17
#define ICON_PERSON 18
#define ICON_PHONE 19
#define ICON_SUN 20
#define ICON_PARTLY 21
#define ICON_CLOUD 22
#define ICON_RAIN 23
#define ICON_SNOW 24
#define ICON_STORM 25
#define ICON_FOG 26
#define ICON_LAST 26

// Settings keys (opcode 0x19)
#define PAGER_SET_INVERSE 1    // u8 0/1
#define PAGER_SET_AUTO_CLEAR 2 // u8 minutes, 0 = never
#define PAGER_SET_LABEL 3      // text, empty = ESL_xxxxxx
#define PAGER_SET_RED 4        // u8 0/1, red accents on three colour panels
#define PAGER_SET_BATTERY 5    // u8 BATTERY_AUTO / BATTERY_COIN / BATTERY_LIPO
#define PAGER_SET_PET 6        // u8 minutes on the clock before the pet scene, 0 = never
#define PAGER_SET_HARDWARE 7   // u8 HW_* bits (flash.h): LED fitted (0) or buttons on its pads

// Button events sent to the phone (notification on the RxTx characteristic: 0xB7 <event>)
#define PAGER_EV_REJECT_CALL 1 // hold Down on an incoming call
#define PAGER_EV_SILENCE 2     // Up on an incoming call
#define PAGER_EV_DISMISSED 3   // hold Down on a message: cleared on the pager
#define PAGER_EV_FED 4         // hold Up on the pet: unread count cleared on the pager
#define PAGER_EV_BYTE 0xB7

#define PAGER_HISTORY 3 // messages kept for Up / Down

#define PAGER_LIPO_SEEN_MV 3450 // a coin cell never gets here

#define PAGER_BATTERY_LOW 20 // percent

typedef struct
{
    uint8_t active;  // a message is on screen (clock screen suspended)
    uint8_t alert;   // unacknowledged alert, LED blinks
    uint8_t kind;    // PAGER_KIND_*
    uint8_t icon;    // ICON_*
    uint8_t unread;  // notifications waiting on the phone (badge), 0 = none
    uint8_t age_min; // minutes the message has been shown (auto return)
    uint8_t hist_pos;   // 0 = a new message; n = the n-th newest, picked with the buttons
    uint8_t hist_count; // messages kept
    char title[PAGER_TITLE_MAX + 1];
    char body[PAGER_BODY_MAX + 1];
} pager_state_t;

// Things the phone knows and the clock screen shows. Unknown values: 0xFF / 0 / -128.
typedef struct
{
    uint8_t phone_battery; // percent, 0xFF = unknown
    uint8_t weather_icon;  // ICON_SUN.., 0 = no weather
    int8_t weather_temp;   // degrees, -128 = unknown
    char event[PAGER_EVENT_MAX + 1]; // next calendar event, already formatted ("14:30 Standup")
} pager_ambient_t;

extern pager_state_t pager;
extern pager_ambient_t pager_ambient;

// Read-only info record behind the image characteristic (see README)
#define PAGER_INFO_LEN 40
extern uint8_t pager_info[PAGER_INFO_LEN];

void pager_begin(const uint8_t *title, int len);
void pager_append(const uint8_t *text, int len);
void pager_show(uint8_t flags);
void pager_show_ex(uint8_t flags, uint8_t kind, uint8_t icon, uint8_t unread);
void pager_set_message(const uint8_t *title, int title_len, const uint8_t *body, int body_len, uint8_t flags);
void pager_dismiss(void);
void pager_ack(void);
void pager_set_unread(uint8_t unread);
void pager_set_setting(uint8_t key, const uint8_t *value, int len);
void pager_set_ambient(const uint8_t *data, int len);
uint8_t pager_is_active(void);
void pager_minute_tick(void);
void pager_handler(void);
void pager_battery_reading(uint16_t mv);
void pager_set_scene(const uint8_t *data, int len); // opcode 0x1B, see pet.h
void pager_wake(void);                              // NFC tap: back from the pet scene to the clock
uint8_t pager_pet_showing(void);
void pager_button(uint8_t ev);         // buttons.h BTN_*
void pager_hardware_changed(void);     // LED / buttons setting changed by the buttons themselves
uint8_t pager_info_showing(void);      // both buttons held: the info screen
uint8_t pager_pet_mood(void);          // 1 petted, 2 fed (until the next minute)
