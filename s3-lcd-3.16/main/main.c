/* EVCarHUD cho board Waveshare ESP32-S3-LCD-3.16 (820x320):
 * dien thoai chay Waze Mod gui du lieu dan duong (HLP/1) qua Bluetooth LE -> giai ma -> giao dien 820x320.
 * Giu BOOT 5 giay: bat/tat che do trinh dien (du lieu gia, khong can dien thoai). */
#include <stdio.h>
#include <string.h>
#include "sdkconfig.h"
#include "esp_app_desc.h"
#include "esp_heap_caps.h"
#include "esp_log.h"
#include "esp_mac.h"
#include "esp_system.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "nvs_flash.h"

#include "ble_link.h"
#include "board.h"
#include "buttons.h"
#include "dashboard.h"
#include "xadas.h"
#include "dashboard_hlp.h"
#include "demo.h"
#include "link.h"
#include "settings.h"
#include "ota.h"
#include "rtc_pcf85063.h"
#include "ui_fonts.h"

static const char *TAG = "evcarhud";
void lv_mem_psram_link(void);

/* --- giao dien -> phan cung --- */
static int s_bl_night = CONFIG_EVCARHUD_BL_NIGHT;

static void on_night(bool night) { board_set_backlight(night ? s_bl_night : CONFIG_EVCARHUD_BL_DAY); }

static void on_night_bright(int percent)
{
    s_bl_night = percent;
    settings_set_night_bright(percent);
}

static void on_mode(int mode) { settings_set_mode(mode); }

/* Moi lan nhan gio day du: ghi RTC (toi da 10 phut/lan) va nho mui gio, de lan bat may sau co gio ngay */
static void on_clock(int64_t unix_s, int tz_min, int src)
{
    static int64_t saved;
    if (src == UI_TSRC_RTC) return;
    settings_set_tz(tz_min);
    if (saved && unix_s - saved < 600 && unix_s >= saved) return;
    if (ext_rtc_write(unix_s)) saved = unix_s;
}

static void on_rotate(void)                                 /* bam BOOT 2 lan: xoay 180 do va nho lai */
{
    bool r = !board_get_rotated();
    board_set_rotated(r);
    settings_set_rotated(r);
}

static void on_source(int src)                              /* doi Waze Mod / GOFA: chay nguon moi sau khi khoi dong lai */
{
    settings_set_source(src);
    ESP_LOGI(TAG, "nguon du lieu lan khoi dong sau: %s", src ? "GOFA" : "Waze Mod");
}

static void on_restart(void) { esp_restart(); }

/* Man kiem tra mau 1,5 giay: 4 o DO / XANH LA / TRANG / XANH DUONG (tren-trai, tren-phai, duoi-trai, duoi-phai).
 * Tat trong menuconfig > EVCarHUD khi board da chay dung. */
static void color_test(void)
{
#if CONFIG_EVCARHUD_COLOR_TEST
    static const struct { uint32_t c; const char *name; int x, y; } q[] = {
        {0xFF0000, "ĐỎ", 0, 0}, {0x00FF00, "XANH LÁ", UI_W / 2, 0},
        {0xFFFFFF, "TRẮNG", 0, UI_H / 2}, {0x0000FF, "XANH DƯƠNG", UI_W / 2, UI_H / 2},
    };
    board_ui_lock();
    lv_obj_t *scr = lv_obj_create(NULL);
    lv_obj_remove_flag(scr, LV_OBJ_FLAG_SCROLLABLE);
    for (int i = 0; i < 4; i++) {
        lv_obj_t *b = lv_obj_create(scr);
        lv_obj_remove_style_all(b);
        lv_obj_set_pos(b, q[i].x, q[i].y);
        lv_obj_set_size(b, UI_W / 2, UI_H / 2);
        lv_obj_set_style_bg_color(b, lv_color_hex(q[i].c), 0);
        lv_obj_set_style_bg_opa(b, LV_OPA_COVER, 0);
        lv_obj_t *l = lv_label_create(b);
        lv_obj_set_style_text_font(l, &ui_font_txt26, 0);
        lv_obj_set_style_text_color(l, lv_color_black(), 0);
        lv_label_set_text(l, q[i].name);
        lv_obj_center(l);
    }
    lv_obj_t *t = lv_label_create(scr);
    lv_obj_set_style_text_font(t, &ui_font_txt20, 0);
    lv_obj_set_style_bg_color(t, lv_color_black(), 0);
    lv_obj_set_style_bg_opa(t, LV_OPA_COVER, 0);
    lv_obj_set_style_text_color(t, lv_color_white(), 0);
    lv_obj_set_style_pad_all(t, 6, 0);
    const esp_app_desc_t *ad = esp_app_get_description();
    lv_label_set_text_fmt(t, "EVCarHUD 3.16  ·  bản %s", ad ? ad->version : "");
    lv_obj_set_style_text_align(t, LV_TEXT_ALIGN_CENTER, 0);
    lv_obj_center(t);
    lv_screen_load(scr);
    board_ui_unlock();
    vTaskDelay(pdMS_TO_TICKS(50));
    board_set_backlight(CONFIG_EVCARHUD_BL_DAY);
    vTaskDelay(pdMS_TO_TICKS(1500));
#endif
}

