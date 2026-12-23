/* Single-App recovery bootloader. Normal boots never start the BLE stack. */
#include <string.h>
#include "om.h"
#include "om_driver.h"
#include "evt.h"
#include "evt_timer.h"
#include "nvds.h"
#include "ob_config.h"
#include "omble.h"
#include "../../src/board.h"
#include "fw_update.h"
#include "led.h"

#define INVALID_CONN 0xFF
#define DFU_MAX_CHUNK 236u
#define DFU_FAST_MAX_CHUNK 240u
#define DFU_REBOOT_DELAY_MS 6000u

static const uint8_t service_uuid[16] = FREEINK_SERVICE_UUID_BYTES;
static const uint8_t cmd_uuid[16] = FREEINK_CMD_UUID_BYTES;
static const uint8_t data_uuid[16] = FREEINK_DATA_UUID_BYTES;
static const ob_gatt_item_t atts[] = {
    { ob_att_char_def, OB_UUID_16BIT, OB_ATT_PROP_READ },
    { cmd_uuid, OB_UUID_128BIT, OB_ATT_PROP_WRITE | OB_ATT_PROP_NTF, 0, 0 },
    { ob_att_cccd_def, OB_UUID_16BIT, OB_ATT_PROP_READ | OB_ATT_PROP_WRITE },
    { ob_att_char_def, OB_UUID_16BIT, OB_ATT_PROP_READ },
    { data_uuid, OB_UUID_128BIT, OB_ATT_PROP_WRITE | OB_ATT_PROP_WRITE_CMD, 0, 0 },
};
static const ob_gatt_serv_t service = {
    service_uuid, OB_UUID_128BIT, sizeof(atts) / sizeof(atts[0]), atts
};

static uint16_t s_handle;
static uint8_t s_conn = INVALID_CONN;
static uint16_t s_mtu = 23;
static uint8_t s_addr[6];
static uint8_t s_adv[] = {
    0x02, 0x01, 0x06, 0x07, 0x08, 'Z', 'K', 'C', '4', '2', 'V',
    0x11, 0x07, 0x9E, 0xCA, 0xDC, 0x24, 0x0E, 0xE5, 0xA9, 0xE0,
    0x93, 0xF3, 0xA3, 0xB5, 0x01, 0x00, 0x40, 0x6E
};
static uint8_t s_scan[16];
static ob_data_t s_adv_data = { s_adv, sizeof(s_adv) };
static ob_data_t s_scan_data = { s_scan, sizeof(s_scan) };
static ob_adv_param_t s_adv_param;

static fw_record_t s_installed;
static bool s_installed_valid;
static fw_record_t s_candidate;
static bool s_active;
static uint32_t s_received;
static uint32_t s_erased_until;
static bool s_fast_mode;
static uint32_t s_fast_buffer[FW_SECTOR_SIZE / sizeof(uint32_t)];
static uint32_t s_fast_buffered;
static uint32_t s_fast_last_crc;
static uint8_t s_command[DFU_MAX_CHUNK + 6];
static uint16_t s_command_length;
static bool s_rebooting;
static evt_timer_t s_reset_timer;

static __attribute__((noreturn)) void jump_to_app(void)
{
    const uint32_t *vectors = (const uint32_t *)FW_APP_ADDRESS;
    uint32_t stack = vectors[0];
    uint32_t entry = vectors[1];

    __disable_irq();
    SysTick->CTRL = 0;
    SCB->ICSR = SCB_ICSR_PENDSTCLR_Msk | SCB_ICSR_PENDSVCLR_Msk;
    NVIC->ICER[0] = NVIC->ICER[1] = UINT32_MAX;
    NVIC->ICPR[0] = NVIC->ICPR[1] = UINT32_MAX;
    SCB->VTOR = FW_APP_ADDRESS;
    __DSB();
    __ISB();
    __asm volatile ("msr msp, %0\n\tbx %1" :: "r"(stack), "r"(entry) : "memory");
    __builtin_unreachable();
}

static uint16_t max_chunk(void)
{
    if (s_mtu <= 9)
        return 0;
    uint16_t chunk = (s_mtu - 9) & ~3u; /* ATT + opcode/seq + offset */
    return chunk > DFU_MAX_CHUNK ? DFU_MAX_CHUNK : chunk;
}

static uint16_t max_fast_chunk(void)
{
    if (s_mtu <= 7)
        return 0;
    uint16_t chunk = (s_mtu - 7) & ~3u; /* ATT + DATA offset */
    return chunk > DFU_FAST_MAX_CHUNK ? DFU_FAST_MAX_CHUNK : chunk;
}

