/* ===== Phan cung Waveshare ESP32-S3-LCD-3.16 =====
 * Nguon: github.com/waveshareteam/ESP32-S3-LCD-3.16 (vi du 08_LVGL_V9_Test, so do mach Rev1.1).
 *  - Man IPS 320x820, chip ST7701: nap lenh khoi tao qua SPI 3 day 9 bit (CS 0, SCK 2, SDA 1), hinh qua bus RGB565.
 *  - Den nen GPIO6 DAO: muc thap = sang, muc cao = tat.
 *  - GPIO0 vua la CS cua SPI khoi tao vua la nut BOOT: nap lenh xong thi SCK / SDA dung yen, tra GPIO0 ve lam nut bam.
 * Panel goc dung doc; driver RGB cua ESP-IDF xoay bang CPU (swap_xy + mirror) khi chep vao khung hinh trong PSRAM. */
#include "board.h"
#include "sdkconfig.h"
#include "dashboard.h"
#include "settings.h"
#include "driver/gpio.h"
#include "driver/ledc.h"
#include "esp_err.h"
#include "esp_heap_caps.h"
#include "esp_lcd_panel_ops.h"
#include "esp_lcd_panel_rgb.h"
#include "esp_log.h"
#include "esp_rom_sys.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/semphr.h"
#include "freertos/task.h"

static const char *TAG = "board";

#define PIN_CS  0
#define PIN_SCK 2
#define PIN_SDA 1
#define PIN_RST 16
#define PIN_BL  6
#define LCD_W   320                       /* kich thuoc goc cua panel */
#define LCD_H   820
#define DRAW_LINES 20                     /* bo dem ve tung phan: 820 x 20 diem x 2 byte = 32 KB RAM trong */
#define BL_MAX  1024                      /* PWM 10 bit; 1024 = luon muc cao */

static lv_display_t *s_disp;
static esp_lcd_panel_handle_t s_panel;
static SemaphoreHandle_t s_mutex;
static bool s_rot;

/* ---------------------- den nen (PWM dao) ---------------------- */
static void backlight_init(void)
{
    ledc_timer_config_t t = {
        .speed_mode = LEDC_LOW_SPEED_MODE, .duty_resolution = LEDC_TIMER_10_BIT,
        .timer_num = LEDC_TIMER_0, .freq_hz = 20000, .clk_cfg = LEDC_AUTO_CLK,
    };
    ESP_ERROR_CHECK(ledc_timer_config(&t));
    ledc_channel_config_t c = {
        .gpio_num = PIN_BL, .speed_mode = LEDC_LOW_SPEED_MODE, .channel = LEDC_CHANNEL_0,
        .timer_sel = LEDC_TIMER_0, .duty = BL_MAX, .hpoint = 0,    /* tat cho den khi co hinh dau tien */
    };
    ESP_ERROR_CHECK(ledc_channel_config(&c));
}

void board_set_backlight(int percent)
{
    if (percent < 0) percent = 0;
    if (percent > 100) percent = 100;
    ledc_set_duty(LEDC_LOW_SPEED_MODE, LEDC_CHANNEL_0, (uint32_t)(BL_MAX - BL_MAX * percent / 100));
    ledc_update_duty(LEDC_LOW_SPEED_MODE, LEDC_CHANNEL_0);
}

/* ---------------------- ST7701: lenh khoi tao qua SPI 3 day, 9 bit (bit dau: 0 lenh, 1 du lieu) ---------------------- */
typedef struct { uint8_t cmd; const uint8_t *data; uint8_t n; uint8_t delay_ms; } lcd_cmd_t;

