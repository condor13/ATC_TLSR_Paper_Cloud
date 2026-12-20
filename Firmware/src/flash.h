#pragma once

#define NFC_URI_MAX 63
#define PAGER_LABEL_MAX 20

#define BATTERY_AUTO 0 // coin cell until a LiPo voltage is seen, then LiPo for good
#define BATTERY_COIN 1 // 3 V lithium coin cell (original Hanshow power)
#define BATTERY_LIPO 2 // single LiPo / Li-ion cell on the battery pads

// Buttons on the LED pads (the LED resistors removed): red pad PD2, green pad PD3
#define HW_BUTTONS 0x01     // the pads are buttons to GND, not LEDs
#define HW_SWAP 0x02        // green pad is Up (default: red pad is Up)
#define HW_COMMON_BLUE 0x04 // the buttons' common wire is on the blue pad (PA7), not GND (red + green only)
#define HW_PADS_SHIFT 3     // bits 3-4: which two pads have the buttons (Up first, before HW_SWAP)
#define HW_PADS_MASK 0x18
#define HW_PADS_RED_GREEN 0x00
#define HW_PADS_BLUE_GREEN 0x08
#define HW_PADS_RED_BLUE 0x10
#define HW_ALL 0x1F

typedef struct Settings_struct
{
	uint32_t magic;
	uint32_t len;
	uint8_t temp_C_or_F;
	uint8_t advertising_temp_C_or_F;
	uint8_t blinking_smiley;
	uint8_t comfort_smiley;
	uint8_t show_batt_enabled;
	uint8_t advertising_interval;//advise new values - multiply by 10 for value
	uint8_t measure_interval;//time = loop interval * factor (def: about 7 * X)
	int8_t temp_offset;
	uint8_t temp_alarm_point;//divide by ten for value
	uint8_t nfc_uri_prefix;// NDEF URI identifier code (0x04 = "https://"), 0xFF = no URI record
	char nfc_uri[NFC_URI_MAX + 1];// rest of the URI the tag hands out on a phone tap, 0-terminated
	uint8_t inverse;// 1 = white on black screens
	uint8_t auto_clear_min;// return to the clock this many minutes after a message (0 = never)
	uint8_t red_accents;// use the red ink of three colour panels for alerts (1 = on)
	char label[PAGER_LABEL_MAX + 1];// name shown on the clock screen (empty = ESL_xxxxxx), the BLE name stays
	uint8_t battery_type;// BATTERY_AUTO / BATTERY_COIN / BATTERY_LIPO, how voltage maps to percent
	uint8_t pet_delay_min;// show the pet scene after this many idle minutes on the clock (0 = never)
	uint8_t hw_buttons;// HW_* bits: 0 = the RGB LED is fitted; buttons on the LED pads instead
	uint8_t crc;// Needs to be at the last position otherwise the settings can not be validated on next boot!!!!
} settings_struct;


void init_flash(void);
void reset_settings_to_default(void);
void save_settings_to_flash(void);
uint8_t get_crc(void);
