// FM11NC08I NFC front end, used as an NFC Forum Type 4 Tag.
//
// The FM11NC08I only handles ISO14443-3/-4 framing (anticollision, RATS).
// Every I-block the phone sends lands in a 32 byte FIFO and raises IRQ_N; the
// MCU has to answer it. This file implements the small APDU subset a phone
// uses to read and write an NDEF message:
//   SELECT (NDEF application D2760000850101, files E103 / E104)
//   READ BINARY, UPDATE BINARY
//
// What the phone gets on a tap (read):
//   [URI record: the controller web page + "#ESL_XXXXXX"] (if configured)
//   [Text record: "ESL_XXXXXX"]  -> lets the page pick the right BLE device
// What happens when the phone writes an NDEF message:
//   Text record -> shown on the display as a pager message
//   URI record  -> stored in flash as the new tap URL
//
// I2C access: one 16 bit big endian address space, [0xAE][addrH][addrL][data..]
//   0x0000-0x03FF EEPROM, 0xFFF0-0xFFFF registers.
// CSN (active low) powers the contact side of the chip; RF works without it.

#include <stdint.h>
#include "tl_common.h"
#include "drivers.h"
#include "stack/ble/ble.h"
#include "nfc.h"
#include "main.h"
#include "flash.h"
#include "pager.h"
#include "time.h"

#define FM_I2C_ID 0xAE

#define FM_REG_FIFO 0xFFF0
#define FM_REG_FIFO_FLUSH 0xFFF1
#define FM_REG_FIFO_WORDCNT 0xFFF2
#define FM_REG_RF_TXEN 0xFFF4
#define FM_REG_MAIN_IRQ 0xFFF7
#define FM_REG_FIFO_IRQ 0xFFF8
#define FM_REG_AUX_IRQ 0xFFF9

#define FM_EEPROM_TB_CONTROL 0x03B5 // ATS TB byte, Hanshow ships 0xA0
#define FM_TB_CONTROL_VALUE 0xA0

#define MAIN_IRQ_AUX (1 << 0)
#define MAIN_IRQ_FIFO (1 << 1)
#define MAIN_IRQ_RX_DONE (1 << 4)
#define MAIN_IRQ_ACTIVE (1 << 6)
#define MAIN_IRQ_RF_ON (1 << 7)

#define FIFO_SIZE 32
// Keep every frame inside the 32 byte FIFO:
//  response: PCB + CID + data + SW1 SW2            <= 32  -> MLe 27
//  command : PCB + CID + 5 hdr + data + 2 CRC      <= 32  -> MLc 20 (margin)
#define T4T_MLE 27
#define T4T_MLC 20

#define NDEF_FILE_SIZE 192 // 2 byte NLEN + NDEF message

#define PCB_BLOCK_MASK 0xC0
#define PCB_I_BLOCK 0x00
#define PCB_R_BLOCK 0x80
#define PCB_S_BLOCK 0xC0
#define PCB_CID 0x08
#define PCB_CHAINING 0x10
#define S_DESELECT 0xC2

// If IRQ_N stays low without any event, stop using it as a wakeup source for a
// while so a confused chip cannot keep the MCU awake and drain the battery.
#define NFC_IDLE_SPIN_LIMIT 50
#define NFC_WAKEUP_BACKOFF_S 30

typedef enum
{
    FILE_NONE = 0,
    FILE_CC,
    FILE_NDEF,
} t4t_file_t;

static const uint8_t ndef_app_aid[] = {0xD2, 0x76, 0x00, 0x00, 0x85, 0x01, 0x01};

static const uint8_t cc_file[15] = {
    0x00, 0x0F,         // CCLEN
    0x20,               // mapping version 2.0
    0x00, T4T_MLE,      // MLe
    0x00, T4T_MLC,      // MLc
    0x04, 0x06,         // NDEF file control TLV
    0xE1, 0x04,         //   file id
    (NDEF_FILE_SIZE >> 8), (NDEF_FILE_SIZE & 0xFF), // max file size
    0x00,               //   read access: granted
    0x00,               //   write access: granted
};

RAM static uint8_t ndef_file[NDEF_FILE_SIZE];
RAM static uint8_t app_selected;
RAM static uint8_t selected_file;
RAM static uint8_t last_resp[FIFO_SIZE]; // for R(NAK) retransmission
RAM static uint8_t last_resp_len;
RAM static uint8_t ndef_written;     // phone wrote a complete message
RAM static uint8_t uri_save_pending; // flash write deferred to the main loop
RAM static uint8_t field_seen;
RAM static uint8_t idle_spins;
RAM static uint32_t wakeup_backoff_until;
RAM static uint8_t wakeup_backoff;

