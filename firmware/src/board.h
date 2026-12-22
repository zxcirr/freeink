#ifndef __ZKC_BOARD_H__
#define __ZKC_BOARD_H__

#include "om_driver.h"

/*
 * ZKC21V / ZKC42V shared EPD connector (from InkTag board configs):
 *
 *   SCK   GPIO15  (SPI1_SCK)
 *   MOSI  GPIO21  (SPI1_DO)
 *   CS    GPIO22  (SPI1_CS)
 *   DC    GPIO20  (GPIO)
 *   RST   GPIO16  (GPIO)
 *   BUSY  GPIO3   (GPIO input)
 *   EN    GPIO7   (GPIO output, active high)
 *
 * The panel is write-only, so SPI1 is used in 3-wire mode.
 */

#define PAD_EPD_SCK     15
#define PAD_EPD_MOSI    21
#define PAD_EPD_CS      22
#define PAD_EPD_DC      20
#define PAD_EPD_RST     16
#define PAD_EPD_BUSY    3
#define PAD_EPD_EN      7

/* Dual-interface NFC tag (GT23NT081D / NTAG I2C, verified on ZKC42VM-NA &
 * ZKC21V-N): GPIO2 is active-low Field Detect (pulls low for ~120 ms when a
 * phone NFC field approaches, even with GPIO19 unpowered via RF harvesting).
 * GPIO0/GPIO1 are I2C shared with SWD and intentionally left untouched here;
 * Android auto-launch NDEF (freeink://tag?... + AAR com.freeink.app) is
 * written once over RF via the Android app or NFC Tools (see docs/ANDROID_APP.md). */
#define PAD_NFC_IRQ     2
#define PAD_NFC_EN      19

#define FREEINK_ANDROID_PKG     "com.freeink.app"
#define FREEINK_NFC_URI_SCHEME  "freeink://tag"

/* Auto-write this board's unique BLE address + Android AAR into the onboard
 * Type 2 NTAG I2C chip on standalone cold power-on (skipped if SWD attached).
 * Disabled by default: the I2C sync path can lock GPIO0/1 and prevent SWD
 * recovery. The Android app can provision/repair the NDEF after connecting. */
#ifndef NFC_AUTO_WRITE_NDEF
#define NFC_AUTO_WRITE_NDEF     0
#endif

/* NFC wake + timed BLE active window:
 *   1 = advertise for BLE_ACTIVE_WINDOW_MS after cold boot / NFC wake, then
 *       stop advertising and enter PM_STATUS_DEEP_SLEEP. On disconnect go
 *       straight back to sleep instead of starting another advertising
 *       window: reconnect requires an NFC tap (or a power cycle). This is
 *       the NFC-activated, low-power mode.
 *   0 = legacy always-on BLE advertising. */
#ifndef NFC_WAKE_ENABLE
#define NFC_WAKE_ENABLE 1
#endif

#ifndef BLE_ACTIVE_WINDOW_MS
#define BLE_ACTIVE_WINDOW_MS (30u * 1000u)
#endif

#ifndef BLE_CONN_IDLE_MS
#define BLE_CONN_IDLE_MS (300u * 1000u)
#endif

/* Panel power EN strategy:
 *   1 = EN stays on after first refresh (the behaviour that was verified
 *       working on both panels; costs a few uA..mA of panel standby).
 *   0 = EN is cut after every refresh and re-applied with 20 ms settling
 *       on next epd_init() (saves power, but if the panel loses its deep-
 *       sleep latch state the display can stop updating -- bench-test
 *       before using in the field). */
#ifndef EPD_EN_ALWAYS_ON
#define EPD_EN_ALWAYS_ON 1
#endif

/* RGB status LED, active low (ZKC21V only; BOARD_HAS_RGB_LED gates it).
 * LED_IDLE_BLINK: 1 = blue heartbeat blink while advertising (more visible,
 * costs ~1-2 mA average on 2.13"); 0 = LED fully dark until a central
 * connects / transfers / refreshes ("lit only during work", default). */
#define LED_IDLE_BLINK 0
#define PAD_LED_R       4
#define PAD_LED_G       18
#define PAD_LED_B       17

#if defined(BOARD_ZKC21V)
#define BLE_NAME        "ZKC21V"
#define EPD_WIDTH       128
#define EPD_HEIGHT      250
#define BOARD_HAS_RGB_LED 1
/* format 2: two 1bpp planes (black/white + red). */
#define EPD_DEFAULT_FORMAT 2
#elif defined(BOARD_ZKC42V)
#define BLE_NAME        "ZKC42V"
#define EPD_WIDTH       400
#define EPD_HEIGHT      300
/* No RGB LED fitted on the ZKC42V board (user-confirmed). */
#define BOARD_HAS_RGB_LED 0
/* Same wire format as the 2.1": two 1bpp planes (black/white + red). */
#define EPD_DEFAULT_FORMAT 2
#else
#error "Define BOARD_ZKC21V or BOARD_ZKC42V"
#endif

#ifndef BOARD_HAS_RGB_LED
#define BOARD_HAS_RGB_LED 0
#endif

#define NVDS_FLASH_BASE 0xF0000u

#define EPD_PLANE_BYTES (((EPD_WIDTH + 7) / 8) * EPD_HEIGHT)
#define EPD_IMAGE_BYTES (EPD_PLANE_BYTES * 2)

#ifdef EPD_DEBUG
extern volatile uint32_t s_spi_timeout;
extern uint16_t s_dbg_init_to;    /* busy-timeouts during epd_init (bitmask) */
extern uint16_t s_dbg_refresh_to; /* busy-timeouts during refresh */
extern uint32_t s_dbg_init_ms;    /* elapsed ms in epd_init */
extern uint32_t s_dbg_refresh_ms; /* elapsed ms in refresh */
#endif

void board_init(void);
void board_epd_spi_init(void);
void board_epd_power_sleep(void);
void board_epd_power_wake(void);
void board_nfc_wakeup_init(void (*on_wake)(void));
void board_nfc_clear_latch(void);
void board_epd_enable(int on);
void board_epd_reset(int high);
void board_epd_dc(int data);
int board_epd_busy(void);
void board_epd_write(const uint8_t *data, uint16_t len);

#endif