/* Man chao 3 giay nhu ban P4 (ui_splash_create): 1,6 giay thanh vang chay, roi ten nguon hien dan. Bang dieu khien dung
 * trong luc ten nguon da dung yen, nen khong lam khung hinh cua thanh chay bi khung. */
#define SPLASH_MS 3000
#define SPLASH_STILL_MS 2100
static int64_t s_splash;
static void splash(void)
{
    const esp_app_desc_t *ad = esp_app_get_description();
    board_ui_lock();
    lv_screen_load(ui_splash_create(ad ? ad->version : "", settings_get_source()));
    board_ui_unlock();
    board_set_backlight(CONFIG_EVCARHUD_BL_DAY);
    s_splash = esp_timer_get_time();
}

static void splash_until(int ms)                             /* cho toi moc ms ke tu luc hien man chao */
{
    int64_t left = ms - (esp_timer_get_time() - s_splash) / 1000;
    if (left > 0) vTaskDelay(pdMS_TO_TICKS(left));
}

void app_main(void)
{
    esp_err_t err = nvs_flash_init();
    if (err == ESP_ERR_NVS_NO_FREE_PAGES || err == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        ESP_ERROR_CHECK(nvs_flash_erase());
        err = nvs_flash_init();
    }
    ESP_ERROR_CHECK(err);

    lv_mem_psram_link();                                     /* bo nho LVGL trong PSRAM (lv_mem_psram.c) */
    if (!board_display_init()) {
        ESP_LOGE(TAG, "khong khoi tao duoc man hinh");
        return;
    }
    color_test();
    splash();
    bool rtc_ok = ext_rtc_init();
    splash_until(SPLASH_STILL_MS);

    bool demo = settings_get_demo();
    board_ui_lock();
    lv_obj_t *scr = lv_obj_create(NULL);
    dashboard_create(scr);                                   /* dung san sau man chao, xong het moi hien */
    xadas_ui_init();                                         /* khoang cach xe truoc tu app xADAS (BLE) */
    ui_set_mode(settings_get_mode());
    s_bl_night = settings_get_night_bright(CONFIG_EVCARHUD_BL_NIGHT);
    ui_set_night_bright(s_bl_night);
    ui_set_night_bright_hook(on_night_bright);
    ui_set_night_hook(on_night);                             /* dat den nen ngay theo Ngay/Dem */
    ui_set_mode_hook(on_mode);
    ui_set_source(settings_get_source());
    ui_set_source_hook(on_source);
    ui_set_restart_hook(on_restart);
    {
        uint8_t a[6];
        if (esp_read_mac(a, ESP_MAC_BT) == ESP_OK) {                 /* MAC Bluetooth (= MAC WiFi + 2): dang ky tren GOFA */
            char t[20];
            snprintf(t, sizeof t, "%02X:%02X:%02X:%02X:%02X:%02X", a[0], a[1], a[2], a[3], a[4], a[5]);
            ui_set_mac(t);
            ESP_LOGI(TAG, "MAC Bluetooth: %s", t);
        }
        ui_set_ident(CONFIG_EVCARHUD_BLE_NAME, esp_app_get_description()->version);
    }
    ui_set_rotate_hook(on_rotate);
    link_init();                                             /* bo giai ma HLP + chon duong truyen */
    if (!demo) {                                             /* trinh dien dung gio gia: khong dung toi RTC */
        int64_t t;
        if (rtc_ok && ext_rtc_read(&t)) hlp_dash_set_clock(t, settings_get_tz(), UI_TSRC_RTC);
        hlp_dash_set_clock_hook(on_clock);
    }
    board_ui_unlock();
    if (!demo) ble_link_start();                             /* cho Waze Mod ket noi qua Bluetooth LE */
    splash_until(SPLASH_MS);

    board_ui_lock();
    lv_screen_load_anim(scr, LV_SCR_LOAD_ANIM_FADE_IN, 300, 0, true);
    if (demo) {
        demo_start();
        ui_toast("Trình diễn (giữ BOOT 5 giây để tắt)");
    }
    board_ui_unlock();

    buttons_start();
    ota_start();                                             /* cap nhat firmware qua app: xac nhan ban moi */
    ESP_LOGI(TAG, "EVCarHUD chay (%s). RAM trong con %u byte", demo ? "trinh dien" : "Bluetooth",
             (unsigned)heap_caps_get_free_size(MALLOC_CAP_INTERNAL));
}
