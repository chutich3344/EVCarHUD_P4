file(GLOB fonts RELATIVE ${CMAKE_CURRENT_LIST_DIR} "ui_font_*.c")
idf_component_register(
    SRCS "main.c" "board.c" "buttons.c" "settings.c" "rtc_pcf85063.c" "ble_link.c" "xadas.c" "ota.c" "ota_ui.c" "link.c" "demo.c"
         "dashboard.c" "dashboard_hlp.c" "dashboard_signs.c" "hlp.c" "gofa.c" "lunar.c" "lv_mem_psram.c" "ui_logo.c" ${fonts}
    INCLUDE_DIRS "."
    REQUIRES esp_driver_gpio esp_driver_ledc esp_driver_i2c esp_lcd esp_timer nvs_flash bt esp_app_format app_update esp_psram)
target_compile_definitions(${COMPONENT_LIB} PRIVATE EVHUD_FW_VER="${PROJECT_VER}")
# Ban build offline: LVGL nam o components/lvgl thay vi tai tu kho thanh phan
if(EXISTS "${CMAKE_CURRENT_LIST_DIR}/../components/lvgl")
    idf_component_optional_requires(PRIVATE lvgl)
endif()
