# ATC_TLSR_Paper
Custom BLE firmware for Hanshow E-Paper Shelf Labels / Price Tags using the TLSR8359 ARM SOC

<h1 style="color:red;font-size:25px;">Please note that this firmware ONLY works on Price Tags with the TLSR Microcontroller! Make sure to check the <a href="#compatible-hanshow-models">list of compatible models</a>.</h1>


As BLE can be enabled on the Telink TLSR8359 so i decided to make a custom firmware instead of reversing the stock firmware and its 2.4Ghz RF Protocol

This repo is made together with this explanation video:(click on it)

[![YoutubeVideo](https://img.youtube.com/vi/ANHz7EgWx7k/0.jpg)](https://www.youtube.com/watch?v=ANHz7EgWx7k)


WebSerial Firmware flasher Tool: 
https://atc1441.github.io/ATC_TLSR_Paper_UART_Flasher.html

WebBluetooth Image Uploader:
https://atc1441.github.io/ATC_TLSR_Paper_Image_Upload.html

WebBluetooth Firmware OTA Flashing:
https://atc1441.github.io/ATC_TLSR_Paper_OTA_writing.html

#### Pager mode (phone -> e-paper, BLE + NFC)
The firmware can work as a small pager next to your phone. Two screens in the Inter
typeface, black on white or white on black (*inverse*):
- **Clock**: date, battery and connection at the top, a large clock, then the pager's
  name (a label you choose; the Bluetooth name stays `ESL_XXXXXX`), the number of unread
  notifications, and, when the app sends them, the next calendar event, the weather and
  the phone's battery.
- **Message**: an icon, SENDER and time over a hairline, then the text in the largest
  size that fits. `+3` means three more notifications are waiting. Incoming and missed
  calls get their own large layout. A dot before the sender means the alert has not
  been acknowledged.
- The pager can go back to the clock by itself after 1-60 minutes (never during a
  ringing call). A low pager battery shows on the screen and as a phone notification.
- Battery: the chip measures its own supply voltage. *Coin cell* maps 2.2-3.1 V linearly
  to 0-100 % (the original CR2450). *LiPo* uses a LiPo discharge curve (4.2 V = 100 %,
  3.83 V = 50 %, 3.4 V = 0 %) for a single cell wired straight to the battery pads.
  *Auto* (default) starts as coin cell and switches to LiPo for good the first time it
  reads 3.45 V or more. Set it in the app or on the web page. Note that the TLSR8359 is
  specified up to 3.6 V; a full LiPo (4.2 V) is above that.
- On black/white/red panels the accents (badge, missed calls, alerts, low battery) are
  red; this can be switched off.
- **Pet** (firmware 2.2, 2.13" panels): a small stitched bunny lives on the clock screen.
  After 5 idle minutes (2-30 or never, set in the app or on the web page) the clock makes
  room for its street: a 1-bit pixel-art house, lantern and tree, with the time moving
  to the bottom left next to the day's low and high. Tap the pager with a phone to get
  the clock back; a message also ends it. The scene follows the phone's weather and the
  time of day: day sky with sun, dithered sunrise/sunset with a striped red sun (birds in
  the morning, lit windows in the evening), night drawn light on dark with the moon in
  its real phase, stars and a sleeping bunny. Clouds by cloud cover (grey sky when
  overcast), drizzle and rain by intensity slanting with the wind, splashes and a
  puddle, freezing rain with icicles, snow falling and lying (snow caps on the roof,
  branches, lantern and tombstone), hail, thunderstorms with red lightning, a flipped
  umbrella and a scared bunny, fog by visibility, wind swooshes, drifting leaves and
  chimney smoke blown sideways. Spring blossom, a full summer crown, red autumn leaves
  and a pumpkin, a bare winter tree with a candle. The bunny holds an umbrella when it
  rains, keeps one ready when rain is likely, wears a scarf in the cold, sunglasses at
  UV 6+ and fans itself above 28 °C. Carrots in its patch count the unread
  notifications (up to 4). Without weather from the phone it uses the clock screen's
  weather icon, the month and usual sunrise/sunset times. The art is drawn by
  `Firmware/tools/pet_art.py`, which writes `Firmware/src/pet_art.h`.

**Buttons instead of the LED** (firmware 2.3, any two pads since 2.5): with the LED
resistors removed, two push buttons can go on any two of the three LED pads (red PD2,
green PD3, blue PA7), their other side to ground. With the buttons on red and green the
common wire may also go to the blue pad, which the firmware then holds low. Never wire
a button to the VCC pad. Switch the firmware to buttons by holding both for about 3
seconds (it finds out which pads they are on and where the common wire goes), or in the
app / web page. Holding both again shows an info screen (firmware, name,
battery, wiring); any press closes it. With the LED still fitted nothing changes: the
firmware never drives a pin high, so a button pressed while the LED is in use is safe.

Screen | Up | Down | Hold Up | Hold Down
-------|----|------|---------|----------
Clock | pet scene | last messages | | 
Message | older | newer | | clear (the phone clears it too)
Incoming call | silence the ringer | | | decline the call
Pet | pat it (a heart) | clock | feed it (two hearts, all read) | 

The first press on a new, blinking message only acknowledges it. The last three
messages are kept (calls that are ringing are not). Button events reach the app as RxTx
notifications `0xB7, event` (1 decline call, 2 silence, 3 cleared, 4 fed).

**Android app** (`Pager_Android`, install `Pager_Android/ESL-Pager.apk`, Android 8+):
mirrors your phone's notifications and calls to one or several pagers, lets you write
messages, choose which apps are forwarded, set each pager's name, inverse, red accents
and auto return, and shows a live preview of the e-paper. The clock-screen extras are
optional: calendar (reads your next event on the phone), weather (sends your approximate
location, rounded to about 1 km, to open-meteo.com at most every 30 minutes) and phone
battery. The weather request also brings what the pet scene needs (cloud cover, wind,
gusts, feels-like, humidity, visibility, sunrise/sunset, low/high, UV, rain chance, snow
depth); moon phase and season (by hemisphere) are computed on the phone.
Firmware updates: the app carries the current firmware and offers it when a
pager runs an older one; any `.bin` can also be installed from a file.
*Tap to open this app* stores `eslpager://open` in the NFC tag, so tapping the pager
opens the app on that pager. Text shared from any app ("Share" -> Pager) lands in the
message field.
Build it yourself with `cd Pager_Android && ./gradlew assembleRelease` (Android SDK
required; this also copies `Firmware/ATC_Paper.bin` into the app). The APK is signed with
a debug key: fine to install, not for a store.

**Web page** (`Pager_Web/index.html`, served over HTTPS, Chrome on Android/desktop):
send messages over Web Bluetooth and Web NFC without installing anything, change the
display settings, and update the firmware from a `.bin` file.

Firmware updates (app and web page) write the image to the second flash bank, let the
pager sum the whole bank and only send the install command when that matches, so an
interrupted or corrupted transfer leaves the old firmware running. Images must contain
`KNLT` at offset 8 and be at most 0x1FF00 bytes.

NFC (FM11NC08I, models with "N"): the tag behaves as an NFC Forum Type 4 tag.
- Tapping the pager with a phone opens the "tap link" (set from the app or the web page).
  The link gets `#ESL_XXXXXX` appended so the phone connects to the right pager.
- Writing a Text NDEF record to the tag shows it as a message. Writing a URI record sets
  the tap link.
- A tap also wakes the device and acknowledges the alert.

Fonts are generated from Inter (SIL OFL 1.1, see `Firmware/tools/OFL-Inter.txt`) with
`Firmware/tools/ttf2gfx.py`. Icons come from Material Icons (Apache 2.0, see
`Firmware/tools/LICENSE-MaterialIcons.txt`).

BLE protocol, written to the image characteristic `4B646063-6264-F3A7-8941-E65356EA82FE`:

Opcode | Payload | Meaning
:-----:|---------|--------
0x17 | flags, kind, icon, unread, title_len, title, body | whole message in one write (firmware 2.x)
0x16 | flags, title_len, title, body | whole message in one write
0x10 | title | start a message (clears body)
0x11 | text | append to body (chunked writes for small MTU)
0x12 | flags [, kind, icon, unread] | show the message
0x13 | - | dismiss, back to the clock screen
0x14 | uri_prefix, uri | NFC tap link (NDEF URI code, 0x04 = https://, max 63 bytes; 0xFF clears). Sent in one write, needs MTU > 65
0x15 | - | acknowledge alert
0x18 | unread | update the unread badge
0x19 | key, value | setting, saved in flash: 1 inverse (0/1), 2 auto return (minutes, 0 = never), 3 label (text, empty = `ESL_XXXXXX`, max 20), 4 red accents (0/1), 5 battery (0 auto, 1 coin cell, 2 LiPo), 6 pet scene after (minutes, 0 = never), 7 LED pads (bit0 buttons, bit1 swap up/down, bit2 common wire on the blue pad, bits 3-4 pads: 0 Up red / Down green, 1 Up blue / Down green, 2 Up red / Down blue; 0 = LED)
0x1A | phone_batt, weather_icon, temp, event | clock extras: phone battery % (0xFF unknown), weather icon (0 none), temperature in °C (int8, -128 unknown), next event text
0x1B | 21 bytes | pet scene weather (2.2): kind (1 clear, 2 partly, 3 cloudy, 4 fog, 5 drizzle, 6 rain, 7 freezing, 8 snow, 10 thunder, 11 hail), intensity 0-3, cloud %, wind km/h, gust km/h, wind east-west km/h (int8, + = to the right), feels-like °C (int8), humidity %, visibility ×100 m, sunrise and sunset (minutes after local midnight, 16 bit little-endian each), low and high °C (int8, -128 unknown), rain chance %, UV index, snow depth cm, moon age (days 0-29), season (0 spring .. 3 winter), is day

Flags: bit0 = full refresh (otherwise partial, a full refresh is forced every 10 messages),
bit1 = alert (red LED flash every 2 s, every 1 s for calls, until acknowledged).
Kind: 0 notification, 1 incoming call, 2 missed call. `unread` counts the message itself.
Icons: 1 chat, 2 mail, 3 call, 4 missed call, 5 event, 6 bell, 7 alarm, 8 delivery,
9 group, 10 music, 11 money, 12 place, 13 warning, 14 battery, 15 news, 16 video, 17 lock,
18 person, 19 phone; weather 20 sun, 21 partly cloudy, 22 cloud, 23 rain, 24 snow,
25 storm, 26 fog.
Text is printable ASCII only, the app and web page transliterate accents. Set the time
with the RxTx characteristic (`0xDD` + 32 bit big-endian local time); the app and web
page do this on connect.

Reading the image characteristic returns 32 bytes on firmware 2.x (one byte before):
protocol version (2), firmware major, minor, display model, colours (2 or 3), width
(16 bit little-endian), height, inverse, auto return minutes, battery %, red accents,
then the label (20 bytes, zero padded). Firmware 2.1 adds battery type (byte 32) and
battery millivolts (bytes 33-34, little-endian), 2.2 the pet scene delay (byte 35), 2.3 the LED pad setting (byte 36), 2.4 a button test: pads low right now (byte 37, bit0 red, bit1 green, bit2 blue), presses seen since boot (byte 38), last button action (byte 39). The web page has a "Test buttons" panel that shows these live. Settings survive firmware updates that
add new settings.

#### Compiling:
Python needs to be installed
##### Windows:
To compile under windows navigate with a command prompt to the "Firmware" folder

Enter "makeit.exe" and wait till the Compiling is done.


##### Linux:
Navigate with a Terminal into the "Firmware" Folder

Enter "make" and wait till the Compiling is done.

#### Flashing:
Open the Compiled .bin firmware with the WebSerial Flasher and write it to Flash.

On first Connection it is needed to Unlock the flash of the TLSR8359

#### About the display:
The e-ink panel used in this ESL is 250 by 122 pixels, black and white (no gray levels...yet).

Larry Bank added his OneBitDisplay (https://github.com/bitbank2/OneBitDisplay) and TIFF_G4 (https://github.com/bitbank2/TIFF_G4) libraries to make it easy to generate text and graphics. For anyone wanting to write directly to the display buffer, the memory is laid out like a typical 1-bpp bitmap except that it is rotated 90 degrees clockwise. In other words, the display is really 122 wide by 250 tall, but laying on its side. Each byte contains 8 pixels with the most significant bit on the left. Black is 0 and white is 1. Each row of 122 pixels uses 16 bytes. Here is an example function to set a pixel given the x,y of the orientation (portrait) that the display is used:<br>
<br>
```
void SetPixel(int x, int y, uint8_t *pDisplayBuffer)
{
   uint8_t *d = &pDisplayBuffer[(y >> 3) + (249-x)*16];
   *d &= ~(0x80 >> (y & 7)); // set pixel to black
}
```


The following hardware is currently supported,
most displays are detected automatically if that fails you can select the correct one in the OTA flashing tool.
The graphical layout is not edited for each screen size and will not fit nicely on all especially the 1.54" Version.

## Compatible Hanshow models:
Hanshow [explains](https://fcc.report/FCC-ID/2AHB5-M3NT/4535921.pdf) their naming scheme as follows:
> Stellar-XXX E31X  
> XXX and X stand for hardware, such as Stellar-M3YN@ E31H
> - M = 2.13 inch
> - 3 = three-color display: black/white/red
> - Y = three-color display: black/white/yellow
> - N = NFC chip
> - H = High-resolution
> - A = No reed switch
> - @ = LED light

This firmware requires hardware based on the TLSR8359 chip, which is usually the case for Stellar-xxNx models, but **not** models without an N.

The following models have been confirmed to work:

Name                       |Display                       |  Case front               |  Case back
:-------------------------:|:-------------------------:|:-------------------------:|:-------------------------:
Stellar-MFN@ E31A | 2,13" 212x104 |  ![](/Compatible_models/Stellar-MFN%40_Front.jpg)|  ![](/Compatible_models/Stellar-MFN%40_Back.jpg)
Stellar-M3N@ E31HA | 2,13" 250x122 | ![](/Compatible_models/Stellar-M3N%40_Front.jpg)|  ![](/Compatible_models/Stellar-M3N%40_Back.jpg)
Stellar-MN@ E31H | 2,13" 250x122 | ![](/Compatible_models/Stellar-MN%40_Front.jpg)|  ![](/Compatible_models/Stellar-MN%40_Back.jpg)
Stellar-S3TN@ E31HA | 1,54" 200x200 | ![](/Compatible_models/Stellar-S3TN%40_Front.jpg)|  ![](/Compatible_models/Stellar-S3TN%40_Back.jpg)
