#ifndef FREEINK_FW_UPDATE_H
#define FREEINK_FW_UPDATE_H

#include <stdbool.h>
#include <stdint.h>

/* All writable firmware regions lie within the original recovery/App images. */
#define FW_FLASH_BASE 0x00400000
#define FW_BOOT_ADDRESS 0x00404000
#define FW_APP_ADDRESS 0x00434000
#define FW_META_ADDRESS 0x00476000
#define FW_REQUEST_ADDRESS 0x00477000
#define FW_END_ADDRESS 0x00478000
#define FW_APP_MAX_SIZE (FW_META_ADDRESS - FW_APP_ADDRESS)
#define FW_SECTOR_SIZE 4096u
#define FW_IDENTITY_OFFSET 0x100

#define FW_VERSION_NAME "0.2.3"
#define FW_VERSION_CODE 203
#define FW_BOOT_PROTOCOL 1
#define FW_REBOOT_DELAY_MS 6000u
#define FW_IDENTITY_MAGIC 0x50504146
#define FW_RECORD_MAGIC 0x4B4E4946

#if defined(BOARD_ZKC21V)
#define FW_BOARD_ID 21
#elif defined(BOARD_ZKC42V)
#define FW_BOARD_ID 42
#else
#error "Select a FreeInk board"
#endif

#define CMD_FW_INFO     0x10
#define CMD_ENTER_BOOT  0x11
#define CMD_DFU_BEGIN   0x12
#define CMD_DFU_DATA    0x13
#define CMD_DFU_END     0x14
#define CMD_DFU_ABORT   0x15
#define CMD_DFU_BEGIN_FAST 0x16
#define CMD_DFU_FLUSH      0x17

#define STATUS_OK       0x00
#define STATUS_INVALID  0x01
#define STATUS_BUSY     0x02
#define STATUS_CRC      0x03
#define STATUS_SIZE     0x04
#define STATUS_STATE    0x05
#define STATUS_FLASH    0x06

#define FW_MODE_APP     0
#define FW_MODE_BOOT    1
#define FW_FLAG_IMAGE_VALID  0x01
#define FW_FLAG_TRANSFER    0x02
#define FW_FLAG_BOOTABLE    0x04
#define FW_FLAG_FAST_DFU    0x08
#define FW_INFO_SIZE    14

#define FREEINK_SERVICE_UUID_BYTES \
    { 0x9E, 0xCA, 0xDC, 0x24, 0x0E, 0xE5, 0xA9, 0xE0, \
      0x93, 0xF3, 0xA3, 0xB5, 0x01, 0x00, 0x40, 0x6E }
#define FREEINK_CMD_UUID_BYTES \
    { 0x9E, 0xCA, 0xDC, 0x24, 0x0E, 0xE5, 0xA9, 0xE0, \
      0x93, 0xF3, 0xA3, 0xB5, 0x02, 0x00, 0x40, 0x6E }
#define FREEINK_DATA_UUID_BYTES \
    { 0x9E, 0xCA, 0xDC, 0x24, 0x0E, 0xE5, 0xA9, 0xE0, \
      0x93, 0xF3, 0xA3, 0xB5, 0x03, 0x00, 0x40, 0x6E }

typedef struct {
    uint32_t magic;
    uint32_t board_id;
    uint32_t version;
    uint32_t size;
    uint32_t crc32;
    uint32_t record_crc32;
    uint32_t attempted;
    uint32_t confirmed;
} fw_record_t;

typedef struct {
    uint32_t magic;
    uint32_t board_id;
    uint32_t version;
} fw_identity_t;

static inline uint32_t fw_read_u32(const uint8_t *p)
{
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) |
           ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

static inline void fw_write_u32(uint8_t *p, uint32_t n)
{
    p[0] = n;
    p[1] = n >> 8;
    p[2] = n >> 16;
    p[3] = n >> 24;
}

uint32_t fw_crc32(const void *data, uint32_t length);
bool fw_flash_erase(uint32_t address);
bool fw_flash_matches(uint32_t address, const void *data, uint32_t length);
bool fw_flash_write(uint32_t address, const void *data, uint32_t length);
bool fw_image_size_valid(uint32_t size);
bool fw_record_load(fw_record_t *record);
bool fw_image_verify(const fw_record_t *record);
bool fw_record_commit(const fw_record_t *record);
bool fw_record_bootable(const fw_record_t *record);
bool fw_mark_attempted(void);
bool fw_trial_pending(void);
bool fw_confirm_running(void);
bool fw_boot_requested(void);
bool fw_request_boot(void);
bool fw_clear_boot_request(void);
void fw_info(uint8_t out[FW_INFO_SIZE], uint8_t mode, uint8_t flags,
             uint32_t version, uint16_t max_chunk);

/* Bluetooth addresses are in little-endian controller order. */
void fw_ble_identity(uint8_t address[6], char name[12]);

#endif