/* Chep nguyen tu vi du cua Waveshare (Apache-2.0); khong sua tay: sai dien ap co the lam hong hinh */
static const lcd_cmd_t INIT[] = {
    {0xFF, (uint8_t []){0x77,0x01,0x00,0x00,0x00}, 5, 0},          /* 3 lenh dau: driver st7701 cua Espressif gui truoc bang */
    {0x36, (uint8_t []){0x00}, 1, 0},
    {0x3A, (uint8_t []){0x50}, 1, 0},
    {0xFF,(uint8_t []){0x77,0x01,0x00,0x00,0x13},5,0},
    {0xEF,(uint8_t []){0x08},1,0},
    {0xFF,(uint8_t []){0x77,0x01,0x00,0x00,0x10},5,0},
    {0xC0,(uint8_t []){0xE5,0x02},2,0},
    {0xC1,(uint8_t []){0x15,0x0A},2,0},
    {0xC2,(uint8_t []){0x07,0x02},2,0},
    {0xCC,(uint8_t []){0x10},1,0},
    {0xB0,(uint8_t []){0x00,0x08,0x51,0x0D,0xCE,0x06,0x00,0x08,0x08,0x24,0x05,0xD0,0x0F,0x6F,0x36,0x1F},16,0},
    {0xB1,(uint8_t []){0x00,0x10,0x4F,0x0C,0x11,0x05,0x00,0x07,0x07,0x18,0x02,0xD3,0x11,0x6E,0x34,0x1F},16,0},
    {0xFF,(uint8_t []){0x77,0x01,0x00,0x00,0x11},5,0},
    {0xB0,(uint8_t []){0x4D},1,0},
    {0xB1,(uint8_t []){0x37},1,0},
    {0xB2,(uint8_t []){0x87},1,0},
    {0xB3,(uint8_t []){0x80},1,0},
    {0xB5,(uint8_t []){0x4A},1,0},
    {0xB7,(uint8_t []){0x85},1,0},
    {0xB8,(uint8_t []){0x21},1,0},
    {0xB9,(uint8_t []){0x00,0x13},2,0},
    {0xC0,(uint8_t []){0x09},1,0},
    {0xC1,(uint8_t []){0x78},1,0},
    {0xC2,(uint8_t []){0x78},1,0},
    {0xD0,(uint8_t []){0x88},1,0},
    {0xE0,(uint8_t []){0x80,0x00,0x02},3,100},
    {0xE1,(uint8_t []){0x0F,0xA0,0x00,0x00,0x10,0xA0,0x00,0x00,0x00,0x60,0x60},11,0},
    {0xE2,(uint8_t []){0x30,0x30,0x60,0x60,0x45,0xA0,0x00,0x00,0x46,0xA0,0x00,0x00,0x00},13,0},
    {0xE3,(uint8_t []){0x00,0x00,0x33,0x33},4,0},
    {0xE4,(uint8_t []){0x44,0x44},2,0},
    {0xE5,(uint8_t []){0x0F,0x4A,0xA0,0xA0,0x11,0x4A,0xA0,0xA0,0x13,0x4A,0xA0,0xA0,0x15,0x4A,0xA0,0xA0},16,0},
    {0xE6,(uint8_t []){0x00,0x00,0x33,0x33},4,0},
    {0xE7,(uint8_t []){0x44,0x44},2,0},
    {0xE8,(uint8_t []){0x10,0x4A,0xA0,0xA0,0x12,0x4A,0xA0,0xA0,0x14,0x4A,0xA0,0xA0,0x16,0x4A,0xA0,0xA0},16,0},
    {0xEB,(uint8_t []){0x02,0x00,0x4E,0x4E,0xEE,0x44,0x00},7,0},
    {0xED,(uint8_t []){0xFF,0xFF,0x04,0x56,0x72,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF,0x27,0x65,0x40,0xFF,0xFF},16,0},
    {0xEF,(uint8_t []){0x08,0x08,0x08,0x40,0x3F,0x64},6,0},
    {0xFF,(uint8_t []){0x77,0x01,0x00,0x00,0x13},5,0},
    {0xE8,(uint8_t []){0x00,0x0E},2,0},
    {0xFF,(uint8_t []){0x77,0x01,0x00,0x00,0x00},5,0},
    {0x11,(uint8_t []){0x00},0,120},
    {0xFF,(uint8_t []){0x77,0x01,0x00,0x00,0x13},5,0},
    {0xE8,(uint8_t []){0x00,0x0C},2,10},
    {0xE8,(uint8_t []){0x00,0x00},2,0},
    {0xFF,(uint8_t []){0x77,0x01,0x00,0x00,0x00},5,0},
    {0x3A,(uint8_t []){0x55},1,0},
    {0x36,(uint8_t []){0x00},1,0},
    {0x35,(uint8_t []){0x00},1,0},
    {0x29,(uint8_t []){0x00},0,20},
};