extern uint8_t ble_name[]; // {len, 0x09, 'E','S','L','_',...}
extern settings_struct settings;

// ---------------------------------------------------------------------------
// Low level
// ---------------------------------------------------------------------------

static void fm_select(void)
{
    gpio_write(NFC_CS, 0);
    sleep_us(100);
}

static void fm_release(void)
{
    gpio_write(NFC_CS, 1);
}

static uint8_t fm_read_reg(uint16_t addr)
{
    uint8_t v = 0;
    i2c_set_id(FM_I2C_ID);
    i2c_read_series(addr, 2, &v, 1);
    return v;
}

static void fm_write(uint16_t addr, const uint8_t *data, int len)
{
    i2c_set_id(FM_I2C_ID);
    i2c_write_series(addr, 2, (uint8_t *)data, len);
}

static void fm_write_reg(uint16_t addr, uint8_t v)
{
    fm_write(addr, &v, 1);
}

static void fm_send(const uint8_t *data, uint8_t len)
{
    if (len > FIFO_SIZE)
        len = FIFO_SIZE;
    memcpy(last_resp, data, len);
    last_resp_len = len;
    fm_write(FM_REG_FIFO, data, len);
    fm_write_reg(FM_REG_RF_TXEN, 0x55); // start transmission, chip appends CRC
}

// ---------------------------------------------------------------------------
// NDEF file content
// ---------------------------------------------------------------------------

static int ndef_put_record(uint8_t *p, int room, uint8_t header, char type, const uint8_t *pre, int pre_len, const uint8_t *payload, int len)
{
    int payload_len = pre_len + len;
    if (payload_len > 255 || 4 + payload_len > room)
        return 0;
    p[0] = header | 0x10 | 0x01; // SR, TNF well-known (MB/ME bits passed in header)
    p[1] = 1;                    // type length
    p[2] = payload_len;
    p[3] = type;
    memcpy(p + 4, pre, pre_len);
    memcpy(p + 4 + pre_len, payload, len);
    return 4 + payload_len;
}

// Build the NDEF the phone reads on a tap from the current settings.
static void ndef_build(void)
{
    const uint8_t *name = &ble_name[2];
    int name_len = ble_name[0] - 1;
    uint8_t *msg = ndef_file + 2;
    int room = NDEF_FILE_SIZE - 2;
    int n = 0;

    if (settings.nfc_uri_prefix != 0xFF && settings.nfc_uri[0])
    {
        // URI record: <url>#ESL_XXXXXX so the page knows which pager was tapped
        uint8_t uri[NFC_URI_MAX + 1 + 12];
        int ulen = strlen(settings.nfc_uri);
        memcpy(uri, settings.nfc_uri, ulen);
        if (!memchr(uri, '#', ulen))
        {
            uri[ulen++] = '#';
            memcpy(uri + ulen, name, name_len);
            ulen += name_len;
        }
        n += ndef_put_record(msg + n, room - n, 0x80 /*MB*/, 'U', &settings.nfc_uri_prefix, 1, uri, ulen);
    }
    static const uint8_t text_hdr[] = {0x02, 'e', 'n'}; // UTF-8, language "en"
    n += ndef_put_record(msg + n, room - n, (n ? 0x00 : 0x80) | 0x40 /*ME*/, 'T', text_hdr, sizeof(text_hdr), name, name_len);

    ndef_file[0] = n >> 8;
    ndef_file[1] = n & 0xFF;
}

// The phone finished writing a message: act on its first record.
static void ndef_parse_written(void)
{
    int nlen = (ndef_file[0] << 8) | ndef_file[1];
    uint8_t *p = ndef_file + 2;
    if (nlen < 3 || nlen > NDEF_FILE_SIZE - 2)
        return;

    uint8_t hdr = p[0];
    uint8_t type_len = p[1];
    int i = 2;
    uint32_t payload_len;
    if (hdr & 0x10) // short record
        payload_len = p[i++];
    else
    {
        if (nlen < 6)
            return;
        payload_len = ((uint32_t)p[i] << 24) | ((uint32_t)p[i + 1] << 16) | (p[i + 2] << 8) | p[i + 3];
        i += 4;
    }
    uint8_t id_len = (hdr & 0x08) ? p[i++] : 0;
    const uint8_t *type = p + i;
    i += type_len + id_len;
    const uint8_t *payload = p + i;
    if (i + payload_len > (uint32_t)nlen || (hdr & 0x07) != 0x01 || type_len != 1)
        return;

    if (type[0] == 'T' && payload_len >= 1)
    {
        int lang_len = payload[0] & 0x3F;
        if (1 + lang_len > (int)payload_len)
            return;
        static const uint8_t title[] = "NFC";
        pager_set_message(title, 3, payload + 1 + lang_len, payload_len - 1 - lang_len, PAGER_FLAG_ALERT);
    }
    else if (type[0] == 'U' && payload_len >= 2 && payload_len - 1 <= NFC_URI_MAX)
    {
        nfc_set_uri(payload[0], payload + 1, payload_len - 1);
    }
}

