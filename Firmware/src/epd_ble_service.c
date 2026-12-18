#include "epd_ble_service.h"

#include <stdint.h>
#include "tl_common.h"
#include "stack/ble/ble.h"

#include "epd.h"
#include "ble.h"
#include "pager.h"
#include "nfc.h"

extern uint8_t *epd_temp;

#define ASSERT_MIN_LEN(val, min_len) \
	if (val < min_len)               \
	{                                \
		return 0;                    \
	}

extern unsigned char epd_buffer[epd_buffer_size];
unsigned int byte_pos = 0;

int epd_ble_handle_write(void *p)
{
	rf_packet_att_write_t *req = (rf_packet_att_write_t *)p;
	uint8_t *payload = &req->value;
	unsigned int payload_len = req->l2capLen - 3;

	ASSERT_MIN_LEN(payload_len, 1);

	switch (payload[0])
	{
	// Clear EPD display.
	case 0x00:
		ASSERT_MIN_LEN(payload_len, 2);
		memset(epd_buffer, payload[1], sizeof(epd_buffer));
		ble_set_connection_speed(40);
		return 0;
	// Push buffer to display.
	case 0x01:
		ble_set_connection_speed(200);
		EPD_Display(epd_buffer, epd_buffer_size, 1);
		return 0;
	// Set byte_pos.
	case 0x02:
		ASSERT_MIN_LEN(payload_len, 3);
		byte_pos = payload[1] << 8 | payload[2];
		return 0;
	// Write data to image buffer.
	case 0x03:
		if (byte_pos + payload_len - 1 >= sizeof(epd_buffer) + 1)
		{
			return 0;
		}
		memcpy(epd_buffer + byte_pos, payload + 1, payload_len - 1);
		byte_pos += payload_len - 1;
		return 0;
	case 0x04: // decode & display a TIFF image
		epd_display_tiff(epd_buffer, byte_pos);
		return 0;

	// ----- Pager (text messages rendered on the device) -----
	// 0x10 <title utf8>              start a new message, clears the body
	case 0x10:
		ble_set_connection_speed(40); // fast while the chunks arrive
		pager_begin(payload + 1, payload_len - 1);
		return 0;
	// 0x11 <body utf8 chunk>         append to the body
	case 0x11:
		pager_append(payload + 1, payload_len - 1);
		return 0;
	// 0x12 <flags> [kind icon unread] show it (bit0 full refresh, bit1 alert LED)
	case 0x12:
		ble_set_connection_speed(200);
		if (payload_len >= 5)
			pager_show_ex(payload[1], payload[2], payload[3], payload[4]);
		else
			pager_show(payload_len > 1 ? payload[1] : 0);
		return 0;
	// 0x13                           dismiss, back to the clock screen
	case 0x13:
		pager_dismiss();
		return 0;
	// 0x14 <uri prefix code> <uri>   set the URL a phone gets when tapping NFC
	//                                (prefix 0xFF clears it)
	case 0x14:
		ASSERT_MIN_LEN(payload_len, 2);
		nfc_set_uri(payload[1], payload + 2, payload_len - 2);
		return 0;
	// 0x15                           acknowledge the alert (stop LED)
	case 0x15:
		pager_ack();
		return 0;
	// 0x16 <flags> <title len> <title> <body>   whole message in one write
	case 0x16:
	{
		ASSERT_MIN_LEN(payload_len, 3);
		unsigned int title_len = payload[2];
		if (3 + title_len > payload_len)
			return 0;
		pager_set_message(payload + 3, title_len, payload + 3 + title_len, payload_len - 3 - title_len, payload[1]);
		return 0;
	}
	// 0x17 <flags> <kind> <icon> <unread> <title len> <title> <body>   message v2
	case 0x17:
	{
		ASSERT_MIN_LEN(payload_len, 6);
		unsigned int title_len = payload[5];
		if (6 + title_len > payload_len)
			return 0;
		pager_begin(payload + 6, title_len);
		pager_append(payload + 6 + title_len, payload_len - 6 - title_len);
		pager_show_ex(payload[1], payload[2], payload[3], payload[4]);
		return 0;
	}
	// 0x18 <unread>                  notifications waiting on the phone (badge)
	case 0x18:
		ASSERT_MIN_LEN(payload_len, 2);
		pager_set_unread(payload[1]);
		return 0;
	// 0x19 <key> <value>             setting: 1 inverse, 2 auto return minutes,
	//                                3 label text, 4 red accents, 5 battery type,
	//                                6 pet scene delay minutes
	case 0x19:
		ASSERT_MIN_LEN(payload_len, 2);
		pager_set_setting(payload[1], payload + 2, payload_len - 2);
		return 0;
	// 0x1A <phone batt> <weather icon> <temp> <event text>   clock screen extras
	case 0x1A:
		pager_set_ambient(payload + 1, payload_len - 1);
		return 0;
	// 0x1B <21 bytes>                weather for the pet scene (pet.h, README)
	case 0x1B:
		pager_set_scene(payload + 1, payload_len - 1);
		return 0;
	default:
		return 0;
	}

	return 0;
}