static void reply(uint8_t opcode, uint8_t seq, uint8_t status,
                  const uint8_t *data, uint16_t length)
{
    if (s_conn == INVALID_CONN)
        return;
    uint8_t response[3 + FW_INFO_SIZE] = { opcode | 0x80, seq, status };
    if (length)
        memcpy(response + 3, data, length);
    ob_gatts_hvx_t hvx = {
        OB_HANDLE_VALUE_NTF, s_handle + 2, response, length + 3, 0
    };
    ob_gatts_send_hvx(s_conn, &hvx);
    if (status != STATUS_OK)
        led_set_pattern(LED_ERROR);
}

static void advertise(void)
{
    s_adv_param.own_addr_type = OB_ADV_ADDR_TYPE_RANDOM;
    s_adv_param.prim_phy = OB_ADV_PHY_1M;
    s_adv_param.secd_phy = OB_ADV_PHY_1M;
    s_adv_param.filter_policy = OB_ADV_FILTER_NONE;
    s_adv_param.prim_ch_map = OB_ADV_CH_ALL;
    s_adv_param.prim_intv_min = s_adv_param.prim_intv_max = 0x50;
    s_adv_param.adv_properties = OB_ADV_PROP_LEGACY_IND;
    s_adv_param.local_addr = s_addr;
    ob_gap_adv_start(0, &s_adv_param, &s_adv_data, &s_scan_data);
}

static void reset_transfer(void)
{
    s_active = false;
    s_received = 0;
    s_erased_until = 0;
    s_fast_mode = false;
    s_fast_buffered = 0;
    s_fast_last_crc = 0;
}

static void reset_cb(evt_timer_t *timer, void *param)
{
    (void)timer;
    (void)param;
    led_set_pattern(LED_OFF);
    drv_pmu_cpu_reset();
}

static void schedule_reset(void)
{
    s_rebooting = true;
    /* Allow the final ATT response and notification to reach the client. */
    evt_timer_set(&s_reset_timer, DFU_REBOOT_DELAY_MS, EVT_TIMER_ONE_SHOT,
                  reset_cb, NULL);
}

static uint8_t begin_transfer(const uint8_t *data, uint16_t length, bool fast)
{
    if (length != 13 || data[0] != FW_BOARD_ID)
        return STATUS_INVALID;
    uint32_t version = fw_read_u32(data + 1);
    uint32_t size = fw_read_u32(data + 5);
    if (!version || !fw_image_size_valid(size))
        return STATUS_SIZE;
    if (!fw_request_boot())
        return STATUS_FLASH;

    reset_transfer();
    s_candidate = (fw_record_t){
        .board_id = FW_BOARD_ID, .version = version, .size = size,
        .crc32 = fw_read_u32(data + 9)
    };
    s_active = true;
    s_fast_mode = fast;
    if (fast) {
        /* The SDK DFU uses a 15 ms interval, zero latency and a 5 s timeout. */
        ob_gap_conn_params_t params = { .conn_intv = 12, .latency_max = 0, .timeout = 500 };
        ob_gap_conn_param_update(s_conn, &params);
    }
    led_set_pattern(LED_TRANSFER);
    return STATUS_OK;
}

static uint8_t program_data(const void *data, uint32_t size)
{
    if (s_received == 0) {
        s_installed_valid = false;
        if (!fw_flash_erase(FW_META_ADDRESS))
            goto flash_error;
    }
    while (s_erased_until < s_received + size) {
        if (!fw_flash_erase(FW_APP_ADDRESS + s_erased_until))
            goto flash_error;
        s_erased_until += FW_SECTOR_SIZE;
    }

    if (!fw_flash_write(FW_APP_ADDRESS + s_received, data, size))
        goto flash_error;
    s_received += size;
    return STATUS_OK;

flash_error:
    reset_transfer();
    return STATUS_FLASH;
}

static uint8_t write_chunk(const uint8_t *data, uint16_t length)
{
    if (!s_active || s_fast_mode)
        return STATUS_STATE;
    if (length <= 4 || length - 4 > max_chunk())
        return STATUS_SIZE;
    uint32_t offset = fw_read_u32(data);
    uint32_t size = length - 4;
    if (offset > s_candidate.size || size > s_candidate.size - offset ||
        ((offset | size) & 3u))
        return STATUS_SIZE;

    /* A lost ACK can be retried without programming the same flash twice. */
    if (offset < s_received) {
        if (size > s_received - offset)
            return STATUS_STATE;
        return fw_flash_matches(FW_APP_ADDRESS + offset, data + 4, size)
               ? STATUS_OK : STATUS_STATE;
    }
    if (offset != s_received)
        return STATUS_STATE;

    uint32_t aligned[DFU_MAX_CHUNK / 4];
    memcpy(aligned, data + 4, size);
    return program_data(aligned, size);
}

