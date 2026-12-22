#ifndef __BLE_EPD_H__
#define __BLE_EPD_H__

void ble_epd_init(void);
void ble_epd_task(void);
void ble_epd_on_nfc_wake(void);
int  ble_epd_has_work(void);

#endif
