#pragma once
#include <stdint.h>

// Two buttons on the LED pads (see flash.h HW_*). Events for pager_button():
#define BTN_UP 1
#define BTN_DOWN 2
#define BTN_BOTH 3
#define BTN_LONG 0x10 // or-ed in: held 0.7 s (both buttons: 2.5 s)

// Read the buttons (main loop). Returns 1 while one is held: stay awake then.
uint8_t buttons_poll(void);

// Test: pads seen low right now (bit0 red, bit1 green, bit2 blue; read only)
// and how many presses were seen since boot (any mode, wraps at 255).
uint8_t buttons_raw(void);
extern uint8_t buttons_presses;

// The pads used by the HW_PADS_* setting: Up pad, Down pad (PAD_* bits, before HW_SWAP)
#define PAD_RED 1
#define PAD_GREEN 2
#define PAD_BLUE 4
void buttons_pads(uint8_t hw, uint8_t *up, uint8_t *down);