// ---------------------------------------------------------------------------
// APDU handling
// ---------------------------------------------------------------------------

// resp points at the first APDU response byte, hdr bytes (PCB/CID) precede it
static uint8_t apdu_status(uint8_t *resp, uint16_t sw)
{
    resp[0] = sw >> 8;
    resp[1] = sw & 0xFF;
    return 2;
}

static uint8_t apdu_process(const uint8_t *apdu, int len, uint8_t *resp)
{
    if (len < 4)
        return apdu_status(resp, 0x6700);
    uint8_t ins = apdu[1], p1 = apdu[2], p2 = apdu[3];
    uint8_t lc = (len > 4) ? apdu[4] : 0;

    switch (ins)
    {
    case 0xA4: // SELECT
        if (len < 5 || len < 5 + lc)
            return apdu_status(resp, 0x6700);
        if (p1 == 0x04) // by AID
        {
            if (lc == sizeof(ndef_app_aid) && !memcmp(apdu + 5, ndef_app_aid, lc))
            {
                app_selected = 1;
                selected_file = FILE_NONE;
                return apdu_status(resp, 0x9000);
            }
            app_selected = 0;
            return apdu_status(resp, 0x6A82);
        }
        if (p1 == 0x00 && lc == 2 && app_selected)
        {
            uint16_t fid = (apdu[5] << 8) | apdu[6];
            if (fid == 0xE103)
                selected_file = FILE_CC;
            else if (fid == 0xE104)
                selected_file = FILE_NDEF;
            else
                return apdu_status(resp, 0x6A82);
            return apdu_status(resp, 0x9000);
        }
        return apdu_status(resp, 0x6A82);

    case 0xB0: // READ BINARY
    {
        const uint8_t *file;
        int size;
        if (selected_file == FILE_CC)
        {
            file = cc_file;
            size = sizeof(cc_file);
        }
        else if (selected_file == FILE_NDEF)
        {
            file = ndef_file;
            size = NDEF_FILE_SIZE;
        }
        else
            return apdu_status(resp, 0x6986);
        int offset = (p1 << 8) | p2;
        int le = (len > 4) ? apdu[4] : 0;
        if (le == 0 || le > T4T_MLE)
            le = T4T_MLE;
        if (offset >= size)
            return apdu_status(resp, 0x6B00);
        if (offset + le > size)
            le = size - offset;
        memcpy(resp, file + offset, le);
        return le + apdu_status(resp + le, 0x9000);
    }

    case 0xD6: // UPDATE BINARY
    {
        if (selected_file != FILE_NDEF)
            return apdu_status(resp, 0x6986);
        if (len < 5 + lc)
            return apdu_status(resp, 0x6700);
        int offset = (p1 << 8) | p2;
        if (offset + lc > NDEF_FILE_SIZE)
            return apdu_status(resp, 0x6A84);
        memcpy(ndef_file + offset, apdu + 5, lc);
        // NFC Forum write procedure: NLEN=0, data, then NLEN. A write that
        // touches NLEN and leaves it non-zero completes the message.
        if (offset < 2 && (ndef_file[0] | ndef_file[1]))
            ndef_written = 1;
        return apdu_status(resp, 0x9000);
    }

    default:
        return apdu_status(resp, 0x6D00);
    }
}

static void frame_process(const uint8_t *frame, int len)
{
    uint8_t resp[FIFO_SIZE];
    uint8_t pcb = frame[0];
    int hdr = (pcb & PCB_CID) ? 2 : 1;
    if (len < hdr)
        return;

    switch (pcb & PCB_BLOCK_MASK)
    {
    case PCB_S_BLOCK:
        if ((pcb & 0xF7) == S_DESELECT) // answer DESELECT with the same block
        {
            memcpy(resp, frame, hdr);
            fm_send(resp, hdr);
            app_selected = 0;
            selected_file = FILE_NONE;
        }
        return;

    case PCB_R_BLOCK:
        // We never chain our responses, so any R-block means "repeat".
        if (last_resp_len)
        {
            fm_write(FM_REG_FIFO, last_resp, last_resp_len);
            fm_write_reg(FM_REG_RF_TXEN, 0x55);
        }
        return;

    case PCB_I_BLOCK:
        if (pcb & PCB_CHAINING) // we advertise MLc so chaining should not happen
        {
            resp[0] = 0xA2 | (pcb & 0x01) | (pcb & PCB_CID); // R(ACK)
            if (hdr == 2)
                resp[1] = frame[1];
            fm_send(resp, hdr);
            return;
        }
        memcpy(resp, frame, hdr); // echo PCB (block number) and CID
        uint8_t n = apdu_process(frame + hdr, len - hdr, resp + hdr);
        fm_send(resp, hdr + n);
        return;
    }
}

