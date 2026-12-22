#include <string.h>
#include "om.h"
#include "om_driver.h"
#include "board.h"
#include "nfc_ndef.h"

#define NFC_I2C_ADDR    0x55u
#define NFC_BLOCK_SIZE  16u
#define NFC_MAX_BLOCKS  8u   /* blocks 1..8 = 128 B user EEPROM (never touch block 0) */

#if NFC_WAKE_ENABLE && NFC_AUTO_WRITE_NDEF
volatile uint32_t g_nfc_diag[8];
#endif

static const pin_config_t nfc_i2c_pins[] = {
    {0, {PINMUX_PAD0_I2C0_SCK_CFG}, PMU_PIN_MODE_OD_PU, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {1, {PINMUX_PAD1_I2C0_SDA_CFG}, PMU_PIN_MODE_OD_PU, PMU_PIN_DRIVER_CURRENT_NORMAL},
};

static const pin_config_t swd_restore_pins[] = {
    {0, {PINMUX_JTAG_MODE_CFG}, PMU_PIN_MODE_PU, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {1, {PINMUX_JTAG_MODE_CFG}, PMU_PIN_MODE_PU, PMU_PIN_DRIVER_CURRENT_NORMAL},
};

static char hex_ch(uint8_t v)
{
    v &= 0x0Fu;
    return (char)(v < 10 ? ('0' + v) : ('A' + (v - 10)));
}

static uint16_t append_str(uint8_t *dst, uint16_t pos, uint16_t cap, const char *s)
{
    while (*s && pos < cap)
        dst[pos++] = (uint8_t)*s++;
    return pos;
}

static uint16_t append_u16(uint8_t *dst, uint16_t pos, uint16_t cap, uint16_t v)
{
    char tmp[6];
    int n = 0;
    do {
        tmp[n++] = (char)('0' + (v % 10));
        v /= 10;
    } while (v && n < 5);
    while (n-- > 0 && pos < cap)
        dst[pos++] = (uint8_t)tmp[n];
    return pos;
}

/* Build Type 2 NDEF TLV:
 *   Record 1 (URI): freeink://tag?v=1&addr=XX:XX:XX:XX:XX:XX&name=...&w=...&h=...
 *   Record 2 (AAR): android.com:pkg -> com.freeink.app
 * Returns total padded length (multiple of 16, <= NFC_MAX_BLOCKS * 16), or 0 on overflow. */
static uint16_t build_ndef_tlv(uint8_t *out, uint16_t cap,
                               const uint8_t addr[6], const char *name,
                               uint16_t width, uint16_t height)
{
    uint8_t uri[96];
    uint16_t u = 0;
    u = append_str(uri, u, sizeof(uri), FREEINK_NFC_URI_SCHEME "?v=1&addr=");
    for (int i = 5; i >= 0; i--) {
        if (u + 3 > sizeof(uri))
            return 0;
        uri[u++] = (uint8_t)hex_ch(addr[i] >> 4);
        uri[u++] = (uint8_t)hex_ch(addr[i]);
        if (i > 0)
            uri[u++] = ':';
    }
    u = append_str(uri, u, sizeof(uri), "&name=");
    u = append_str(uri, u, sizeof(uri), name);
    u = append_str(uri, u, sizeof(uri), "&w=");
    u = append_u16(uri, u, sizeof(uri), width);
    u = append_str(uri, u, sizeof(uri), "&h=");
    u = append_u16(uri, u, sizeof(uri), height);

    static const char aar_type[] = "android.com:pkg";
    static const char aar_pkg[]  = FREEINK_ANDROID_PKG;
    uint16_t rec1_len = 3 + 1 + 1 + u;
    uint16_t rec2_len = 3 + (sizeof(aar_type) - 1) + (sizeof(aar_pkg) - 1);
    uint16_t msg_len  = rec1_len + rec2_len;
    uint16_t tlv_len  = 2 + msg_len + 1; /* 0x03, len, msg..., 0xFE */
    uint16_t padded   = (uint16_t)((tlv_len + NFC_BLOCK_SIZE - 1u) & ~(NFC_BLOCK_SIZE - 1u));

    if (msg_len >= 0xFFu || padded > cap)
        return 0;

    memset(out, 0, padded);
    uint16_t p = 0;
    out[p++] = 0x03;
    out[p++] = (uint8_t)msg_len;

    /* Record 1: Well-Known URI (MB=1, ME=0, SR=1, TNF=1 -> 0x91) */
    out[p++] = 0x91;
    out[p++] = 0x01;
    out[p++] = (uint8_t)(1u + u);
    out[p++] = 'U';
    out[p++] = 0x00; /* no URI abbreviation prefix */
    memcpy(&out[p], uri, u);
    p += u;

    /* Record 2: Android Application Record (MB=0, ME=1, SR=1, TNF=4 -> 0x54) */
    out[p++] = 0x54;
    out[p++] = (uint8_t)(sizeof(aar_type) - 1);
    out[p++] = (uint8_t)(sizeof(aar_pkg) - 1);
    memcpy(&out[p], aar_type, sizeof(aar_type) - 1);
    p += sizeof(aar_type) - 1;
    memcpy(&out[p], aar_pkg, sizeof(aar_pkg) - 1);
    p += sizeof(aar_pkg) - 1;

    out[p++] = 0xFE; /* Terminator TLV */
    return padded;
}

static int nfc_read_block(uint8_t blk, uint8_t out[NFC_BLOCK_SIZE])
{
    return drv_i2c_master_read(OM_I2C0, NFC_I2C_ADDR, &blk, 1,
                               out, NFC_BLOCK_SIZE, 20) == OM_ERROR_OK;
}

static int nfc_write_block(uint8_t blk, const uint8_t data[NFC_BLOCK_SIZE])
{
    uint8_t tx[1 + NFC_BLOCK_SIZE];
    if (blk == 0)
        return 0; /* Never touch Block 0 (UID, static lock bytes, CC) */
    tx[0] = blk;
    memcpy(&tx[1], data, NFC_BLOCK_SIZE);
    if (drv_i2c_master_write(OM_I2C0, NFC_I2C_ADDR, tx, sizeof(tx), 20) != OM_ERROR_OK)
        return 0;
    DRV_DELAY_MS(10); /* EEPROM write cycle */
    return 1;
}

void nfc_ndef_sync_on_boot(const uint8_t ble_addr[6], const char *ble_name,
                           uint16_t width, uint16_t height)
{
#if NFC_WAKE_ENABLE && NFC_AUTO_WRITE_NDEF
    g_nfc_diag[0] = 0x4E464331u;
    g_nfc_diag[1] = drv_pmu_reboot_reason();
    g_nfc_diag[2] = CoreDebug->DHCSR;
    g_nfc_diag[3] = 0;
    g_nfc_diag[4] = 0;
    g_nfc_diag[5] = 0;
    g_nfc_diag[6] = 0;
    g_nfc_diag[7] = 0;

    /* 1. Never hijack SWD pins (GPIO0/GPIO1) when a debugger is attached. */
    if (CoreDebug->DHCSR & CoreDebug_DHCSR_C_DEBUGEN_Msk)
        return;

    /* 2. Skip on NFC-wakeup reboot: the phone RF reader is active right now
       and the EEPROM was already provisioned on cold power-on. */
    if (drv_pmu_reboot_reason() == PMU_REBOOT_FROM_ULTRA_DEEP_SLEEP)
        return;

    uint8_t expected[NFC_MAX_BLOCKS * NFC_BLOCK_SIZE];
    uint16_t total = build_ndef_tlv(expected, sizeof(expected),
                                    ble_addr, ble_name, width, height);
    if (!total)
        return;
    uint8_t nblocks = (uint8_t)(total / NFC_BLOCK_SIZE);
    g_nfc_diag[3] = total;

    /* Power up NFC VCC (GPIO19) and temporarily mux GPIO0/1 to I2C0. */
    drv_gpio_write(OM_GPIO0, GPIO_MASK(PAD_NFC_EN), GPIO_LEVEL_HIGH);
    DRV_DELAY_MS(10);

    i2c_config_t icfg = {
        .mode  = I2C_MODE_MASTER,
        .speed = I2C_SPEED_100K,
    };
    drv_pin_init(nfc_i2c_pins, sizeof(nfc_i2c_pins) / sizeof(nfc_i2c_pins[0]));
    drv_i2c_init(OM_I2C0, &icfg);

    /* Verify Block 0 has a valid NFC Forum Type 2 CC header (0xE1) and
       sufficient memory (>= 144 bytes, CC byte[2] >= 0x12). */
    uint8_t blk0[NFC_BLOCK_SIZE];
    if (nfc_read_block(0, blk0) && blk0[12] == 0xE1 && blk0[14] >= 0x12) {
        g_nfc_diag[4] = 0x100u | blk0[12];
        g_nfc_diag[5] = blk0[14];
        uint8_t cur[NFC_BLOCK_SIZE];
        for (uint8_t b = 1; b <= nblocks; b++) {
            const uint8_t *want = &expected[(b - 1u) * NFC_BLOCK_SIZE];
            if (!nfc_read_block(b, cur)) {
                g_nfc_diag[6]++;
                break;
            }
            if (memcmp(cur, want, NFC_BLOCK_SIZE) != 0) {
                if (!nfc_write_block(b, want)) {
                    g_nfc_diag[7]++;
                    break;
                }
                g_nfc_diag[6] += 0x10000u;
            }
        }
    }
    g_nfc_diag[2] = CoreDebug->DHCSR;

    /* Always restore SWD pins and cut NFC VCC immediately. */
    DRV_RCC_CLOCK_ENABLE(RCC_CLK_I2C0, 0U);
    drv_pin_init(swd_restore_pins, sizeof(swd_restore_pins) / sizeof(swd_restore_pins[0]));
    drv_gpio_write(OM_GPIO0, GPIO_MASK(PAD_NFC_EN), GPIO_LEVEL_LOW);
#else
    (void)ble_addr;
    (void)ble_name;
    (void)width;
    (void)height;
#endif
}
