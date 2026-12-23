#include <stddef.h>
#include <string.h>
#include "om_driver.h"
#include "board.h"
#include "fw_update.h"

static uint32_t crc_update(uint32_t crc, const uint8_t *data, uint32_t length)
{
    while (length--) {
        crc ^= *data++;
        for (int i = 0; i < 8; i++)
            crc = (crc >> 1) ^ (0xEDB88320u & (0u - (crc & 1u)));
    }
    return crc;
}

uint32_t fw_crc32(const void *data, uint32_t length)
{
    return ~crc_update(UINT32_MAX, data, length);
}

static bool flash_range_valid(uint32_t address, uint32_t length)
{
    return address >= FW_APP_ADDRESS && address < FW_END_ADDRESS &&
           length != 0 && length <= FW_END_ADDRESS - address &&
           ((address | length) & 3u) == 0 &&
           drv_sfs_located() == DRV_SFS_IFLASH &&
           drv_sfs_capacity() >= FW_END_ADDRESS - FW_FLASH_BASE;
}

static void flash_read(uint32_t address, void *data, uint32_t length)
{
    /* The ROM Flash read path also uses the XIP controller. A radio IRQ
       during DMA readback can fetch invalid instructions or vectors. */
    OM_CRITICAL_BEGIN();
    drv_sfs_read(address - FW_FLASH_BASE, data, length);
    OM_CRITICAL_END();
}

bool fw_flash_erase(uint32_t address)
{
    if ((address & (FW_SECTOR_SIZE - 1)) != 0 ||
        !flash_range_valid(address, FW_SECTOR_SIZE))
        return false;

    /* Radio IRQs must not fetch vectors or XIP code while the Flash is busy.
       Keep the caller's IRQ state disabled until the SDK erase completes. */
    OM_CRITICAL_BEGIN();
    drv_sfs_erase(address - FW_FLASH_BASE, FW_SECTOR_SIZE);
    OM_CRITICAL_END();
    uint32_t buffer[64];
    for (uint32_t offset = 0; offset < FW_SECTOR_SIZE; offset += sizeof(buffer)) {
        flash_read(address + offset, buffer, sizeof(buffer));
        for (unsigned i = 0; i < sizeof(buffer) / sizeof(buffer[0]); i++) {
            if (buffer[i] != UINT32_MAX)
                return false;
        }
    }
    return true;
}

bool fw_flash_matches(uint32_t address, const void *data, uint32_t length)
{
    if (!flash_range_valid(address, length))
        return false;
    const uint8_t *expected = data;
    uint32_t buffer[64];
    while (length) {
        uint32_t n = length < sizeof(buffer) ? length : sizeof(buffer);
        flash_read(address, buffer, n);
        if (memcmp(buffer, expected, n) != 0)
            return false;
        address += n;
        expected += n;
        length -= n;
    }
    return true;
}

bool fw_flash_write(uint32_t address, const void *data, uint32_t length)
{
    if (!flash_range_valid(address, length) || ((uintptr_t)data & 3u))
        return false;
    OM_CRITICAL_BEGIN();
    drv_sfs_write(address - FW_FLASH_BASE, data, length);
    OM_CRITICAL_END();
    return fw_flash_matches(address, data, length);
}

bool fw_image_size_valid(uint32_t size)
{
    return size >= FW_IDENTITY_OFFSET + sizeof(fw_identity_t) &&
           size <= FW_APP_MAX_SIZE && (size & 3u) == 0;
}

static bool record_fields_valid(const fw_record_t *record)
{
    return record->board_id == FW_BOARD_ID && record->version != 0 &&
           fw_image_size_valid(record->size);
}

static uint32_t record_crc(const fw_record_t *record)
{
    return fw_crc32(&record->board_id,
                    offsetof(fw_record_t, record_crc32) - offsetof(fw_record_t, board_id));
}

bool fw_record_load(fw_record_t *record)
{
    if (!flash_range_valid(FW_META_ADDRESS, sizeof(*record)))
        return false;
    flash_read(FW_META_ADDRESS, record, sizeof(*record));
    return record->magic == FW_RECORD_MAGIC && record_fields_valid(record) &&
           record->record_crc32 == record_crc(record);
}

bool fw_image_verify(const fw_record_t *record)
{
    if (!record_fields_valid(record) ||
        !flash_range_valid(FW_APP_ADDRESS, record->size))
        return false;

    uint32_t vectors[10];
    fw_identity_t identity;
    flash_read(FW_APP_ADDRESS, vectors, sizeof(vectors));
    flash_read(FW_APP_ADDRESS + FW_IDENTITY_OFFSET, &identity, sizeof(identity));
    /* SDK SRAM length is 0x13EA0. The reset address must retain its Thumb bit. */
    if (vectors[0] <= 0x20000000u || vectors[0] > 0x20013EA0u ||
        (vectors[0] & 7u) || !(vectors[1] & 1u) ||
        (vectors[1] & ~1u) < FW_APP_ADDRESS ||
        (vectors[1] & ~1u) >= FW_APP_ADDRESS + record->size ||
        vectors[9] != FW_APP_ADDRESS ||
        identity.magic != FW_IDENTITY_MAGIC ||
        identity.board_id != record->board_id ||
        identity.version != record->version)
        return false;

    uint32_t crc = UINT32_MAX;
    uint32_t buffer[64];
    for (uint32_t offset = 0; offset < record->size;) {
        uint32_t n = record->size - offset;
        if (n > sizeof(buffer))
            n = sizeof(buffer);
        flash_read(FW_APP_ADDRESS + offset, buffer, n);
        crc = crc_update(crc, (const uint8_t *)buffer, n);
        offset += n;
    }
    return ~crc == record->crc32;
}