// ---------------------------------------------------------------------------
// Public
// ---------------------------------------------------------------------------

static void nfc_gpio_init(void)
{
    gpio_write(NFC_CS, 1);
    gpio_set_func(NFC_CS, AS_GPIO);
    gpio_set_output_en(NFC_CS, 1);
    gpio_set_input_en(NFC_CS, 0);
    gpio_setup_up_down_resistor(NFC_CS, PM_PIN_PULLUP_10K);

    gpio_set_func(NFC_IRQ, AS_GPIO);
    gpio_set_output_en(NFC_IRQ, 0);
    gpio_set_input_en(NFC_IRQ, 1);
    gpio_setup_up_down_resistor(NFC_IRQ, PM_PIN_PULLUP_10K);
}

void init_nfc(void)
{
    nfc_gpio_init();

    fm_select();
    // Only touch the EEPROM config byte if it differs (EEPROM wear, 10ms write)
    if (fm_read_reg(FM_EEPROM_TB_CONTROL) != FM_TB_CONTROL_VALUE)
    {
        fm_write_reg(FM_EEPROM_TB_CONTROL, FM_TB_CONTROL_VALUE);
        sleep_us(10000);
    }
    fm_write_reg(FM_REG_FIFO_FLUSH, 0xFF);
    fm_release();

    ndef_build();
    cpu_set_gpio_wakeup(NFC_IRQ, 0, 1); // a phone field pulls IRQ_N low
}

void init_nfc_deep(void)
{
    nfc_gpio_init();
}

void nfc_set_uri(uint8_t prefix, const uint8_t *uri, int len)
{
    if (len > NFC_URI_MAX)
        len = NFC_URI_MAX;
    settings.nfc_uri_prefix = prefix;
    memcpy(settings.nfc_uri, uri, len);
    settings.nfc_uri[len] = 0;
    uri_save_pending = 1; // flash erase takes too long to do mid-transaction
    ndef_build();
}

uint8_t nfc_take_field_event(void)
{
    uint8_t f = field_seen;
    field_seen = 0;
    return f;
}

uint8_t nfc_wakeup_allowed(void)
{
    if (wakeup_backoff && (get_time() - wakeup_backoff_until) < 0x80000000)
        wakeup_backoff = 0;
    return !wakeup_backoff;
}

void nfc_handler(void)
{
    if (uri_save_pending)
    {
        uri_save_pending = 0;
        save_settings_to_flash();
    }

    if (gpio_read(NFC_IRQ))
    {
        idle_spins = 0;
        return;
    }

    uint8_t frame[FIFO_SIZE];
    fm_select();
    uint8_t irq = fm_read_reg(FM_REG_MAIN_IRQ); // read clears
    if (irq & MAIN_IRQ_FIFO)
        fm_read_reg(FM_REG_FIFO_IRQ);
    if (irq & MAIN_IRQ_AUX)
        fm_read_reg(FM_REG_AUX_IRQ);

    if (irq & (MAIN_IRQ_RF_ON | MAIN_IRQ_ACTIVE))
        field_seen = 1;
    if (irq & MAIN_IRQ_RF_ON) // new tap: serve the tap URL again, even if the
    {                         // previous phone overwrote the file with a text
        ndef_build();
        app_selected = 0;
        selected_file = FILE_NONE;
        last_resp_len = 0;
    }

    if (irq & MAIN_IRQ_RX_DONE)
    {
        uint8_t count = fm_read_reg(FM_REG_FIFO_WORDCNT) & 0x3F;
        if (count > 2 && count <= FIFO_SIZE)
        {
            i2c_set_id(FM_I2C_ID);
            i2c_read_series(FM_REG_FIFO, 2, frame, count);
            frame_process(frame, count - 2); // FIFO holds the 2 RF CRC bytes too
        }
        else
        {
            fm_write_reg(FM_REG_FIFO_FLUSH, 0xFF);
        }
    }
    fm_release();

    if (ndef_written)
    {
        ndef_written = 0;
        ndef_parse_written();
    }

    if (irq)
        idle_spins = 0;
    else if (++idle_spins >= NFC_IDLE_SPIN_LIMIT)
    {
        idle_spins = 0;
        wakeup_backoff = 1;
        wakeup_backoff_until = get_time() + NFC_WAKEUP_BACKOFF_S;
    }
}
