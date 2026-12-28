#pragma once
#include <stdbool.h>
#include <stdint.h>
bool ext_rtc_init(void);                         /* false: khong thay chip */
bool ext_rtc_read(int64_t *unix_utc);            /* false: RTC tung mat nguon / gio khong hop le */
bool ext_rtc_write(int64_t unix_utc);