static void spi9(int dc, uint8_t v)
{
    uint32_t w = (uint32_t)(dc ? 0x100 : 0) | v;
    gpio_set_level(PIN_CS, 0);
    esp_rom_delay_us(1);
    for (int i = 8; i >= 0; i--) {                                 /* ST7701 lay bit o canh len cua SCK */
        gpio_set_level(PIN_SDA, (w >> i) & 1);
        gpio_set_level(PIN_SCK, 0);
        esp_rom_delay_us(1);
        gpio_set_level(PIN_SCK, 1);
        esp_rom_delay_us(1);
    }
    gpio_set_level(PIN_SCK, 0);
    gpio_set_level(PIN_SDA, 0);
    esp_rom_delay_us(1);
    gpio_set_level(PIN_CS, 1);
    esp_rom_delay_us(1);
}

static void st7701_init(void)
{
    gpio_config_t o = {
        .pin_bit_mask = 1ULL << PIN_CS | 1ULL << PIN_SCK | 1ULL << PIN_SDA | 1ULL << PIN_RST,
        .mode = GPIO_MODE_OUTPUT,
    };
    gpio_set_level(PIN_CS, 1);                                     /* dat muc truoc khi doi thanh ngo ra */
    gpio_set_level(PIN_RST, 1);
    ESP_ERROR_CHECK(gpio_config(&o));
    vTaskDelay(pdMS_TO_TICKS(10));
    gpio_set_level(PIN_RST, 0);
    vTaskDelay(pdMS_TO_TICKS(10));
    gpio_set_level(PIN_RST, 1);
    vTaskDelay(pdMS_TO_TICKS(120));
    for (size_t i = 0; i < sizeof INIT / sizeof INIT[0]; i++) {
        spi9(0, INIT[i].cmd);
        for (int k = 0; k < INIT[i].n; k++) spi9(1, INIT[i].data[k]);
        if (INIT[i].delay_ms) vTaskDelay(pdMS_TO_TICKS(INIT[i].delay_ms));
    }
    /* CS (GPIO0) thanh nut BOOT. SCK / SDA giu ngo ra muc thap: bam BOOT keo CS xuong cung khong co xung nao vao ST7701 */
    gpio_config_t b = {.pin_bit_mask = 1ULL << PIN_CS, .mode = GPIO_MODE_INPUT, .pull_up_en = GPIO_PULLUP_ENABLE};
    ESP_ERROR_CHECK(gpio_config(&b));
}

/* ---------------------- bus RGB ---------------------- */
static esp_err_t rgb_init(void)
{
    esp_lcd_rgb_panel_config_t c = {
        .clk_src = LCD_CLK_SRC_DEFAULT,
        .timings = {
            .pclk_hz = CONFIG_EVCARHUD_LCD_PCLK_MHZ * 1000 * 1000,
            .h_res = LCD_W, .v_res = LCD_H,
            .hsync_back_porch = 30, .hsync_front_porch = 30, .hsync_pulse_width = 6,
            .vsync_back_porch = 20, .vsync_front_porch = 20, .vsync_pulse_width = 40,
        },
        .data_width = 16, .bits_per_pixel = 16, .num_fbs = 1,
        .bounce_buffer_size_px = LCD_W * 10,                       /* DMA doc tu RAM trong, khong bi doi khi PSRAM ban */
        .dma_burst_size = 64,
        .hsync_gpio_num = 38, .vsync_gpio_num = 39, .de_gpio_num = 40, .pclk_gpio_num = 41, .disp_gpio_num = -1,
        .data_gpio_nums = {21, 5, 45, 48, 47,                      /* B0..B4 */
                           14, 13, 12, 11, 10, 9,                  /* G0..G5 */
                           17, 46, 3, 8, 18},                      /* R0..R4 */
        .flags.fb_in_psram = true,
    };
    esp_err_t e = esp_lcd_new_rgb_panel(&c, &s_panel);
    if (e == ESP_OK) e = esp_lcd_panel_reset(s_panel);
    if (e == ESP_OK) e = esp_lcd_panel_init(s_panel);
    return e;
}

