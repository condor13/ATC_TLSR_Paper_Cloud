#pragma once
#include <stdint.h>

// The pet: a small stitched bunny in a 1-bit pixel-art street that follows the
// weather, the time of day and the season. Weather comes from the phone (BLE
// opcode 0x1B, see README); without it the scene falls back to the clock
// screen's weather icon, the month and fixed sunrise/sunset times.

#define PET_W 250
#define PET_H 82 // scene rows on the 250 x 122 panels (screen rows 18..99)
#define PET_CANVAS_BYTES (PET_W * PET_H / 4) // 2 bits per pixel

// Pixel values in the scene canvas
#define PET_PAPER 0
#define PET_INK 1
#define PET_RED 2

// Weather kinds (opcode 0x1B byte 0)
#define PET_WX_UNKNOWN 0
#define PET_WX_CLEAR 1
#define PET_WX_PARTLY 2
#define PET_WX_CLOUDY 3
#define PET_WX_FOG 4
#define PET_WX_DRIZZLE 5
#define PET_WX_RAIN 6
#define PET_WX_FREEZING 7 // freezing rain or drizzle
#define PET_WX_SNOW 8
#define PET_WX_THUNDER 10
#define PET_WX_HAIL 11 // thunderstorm with hail

#define PET_SPRING 0
#define PET_SUMMER 1
#define PET_AUTUMN 2
#define PET_WINTER 3

#define PET_WEATHER_LEN 21 // opcode 0x1B payload

typedef struct
{
    uint8_t valid;        // the phone sent a scene (opcode 0x1B)
    uint8_t kind;         // PET_WX_*
    uint8_t intensity;    // 0 light .. 3 violent
    uint8_t cloud;        // cloud cover, percent
    uint8_t wind;         // km/h
    uint8_t gust;         // km/h
    int8_t wind_x;        // km/h, east-west part of the wind, + = blowing to the right
    int8_t feels;         // apparent temperature, degrees
    uint8_t humidity;     // percent
    uint8_t visibility;   // x 100 m, 255 = 25.5 km or more
    uint16_t sunrise;     // minutes after local midnight
    uint16_t sunset;      // minutes after local midnight
    int8_t temp_min;      // today, degrees, -128 = unknown
    int8_t temp_max;      // today, degrees, -128 = unknown
    uint8_t rain_chance;  // percent, the next hours
    uint8_t uv;           // UV index (max today)
    uint8_t snow_cm;      // snow lying on the ground
    uint8_t moon;         // moon age in days, 0 new .. 14/15 full .. 29
    uint8_t season;       // PET_SPRING.. (the phone knows the hemisphere), 0xFF = by month
    uint8_t is_day;       // 0/1, 0xFF = unknown
} pet_weather_t;

extern pet_weather_t pet_weather;

// Store an opcode 0x1B payload. Returns 1 when it was valid.
uint8_t pet_set_weather(const uint8_t *data, int len);

// Draw the scene for local time t (seconds since 1970, local) into canvas
// (PET_CANVAS_BYTES). weather_icon / temp are the clock screen's (fallback).
// mood: 0 none, 1 petted (a heart), 2 fed (two hearts).
// Returns 1 when the scene is a night scene (drawn light on dark).
uint8_t pet_compose(uint8_t *canvas, uint32_t t, uint8_t unread, uint8_t weather_icon, int8_t temp, uint8_t mood);

static inline uint8_t pet_get(const uint8_t *canvas, int x, int y)
{
    int i = y * PET_W + x;
    return (canvas[i >> 2] >> ((i & 3) * 2)) & 3;
}

#define PET_BUNNY_W 26
#define PET_BUNNY_H 39

// Draw the bunny alone (clock screen) with its top left at (x, y): asleep at
// night, a scarf in the cold. plot(x, y, PET_INK / PET_RED / PET_PAPER) sets one pixel.
void pet_draw_bunny(int x, int y, uint32_t t, int8_t temp, void (*plot)(int x, int y, uint8_t v));
