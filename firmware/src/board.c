#include "om.h"
#include "om_driver.h"
#include "board.h"

static const pin_config_t pin_config[] = {
    {PAD_EPD_SCK,  {PINMUX_PAD15_SPI1_SCK_CFG}, PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {PAD_EPD_MOSI, {PINMUX_PAD21_SPI1_DO_CFG},  PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {PAD_EPD_CS,   {PINMUX_PAD22_SPI1_CS_CFG},  PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {PAD_EPD_DC,   {PINMUX_PAD20_GPIO_MODE_CFG}, PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {PAD_EPD_RST,  {PINMUX_PAD16_GPIO_MODE_CFG}, PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {PAD_EPD_BUSY, {PINMUX_PAD3_GPIO_MODE_CFG},  PMU_PIN_MODE_PU, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {PAD_EPD_EN,   {PINMUX_PAD7_GPIO_MODE_CFG},  PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {PAD_NFC_IRQ,  {PINMUX_PAD2_GPIO_MODE_CFG},  PMU_PIN_MODE_PU, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {PAD_NFC_EN,   {PINMUX_PAD19_GPIO_MODE_CFG}, PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
};

static const gpio_config_t gpio_config[] = {
    {OM_GPIO0, PAD_EPD_DC,   GPIO_DIR_OUTPUT, GPIO_LEVEL_LOW,  GPIO_TRIG_NONE},
    {OM_GPIO0, PAD_EPD_RST,  GPIO_DIR_OUTPUT, GPIO_LEVEL_HIGH, GPIO_TRIG_NONE},
    /* EN asserted at init: the panel boost capacitors charge during the
       board power-on window, NOT during a runtime SPI transaction.  Toggling
       EN later caused rail dips that froze the SPI peripheral (dead wait in
       drv_spi_transfer TX polling). */
    {OM_GPIO0, PAD_EPD_EN,   GPIO_DIR_OUTPUT, GPIO_LEVEL_HIGH, GPIO_TRIG_NONE},
    {OM_GPIO0, PAD_EPD_BUSY, GPIO_DIR_INPUT,  GPIO_LEVEL_HIGH, GPIO_TRIG_NONE},
    {OM_GPIO0, PAD_NFC_IRQ,  GPIO_DIR_INPUT,  GPIO_LEVEL_HIGH, GPIO_TRIG_FALLING_EDGE},
    /* Keep NFC VCC off: RF energy harvesting drives FD (GPIO2) low on its own. */
    {OM_GPIO0, PAD_NFC_EN,   GPIO_DIR_OUTPUT, GPIO_LEVEL_LOW,  GPIO_TRIG_NONE},
};

static const pin_config_t epd_spi_sleep_pins[] = {
    {PAD_EPD_SCK,  {PINMUX_PAD15_GPIO_MODE_CFG}, PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {PAD_EPD_MOSI, {PINMUX_PAD21_GPIO_MODE_CFG}, PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {PAD_EPD_CS,   {PINMUX_PAD22_GPIO_MODE_CFG}, PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
};

static const pin_config_t epd_spi_active_pins[] = {
    {PAD_EPD_SCK,  {PINMUX_PAD15_SPI1_SCK_CFG}, PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {PAD_EPD_MOSI, {PINMUX_PAD21_SPI1_DO_CFG},  PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
    {PAD_EPD_CS,   {PINMUX_PAD22_SPI1_CS_CFG},  PMU_PIN_MODE_PP, PMU_PIN_DRIVER_CURRENT_NORMAL},
};

static void (*s_nfc_wake_cb)(void);
static uint8_t s_epd_asleep;

static void nfc_gpio_isr(void *om_reg, drv_event_t event, void *int_status, void *data)
{
    (void)om_reg;
    (void)event;
    (void)data;
    if (((uint32_t)int_status & GPIO_MASK(PAD_NFC_IRQ)) && s_nfc_wake_cb) {
        s_nfc_wake_cb();
    }
}

static void nfc_pmu_wakeup_isr(void *om_reg, drv_event_t event, void *int_status, void *data)
{
    (void)om_reg;
    (void)event;
    (void)data;
    if (((uint32_t)int_status & GPIO_MASK(PAD_NFC_IRQ)) && s_nfc_wake_cb) {
        s_nfc_wake_cb();
    }
}

void board_epd_spi_init(void)
{
    spi_config_t cfg = {
        .freq      = 8 * 1000 * 1000,
        .mode      = SPI_MODE_0,
        .role      = SPI_ROLE_MASTER,
        .wire      = SPI_WIRE_3,
        .first_bit = SPI_MSB_FIRST,
        .cs_valid  = SPI_CS_LOW,
    };
    drv_pin_init(epd_spi_active_pins,
                 sizeof(epd_spi_active_pins) / sizeof(epd_spi_active_pins[0]));
    drv_spi_init(OM_SPI1, &cfg);
}

void board_epd_power_sleep(void)
{
    if (s_epd_asleep)
        return;
    s_epd_asleep = 1;
    /* Park panel rail and signal lines low so nothing back-powers the EPD
       through protection diodes during deep sleep. */
    drv_pin_init(epd_spi_sleep_pins,
                 sizeof(epd_spi_sleep_pins) / sizeof(epd_spi_sleep_pins[0]));
    drv_gpio_set_dir(OM_GPIO0,
                     GPIO_MASK(PAD_EPD_SCK) | GPIO_MASK(PAD_EPD_MOSI) | GPIO_MASK(PAD_EPD_CS),
                     GPIO_DIR_OUTPUT);
    drv_gpio_write(OM_GPIO0,
                   GPIO_MASK(PAD_EPD_SCK) | GPIO_MASK(PAD_EPD_MOSI) | GPIO_MASK(PAD_EPD_CS) |
                   GPIO_MASK(PAD_EPD_DC)  | GPIO_MASK(PAD_EPD_RST)  | GPIO_MASK(PAD_EPD_EN),
                   GPIO_LEVEL_LOW);
    drv_pmu_pin_mode_set(GPIO_MASK(PAD_EPD_BUSY), PMU_PIN_MODE_PD);
}

void board_epd_power_wake(void)
{
    if (!s_epd_asleep)
        return;
    s_epd_asleep = 0;
    drv_pmu_pin_mode_set(GPIO_MASK(PAD_EPD_BUSY), PMU_PIN_MODE_PU);
    drv_pin_init(epd_spi_active_pins,
                 sizeof(epd_spi_active_pins) / sizeof(epd_spi_active_pins[0]));
    drv_gpio_write(OM_GPIO0, GPIO_MASK(PAD_EPD_DC), GPIO_LEVEL_LOW);
    drv_gpio_write(OM_GPIO0, GPIO_MASK(PAD_EPD_RST) | GPIO_MASK(PAD_EPD_EN),
                   GPIO_LEVEL_HIGH);
}

void board_nfc_wakeup_init(void (*on_wake)(void))
{
    s_nfc_wake_cb = on_wake;
    drv_gpio_register_isr_callback(OM_GPIO0, nfc_gpio_isr);
    drv_pmu_wakeup_pin_register_callback(nfc_pmu_wakeup_isr);
    drv_pmu_wakeup_pin_set(GPIO_MASK(PAD_NFC_IRQ), PMU_PIN_WAKEUP_LOW_LEVEL);
}

void board_nfc_clear_latch(void)
{
    uint32_t mask = GPIO_MASK(PAD_NFC_IRQ);
    REGW1(&OM_PMU->MISC_CTRL, PMU_MISC_CTRL_CLR_PMU_INT_MASK);
    while (OM_PMU->MISC_CTRL & PMU_MISC_CTRL_CLR_PMU_INT_MASK)
        ;
    while (OM_PMU->STATUS_READ & PMU_STATUS_READ_CLR_PMU_INT_SYNC_APB_MASK)
        ;
    drv_gpio_control(OM_GPIO0, GPIO_CONTROL_CLEAR_INT, (void *)mask);
    NVIC_ClearPendingIRQ(PIN_WAKEUP_IRQn);
}

void board_init(void)
{
    drv_pmu_dcdc_enable(true);
    drv_pmu_select_32k(PMU_32K_SEL_RC);

    /* Keep unused pins in a defined state, as the vendor EVB does. */
    drv_pmu_pin_mode_set(PMU_PIN_ALL_MASK, PMU_PIN_MODE_PU);
    drv_pmu_pin_driven_current_set(PMU_PIN_ALL_MASK, PMU_PIN_DRIVER_CURRENT_NORMAL);

    drv_pin_init(pin_config, sizeof(pin_config) / sizeof(pin_config[0]));
    drv_gpio_init(gpio_config, sizeof(gpio_config) / sizeof(gpio_config[0]));

    board_epd_spi_init();
}

void board_epd_enable(int on)
{
    drv_gpio_write(OM_GPIO0, GPIO_MASK(PAD_EPD_EN),
                   on ? GPIO_LEVEL_HIGH : GPIO_LEVEL_LOW);
}

void board_epd_reset(int high)
{
    drv_gpio_write(OM_GPIO0, GPIO_MASK(PAD_EPD_RST),
                   high ? GPIO_LEVEL_HIGH : GPIO_LEVEL_LOW);
}

void board_epd_dc(int data)
{
    drv_gpio_write(OM_GPIO0, GPIO_MASK(PAD_EPD_DC),
                   data ? GPIO_LEVEL_HIGH : GPIO_LEVEL_LOW);
}

int board_epd_busy(void)
{
    return drv_gpio_read(OM_GPIO0, GPIO_MASK(PAD_EPD_BUSY)) != 0;
}

#ifdef EPD_DEBUG
volatile uint32_t s_spi_timeout;
#endif

void board_epd_write(const uint8_t *data, uint16_t len)
{
    om_error_t err = drv_spi_transfer(OM_SPI1, data, len, NULL, 0, 1000);
#ifdef EPD_DEBUG
    if (err != OM_ERROR_OK)
        s_spi_timeout++;
#else
    (void)err;
#endif
}
