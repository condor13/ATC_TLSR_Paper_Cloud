#include <stdint.h>
#include "tl_common.h"
#include "main.h"
#include "drivers.h"
#include "vendor/common/user_config.h"
#include "app_config.h"
#include "drivers/8258/gpio_8258.h"

#include "flash.h"

#define MAGIC_WORD 0xABCFF123

RAM settings_struct settings;

void init_flash(void)
{
	flash_read_page(0x78100, sizeof(settings), (uint8_t *)&settings);

	if (settings.magic == MAGIC_WORD && settings.len == sizeof(settings) && settings.crc == get_crc())
		return;

	// Settings of an older firmware are a prefix of the current struct (new
	// fields are only ever added before crc): keep them, default the rest.
	uint32_t old_len = settings.len;
	if (settings.magic == MAGIC_WORD && old_len > 8 && old_len < sizeof(settings))
	{
		uint8_t crc = 0;
		for (int i = 0; i < old_len - 1; i++)
			crc ^= ((uint8_t *)&settings)[i];
		if (crc == ((uint8_t *)&settings)[old_len - 1])
		{
			static settings_struct old;
			memcpy(&old, &settings, old_len - 1);
			reset_settings_to_default();
			memcpy((uint8_t *)&settings + 8, (uint8_t *)&old + 8, old_len - 1 - 8);
			save_settings_to_flash();
			return;
		}
	}
	reset_settings_to_default();
	save_settings_to_flash();
}

void reset_settings_to_default(void)
{
	settings.magic = MAGIC_WORD;
	settings.len = sizeof(settings_struct);

	settings.temp_C_or_F = false;
	settings.advertising_temp_C_or_F = false;
	settings.blinking_smiley = false;
	settings.comfort_smiley = true;
	settings.show_batt_enabled = true;
	settings.advertising_interval = 6;
	settings.measure_interval = 10;
	settings.temp_offset = 0;
	settings.temp_alarm_point = 5;
	settings.nfc_uri_prefix = 0xFF; // no tap URL until the phone app sets one
	settings.nfc_uri[0] = 0;
	settings.inverse = 0;
	settings.auto_clear_min = 0;
	settings.red_accents = 1;
	settings.label[0] = 0;
	settings.battery_type = BATTERY_AUTO;
	settings.pet_delay_min = 5;
	settings.hw_buttons = 0;
}

void save_settings_to_flash(void)
{
	settings.crc = get_crc();
	flash_erase_sector(0x78100);
	flash_write_page(0x78100, sizeof(settings_struct), (uint8_t *)&settings);
}

uint8_t get_crc(void)
{
	uint8_t temp_crc = 0x00;

	for (int i = 0; i < sizeof(settings_struct) - 1; i++) // Iterate over everything expect the last value as it is CRC itself
	{
		temp_crc = temp_crc ^ ((uint8_t *)&settings)[i];
	}
	return temp_crc;
}