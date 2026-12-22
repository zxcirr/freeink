#ifndef __NFC_NDEF_H__
#define __NFC_NDEF_H__

#include <stdint.h>

/* Auto-provision this board's unique BLE launch NDEF (URI + Android AAR) into
 * the onboard Type 2 NTAG I2C chip (GT23NT081D / NT3H at 0x55) on cold boot.
 * Safe no-op when an SWD debugger is attached (C_DEBUGEN == 1) or when the
 * chip already holds the exact matching NDEF payload. */
void nfc_ndef_sync_on_boot(const uint8_t ble_addr[6], const char *ble_name,
                           uint16_t width, uint16_t height);

#endif