static uint32_t fast_window_length(void)
{
    uint32_t remaining = s_candidate.size - s_received;
    return remaining < FW_SECTOR_SIZE ? remaining : FW_SECTOR_SIZE;
}

static void buffer_fast_data(const uint8_t *data, uint16_t length)
{
    if (!s_active || !s_fast_mode || s_rebooting || s_command_length ||
        length <= 4 || length - 4 > max_fast_chunk())
        return;

    uint32_t offset = fw_read_u32(data);
    uint32_t size = length - 4;
    /* Only extend the contiguous window. Missing or repeated packets can be
       retransmitted, and FLUSH checks the CRC before committing anything. */
    if (((offset | size) & 3u) || offset != s_received + s_fast_buffered ||
        size > fast_window_length() - s_fast_buffered)
        return;

    memcpy((uint8_t *)s_fast_buffer + s_fast_buffered, data + 4, size);
    s_fast_buffered += size;
}

static uint8_t flush_fast_window(const uint8_t *data, uint16_t length)
{
    if (!s_active || !s_fast_mode)
        return STATUS_STATE;
    if (length != 8)
        return STATUS_INVALID;
    uint32_t end = fw_read_u32(data);
    uint32_t crc = fw_read_u32(data + 4);

    /* A retried FLUSH after a lost notification must never erase/write again. */
    if (s_received && end == s_received && crc == s_fast_last_crc)
        return STATUS_OK;

    uint32_t size = fast_window_length();
    if (!size || end != s_received + size)
        return STATUS_STATE;
    if (s_fast_buffered != size) {
        s_fast_buffered = 0;
        return STATUS_STATE;
    }
    if (fw_crc32(s_fast_buffer, size) != crc) {
        s_fast_buffered = 0;
        return STATUS_CRC;
    }

    /* Keep the existing Flash critical sections short: erase once per sector,
       then program/read back one physical page at a time. */
    for (uint32_t offset = 0; offset < size;) {
        uint32_t count = size - offset;
        if (count > DRV_SF_PAGE_SIZE)
            count = DRV_SF_PAGE_SIZE;
        uint8_t status = program_data((uint8_t *)s_fast_buffer + offset, count);
        if (status != STATUS_OK)
            return status;
        offset += count;
    }
    s_fast_buffered = 0;
    s_fast_last_crc = crc;
    return STATUS_OK;
}

static uint8_t finish_transfer(void)
{
    if (!s_active)
        return STATUS_STATE;
    if (s_received != s_candidate.size)
        return STATUS_SIZE;
    if (!fw_image_verify(&s_candidate)) {
        reset_transfer();
        return STATUS_CRC;
    }
    if (!fw_record_commit(&s_candidate) || !fw_record_load(&s_installed)) {
        reset_transfer();
        return STATUS_FLASH;
    }
    s_installed_valid = true;
    reset_transfer();
    if (!fw_clear_boot_request())
        return STATUS_FLASH;
    led_set_pattern(LED_SUCCESS);
    schedule_reset();
    return STATUS_OK;
}

static void handle_command(const uint8_t *packet, uint16_t length)
{
    uint8_t opcode = packet[0], seq = packet[1];
    const uint8_t *data = packet + 2;
    uint16_t size = length - 2;
    uint8_t status = STATUS_OK;
    uint8_t out[FW_INFO_SIZE];
    uint16_t out_length = 0;

    switch (opcode) {
    case CMD_FW_INFO: {
        if (size) {
            status = STATUS_INVALID;
            break;
        }
        uint8_t flags = FW_FLAG_FAST_DFU;
        if (s_active)
            flags |= FW_FLAG_TRANSFER;
        if (s_installed_valid) {
            flags |= FW_FLAG_IMAGE_VALID;
            if (fw_record_bootable(&s_installed))
                flags |= FW_FLAG_BOOTABLE;
        }
        fw_info(out, FW_MODE_BOOT, flags, s_installed_valid ? s_installed.version : 0,
                max_chunk());
        out_length = FW_INFO_SIZE;
        break;
    }
    case 0x01: /* Existing clients can discover the board before querying FW_INFO. */
        if (size) {
            status = STATUS_INVALID;
            break;
        }
        out[0] = 1;
        out[1] = EPD_WIDTH & 0xFF;
        out[2] = EPD_WIDTH >> 8;
        out[3] = EPD_HEIGHT & 0xFF;
        out[4] = EPD_HEIGHT >> 8;
        out[5] = EPD_DEFAULT_FORMAT;
        out[6] = 0;
        out[7] = 0;
        out_length = 8;
        break;
    case CMD_DFU_BEGIN:
        status = begin_transfer(data, size, false);
        out[0] = max_chunk();
        out[1] = max_chunk() >> 8;
        out_length = status == STATUS_OK ? 2 : 0;
        break;
    case CMD_DFU_BEGIN_FAST:
        status = begin_transfer(data, size, true);
        out[0] = max_fast_chunk();
        out[1] = max_fast_chunk() >> 8;
        out[2] = FW_SECTOR_SIZE & 0xFF;
        out[3] = FW_SECTOR_SIZE >> 8;
        out_length = status == STATUS_OK ? 4 : 0;
        break;
    case CMD_DFU_DATA:
        status = write_chunk(data, size);
        fw_write_u32(out, s_received);
        out_length = 4;
        break;
    case CMD_DFU_FLUSH:
        status = flush_fast_window(data, size);
        fw_write_u32(out, s_received);
        out_length = 4;
        break;
    case CMD_DFU_END:
        status = size ? STATUS_INVALID : finish_transfer();
        break;
    case CMD_DFU_ABORT:
        if (size) {
            status = STATUS_INVALID;
            break;
        }
        reset_transfer();
        out[0] = 0;
        if (s_installed_valid && fw_record_bootable(&s_installed)) {
            if (!fw_clear_boot_request()) {
                status = STATUS_FLASH;
                break;
            }
            out[0] = 1;
            schedule_reset();
        }
        out_length = 1;
        led_set_pattern(LED_CONNECTED);
        break;
    default:
        status = STATUS_STATE;
        break;
    }
    reply(opcode, seq, status, out, out_length);
}