bool board_get_rotated(void) { return s_rot; }

static void apply_rotation(void)
{
    esp_lcd_panel_swap_xy(s_panel, true);
    esp_lcd_panel_mirror(s_panel, !s_rot, s_rot);                  /* 2 huong ngang nguoc nhau 180 do */
}

void board_set_rotated(bool on)
{
    s_rot = on;
    if (!s_panel) return;
    apply_rotation();
    lv_obj_invalidate(lv_screen_active());
    lv_obj_invalidate(lv_layer_top());
}

/* ---------------------- LVGL ---------------------- */
static void flush_cb(lv_display_t *disp, const lv_area_t *a, uint8_t *px)
{
    esp_lcd_panel_draw_bitmap(s_panel, a->x1, a->y1, a->x2 + 1, a->y2 + 1, px);   /* chep + xoay ngay, khong doi DMA */
    lv_display_flush_ready(disp);
}

static uint32_t tick_cb(void) { return (uint32_t)(esp_timer_get_time() / 1000); }

/* Tao bus RGB trong task nay (loi 1) de ngat cua LCD nam o loi 1, khong tranh voi ngat Bluetooth o loi 0:
 * ngat tre qua ~0,2 ms thi hinh bi troi ngang. */
static void lvgl_task(void *arg)
{
    TaskHandle_t boss = arg;
    esp_err_t e = rgb_init();
    if (e == ESP_OK) apply_rotation();
    else ESP_LOGE(TAG, "khong tao duoc bus RGB: %s", esp_err_to_name(e));
    xTaskNotify(boss, e == ESP_OK ? 1 : 2, eSetValueWithOverwrite);
    if (e != ESP_OK) vTaskDelete(NULL);
    for (;;) {
        xSemaphoreTakeRecursive(s_mutex, portMAX_DELAY);
        uint32_t wait = lv_timer_handler();
        xSemaphoreGiveRecursive(s_mutex);
        if (wait < 5) wait = 5;
        if (wait > 40) wait = 40;
        vTaskDelay(pdMS_TO_TICKS(wait));
    }
}

bool board_ui_lock(void) { return xSemaphoreTakeRecursive(s_mutex, portMAX_DELAY) == pdTRUE; }
void board_ui_unlock(void) { xSemaphoreGiveRecursive(s_mutex); }

lv_display_t *board_display_init(void)
{
    s_mutex = xSemaphoreCreateRecursiveMutex();
    backlight_init();
    s_rot = settings_get_rotated();
    st7701_init();

    lv_init();
    lv_tick_set_cb(tick_cb);
    s_disp = lv_display_create(UI_W, UI_H);
    lv_display_set_color_format(s_disp, LV_COLOR_FORMAT_RGB565);
    const size_t bytes = (size_t)UI_W * DRAW_LINES * sizeof(uint16_t);
    void *b1 = heap_caps_aligned_alloc(LV_DRAW_BUF_ALIGN, bytes, MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
    if (!b1) {
        ESP_LOGE(TAG, "khong cap duoc bo dem ve (%u byte)", (unsigned)bytes);
        return NULL;
    }
    lv_display_set_buffers(s_disp, b1, NULL, (uint32_t)bytes, LV_DISPLAY_RENDER_MODE_PARTIAL);
    lv_display_set_flush_cb(s_disp, flush_cb);

    uint32_t ok = 0;
    if (xTaskCreatePinnedToCore(lvgl_task, "lvgl", 8192, xTaskGetCurrentTaskHandle(), 4, NULL, 1) != pdPASS) return NULL;
    xTaskNotifyWait(0, UINT32_MAX, &ok, portMAX_DELAY);
    if (ok != 1) return NULL;
    ESP_LOGI(TAG, "man hinh ST7701 %dx%d san sang (RGB %d MHz)", UI_W, UI_H, CONFIG_EVCARHUD_LCD_PCLK_MHZ);
    return s_disp;
}
