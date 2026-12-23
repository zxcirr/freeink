#include "om.h"
#include "om_driver.h"
#include "evt.h"
#include "pm.h"
#include "board.h"
#include "nvds.h"
#include "ob_config.h"
#include "omble.h"
#include "epd.h"
#include "ble_epd.h"
#include "led.h"
#include "fw_update.h"

__attribute__((section(".app_identity"), used))
const fw_identity_t freeink_app_identity = {
    FW_IDENTITY_MAGIC, FW_BOARD_ID, FW_VERSION_CODE
};

#ifndef STARTUP_GRACE_MS
#define STARTUP_GRACE_MS 5000u
#endif

static void epd_power_idle(void)
{
#if !EPD_EN_ALWAYS_ON
    /* Panel truly off between refreshes: EN low.  epd_init() re-enables it. */
    board_epd_enable(0);
#endif
}

#ifdef PM_SLEEP_ENABLE
__RAM_CODES("APP")
static void pm_sleep_notify_handler(pm_sleep_state_t sleep_state, pm_status_t power_status)
{
    if (power_status != PM_STATUS_DEEP_SLEEP)
        return;

    if (sleep_state == PM_SLEEP_ENTRY) {
#if !EPD_EN_ALWAYS_ON
        board_epd_power_sleep();
#endif
#if NFC_WAKE_ENABLE
        /* Ultra-deep sleep wakes via PMU hardware power-on reset on GPIO2,
           not via Cortex-M4 NVIC. Clear the PMU latch and disable/clear every
           NVIC & SysTick interrupt so nothing can abort WFI into cpu_reset(). */
        board_nfc_clear_latch();
        SysTick->CTRL = 0;
        SCB->ICSR = SCB_ICSR_PENDSTCLR_Msk;
        NVIC->ICER[0] = 0xFFFFFFFFu;
        NVIC->ICER[1] = 0xFFFFFFFFu;
        NVIC->ICPR[0] = 0xFFFFFFFFu;
        NVIC->ICPR[1] = 0xFFFFFFFFu;
        NVIC_EnableIRQ(PIN_WAKEUP_IRQn);
#endif
    }
}
#endif

int main(void)
{
    struct ob_stack_param param = {
        .max_connection = OB_LE_HOST_CONNECTION_NB,
        .max_ext_adv_set = OB_LE_HOST_ADV_SET_NUM,
        .max_att_mtu = OB_LE_HOST_ATT_MTU,
        .max_gatt_serv_num = OB_LE_HOST_MAX_GATT_SERV_NUM,
        .max_gatt_write_cache = OB_LE_HOST_ATT_WRITE_CACHE_SIZE,
        .smp_sc_support = OB_LE_HOST_SC_PAIRING,
    };

    /* A newly installed image has one guarded startup to confirm BLE readiness. */
    drv_wdt_init(fw_trial_pending() ? 60000 : 0);
#if STARTUP_GRACE_MS
    /* Formal post-power startup grace period. Keep the system in a stable
       state for phone wake/connection and service access before BLE startup
       and low-power entry begin. */
    DRV_DELAY_MS(STARTUP_GRACE_MS);
#endif
    board_init();
    led_init();
#if NFC_WAKE_ENABLE
    board_nfc_wakeup_init(ble_epd_on_nfc_wake);
#endif
    drv_rf_init();
    evt_init();
    evt_timer_init();
    nvds_init(NVDS_FLASH_BASE);
    omble_init(&param);

    ble_epd_init();
    epd_power_idle();

#ifdef PM_SLEEP_ENABLE
    pm_sleep_notify_user_callback_register(pm_sleep_notify_handler);
#if NFC_WAKE_ENABLE
    pm_sleep_ultra_sleep_mode_enable(true);
#endif
    pm_sleep_enable(true);
    pm_sleep_allow(PM_ID_SHELL);
#endif

    __enable_irq();

    while (1) {
        evt_schedule();
        ble_epd_task();
        led_task();

#ifdef PM_SLEEP_ENABLE
        OM_CRITICAL_BEGIN();
        if (evt_get_all() == 0 && !ble_epd_has_work()) {
            pm_power_manage();
        }
        OM_CRITICAL_END();
#endif
    }
}