bool fw_record_commit(const fw_record_t *record)
{
    fw_record_t committed = *record;
    committed.magic = FW_RECORD_MAGIC;
    committed.record_crc32 = record_crc(&committed);
    committed.attempted = UINT32_MAX;
    committed.confirmed = UINT32_MAX;
    /* The descriptor is erased before the first App sector is touched.
       Publish its magic only after the complete descriptor is verified. */
    return fw_flash_write(FW_META_ADDRESS + sizeof(uint32_t),
                          &committed.board_id, sizeof(committed) - sizeof(uint32_t)) &&
           fw_flash_write(FW_META_ADDRESS, &committed.magic, sizeof(uint32_t));
}

bool fw_record_bootable(const fw_record_t *record)
{
    return (record->attempted == UINT32_MAX && record->confirmed == UINT32_MAX) ||
           (record->attempted == 0 && record->confirmed == 0);
}

static bool mark_word(uint32_t address)
{
    uint32_t value = 0;
    return fw_flash_write(address, &value, sizeof(value));
}

bool fw_mark_attempted(void)
{
    return mark_word(FW_META_ADDRESS + offsetof(fw_record_t, attempted));
}

bool fw_trial_pending(void)
{
    fw_record_t record;
    return fw_record_load(&record) && record.attempted == 0 &&
           record.confirmed != 0 && record.version == FW_VERSION_CODE;
}

bool fw_confirm_running(void)
{
    return fw_trial_pending() &&
           mark_word(FW_META_ADDRESS + offsetof(fw_record_t, confirmed));
}

bool fw_boot_requested(void)
{
    uint32_t flag;
    if (!flash_range_valid(FW_REQUEST_ADDRESS, sizeof(flag)))
        return true;
    flash_read(FW_REQUEST_ADDRESS, &flag, sizeof(flag));
    return flag != UINT32_MAX;
}

bool fw_request_boot(void)
{
    if (!flash_range_valid(FW_REQUEST_ADDRESS, sizeof(uint32_t)))
        return false;
    return fw_boot_requested() || mark_word(FW_REQUEST_ADDRESS);
}

bool fw_clear_boot_request(void)
{
    return !fw_boot_requested() || fw_flash_erase(FW_REQUEST_ADDRESS);
}

void fw_info(uint8_t out[FW_INFO_SIZE], uint8_t mode, uint8_t flags,
             uint32_t version, uint16_t max_chunk)
{
    out[0] = FW_BOOT_PROTOCOL;
    out[1] = mode;
    out[2] = FW_BOARD_ID;
    out[3] = flags;
    fw_write_u32(out + 4, version);
    out[8] = max_chunk;
    out[9] = max_chunk >> 8;
    fw_write_u32(out + 10, FW_APP_MAX_SIZE);
}

static bool addr_is_valid(const uint8_t address[6])
{
    bool all_zero = true, all_ff = true;
    for (int i = 0; i < 6; i++) {
        if (address[i] != 0)
            all_zero = false;
        if (address[i] != 0xFF)
            all_ff = false;
    }
    return !all_zero && !all_ff;
}

static bool read_factory_addr(uint32_t base, uint8_t address[6])
{
    const uint8_t *sector = (const uint8_t *)base;
    if (memcmp(sector, "CONF", 4) != 0)
        return false;
    for (uint32_t offset = 0x100; offset + 3 <= 0x1000;) {
        uint8_t tag = sector[offset];
        uint16_t length = sector[offset + 1] | ((uint16_t)sector[offset + 2] << 8);
        if (tag == 0 || tag == 0xFF || offset + 3 + length > 0x1000)
            break;
        if (tag == 1 && length == 6 && addr_is_valid(sector + offset + 3)) {
            memcpy(address, sector + offset + 3, 6);
            return true;
        }
        offset += 3 + length;
    }
    return false;
}

void fw_ble_identity(uint8_t address[6], char name[12])
{
    if (read_factory_addr(0x004FE000u, address) ||
        read_factory_addr(0x004FF000u, address)) {
        address[5] |= 0xC0u;
    } else {
        uint8_t efuse[EFUSE_TOTAL_SIZE];
        drv_efuse_init();
        drv_efuse_read(0, efuse, sizeof(efuse));
        uint32_t h1 = fw_crc32(efuse, sizeof(efuse));
        uint32_t h2 = fw_crc32(efuse + 16, 16) ^ 0xA55A1234u;
        if (h1 != 0 && h1 != UINT32_MAX) {
            fw_write_u32(address, h1);
            address[4] = h2;
            address[5] = ((h2 >> 8) & 0x3Fu) | 0xC0u;
        } else {
            const uint8_t fallback[6] = {0xC0, FW_BOARD_ID == 21 ? 0x21 : 0x42,
                                         0, 0, 0x5A, 0xE5};
            memcpy(address, fallback, sizeof(fallback));
        }
    }
    static const char hex[] = "0123456789ABCDEF";
    memcpy(name, BLE_NAME "-", 7);
    name[7] = hex[address[1] >> 4];
    name[8] = hex[address[1] & 15];
    name[9] = hex[address[0] >> 4];
    name[10] = hex[address[0] & 15];
    name[11] = '\0';
}
