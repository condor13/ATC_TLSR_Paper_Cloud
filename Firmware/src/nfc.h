#pragma once
#include <stdint.h>
#include "main.h"

void init_nfc(void);      // cold boot: configure FM11NC08, build NDEF
void init_nfc_deep(void); // after deep retention: GPIO only
void nfc_handler(void);   // main loop: answer phone APDUs
void nfc_set_uri(uint8_t prefix, const uint8_t *uri, int len); // tap URL (saved to flash)
uint8_t nfc_take_field_event(void); // 1 once after a phone field was seen
uint8_t nfc_wakeup_allowed(void);   // 0 while IRQ_N is backed off as wakeup source