static void ble_event(uint16_t id, const omble_evt_t *event)
{
    switch (id) {
    case OB_GAP_EVT_CONNECTED:
        s_conn = event->gap.conn_idx;
        s_mtu = 23;
        led_set_connected(1);
        break;
    case OB_GAP_EVT_DISCONNECTED:
        s_conn = INVALID_CONN;
        s_command_length = 0;
        reset_transfer();
        led_set_connected(0);
        if (!s_rebooting)
            advertise();
        break;
    case OB_GATT_EVT_MTU_EXCHANGED:
        s_mtu = event->gatt.mtu_exchanged.mtu;
        break;
    case OB_GATTS_EVT_WRITE_REQ: {
        const uint8_t *data = event->gatt.write_req.data;
        uint16_t length = event->gatt.write_req.len;
        if (event->gatt.write_req.att_hdl == s_handle + 5) {
            buffer_fast_data(data, length);
            break;
        }
        if (event->gatt.write_req.att_hdl != s_handle + 2 || length < 2)
            break;
        if (s_rebooting || s_command_length) {
            reply(data[0], data[1], STATUS_BUSY, NULL, 0);
        } else if (length > sizeof(s_command)) {
            reply(data[0], data[1], STATUS_SIZE, NULL, 0);
        } else {
            memcpy(s_command, data, length);
            s_command_length = length;
        }
        break;
    }
    default:
        break;
    }
}

int main(void)
{
    drv_wdt_init(0);
    s_installed_valid = fw_record_load(&s_installed) && fw_image_verify(&s_installed);
    if (s_installed_valid && !fw_boot_requested() && fw_record_bootable(&s_installed)) {
        if (s_installed.confirmed == 0)
            jump_to_app();
        if (fw_mark_attempted()) {
            drv_wdt_init(60000);
            jump_to_app();
        }
    }

    /* Recovery only initializes the radio, never the display or NFC I2C. */
    struct ob_stack_param param = {
        .max_connection = OB_LE_HOST_CONNECTION_NB,
        .max_ext_adv_set = OB_LE_HOST_ADV_SET_NUM,
        .max_att_mtu = OB_LE_HOST_ATT_MTU,
        .max_gatt_serv_num = OB_LE_HOST_MAX_GATT_SERV_NUM,
        .max_gatt_write_cache = OB_LE_HOST_ATT_WRITE_CACHE_SIZE,
        .smp_sc_support = OB_LE_HOST_SC_PAIRING,
    };
    /* Recovery must initialize the board clocks even if the App never ran. */
    drv_pmu_dcdc_enable(true);
    drv_pmu_select_32k(PMU_32K_SEL_RC);
    led_init();
    drv_rf_init();
    evt_init();
    evt_timer_init();
    nvds_init(NVDS_FLASH_BASE);
    omble_init(&param);

    char name[12];
    fw_ble_identity(s_addr, name);
    memcpy(s_adv + 5, BLE_NAME, 6);
    s_scan[0] = 15;
    s_scan[1] = 0x09;
    memcpy(s_scan + 2, name, 11);
    memcpy(s_scan + 13, "-BL", 3);

    ob_gatts_add_service(&service, &s_handle);
    ob_event_callback_reg(ble_event);
    advertise();
    __enable_irq();

    while (1) {
        evt_schedule();
        if (s_command_length) {
            handle_command(s_command, s_command_length);
            s_command_length = 0;
        }
        led_task();
    }
}
