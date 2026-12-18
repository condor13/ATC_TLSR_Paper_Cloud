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
The firmware can work as a small pager next to your phone. Two screens, black on white
in the Inter typeface:
- **Clock**: date, battery and connection at the top, a large clock, the pager name and
  temperature at the bottom.
- **Message**: SENDER and time over a hairline, then the text in the largest of three
  sizes that fits. A dot before the sender means the alert has not been acknowledged.

**Android app** (`Pager_Android`, install `Pager_Android/ESL-Pager.apk`, Android 8+):
mirrors your phone's notifications to the pager, lets you write messages, choose which
apps are forwarded, and shows a live preview of the e-paper. Allow Bluetooth and
notification access when asked. *Tap to open this app* stores `eslpager://open` in the
NFC tag, so tapping the pager opens the app on that pager. Text shared from any app
("Share" -> Pager) lands in the message field.
Build it yourself with `cd Pager_Android && ./gradlew assembleRelease` (Android SDK
required). The APK is signed with a debug key: fine to install, not for a store.

**Web page** (`Pager_Web/index.html`, served over HTTPS, Chrome on Android/desktop):
send messages over Web Bluetooth and Web NFC without installing anything.

NFC (FM11NC08I, models with "N"): the tag behaves as an NFC Forum Type 4 tag.
- Tapping the pager with a phone opens the "tap link" (set from the app or the web page).
  The link gets `#ESL_XXXXXX` appended so the phone connects to the right pager.
- Writing a Text NDEF record to the tag shows it as a message. Writing a URI record sets
  the tap link.
- A tap also wakes the device and acknowledges the alert.

Fonts are generated from Inter (SIL OFL 1.1, see `Firmware/tools/OFL-Inter.txt`) with
`Firmware/tools/ttf2gfx.py`.

BLE protocol, written to the image characteristic `4B646063-6264-F3A7-8941-E65356EA82FE`:

Opcode | Payload | Meaning
:-----:|---------|--------
0x16 | flags, title_len, title, body | whole message in one write
0x10 | title | start a message (clears body)
0x11 | text | append to body (chunked writes for small MTU)
0x12 | flags | show the message
0x13 | - | dismiss, back to the clock screen
0x14 | uri_prefix, uri | NFC tap link (NDEF URI code, 0x04 = https://, max 63 bytes; 0xFF clears). Sent in one write, needs MTU > 65
0x15 | - | acknowledge alert

Flags: bit0 = full refresh (otherwise partial, a full refresh is forced every 10 messages),
bit1 = alert (red LED flash every 2 s until acknowledged). Text is printable ASCII only,
the web page transliterates accents. Set the time with the RxTx characteristic
(`0xDD` + 32 bit big-endian local time), the web page does this on connect.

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
