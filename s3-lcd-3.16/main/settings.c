#include "settings.h"
#include "nvs.h"

#define NS "evcarhud"

static int get_u8(const char *key, int def)
{
    nvs_handle_t h;
    uint8_t v = (uint8_t)def;
    if (nvs_open(NS, NVS_READONLY, &h) != ESP_OK) return def;
    if (nvs_get_u8(h, key, &v) != ESP_OK) v = (uint8_t)def;
    nvs_close(h);
    return v;
}

static void set_u8(const char *key, int v)
{
    nvs_handle_t h;
    if (nvs_open(NS, NVS_READWRITE, &h) != ESP_OK) return;
    nvs_set_u8(h, key, (uint8_t)v);
    nvs_commit(h);
    nvs_close(h);
}

int settings_get_mode(void) { return get_u8("mode", 0); }
void settings_set_mode(int mode) { set_u8("mode", mode); }
bool settings_get_demo(void) { return get_u8("demo", 0) != 0; }
void settings_set_demo(bool on) { set_u8("demo", on ? 1 : 0); }
bool settings_get_rotated(void) { return get_u8("rot", 0) != 0; }
void settings_set_rotated(bool on) { set_u8("rot", on ? 1 : 0); }

int settings_get_source(void) { return get_u8("src", 0) == 1 ? 1 : 0; }
void settings_set_source(int s) { set_u8("src", s == 1 ? 1 : 0); }

int settings_get_night_bright(int def) { int v = get_u8("bln", def); return v < 5 ? 5 : v > 100 ? 100 : v; }
void settings_set_night_bright(int v) { set_u8("bln", v); }

/* Mui gio lay tu dien thoai (phut); RTC chi luu gio UTC */
int settings_get_tz(void)
{
    nvs_handle_t h;
    int16_t tz = 7 * 60;                                       /* Viet Nam UTC+7 */
    if (nvs_open(NS, NVS_READONLY, &h) != ESP_OK) return tz;
    if (nvs_get_i16(h, "tz", &tz) != ESP_OK) tz = 7 * 60;
    nvs_close(h);
    return tz;
}

void settings_set_tz(int tz)
{
    if (tz == settings_get_tz()) return;
    nvs_handle_t h;
    if (nvs_open(NS, NVS_READWRITE, &h) != ESP_OK) return;
    nvs_set_i16(h, "tz", (int16_t)tz);
    nvs_commit(h);
    nvs_close(h);
}
