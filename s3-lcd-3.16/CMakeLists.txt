# EVCarHUD cho board Waveshare ESP32-S3-LCD-3.16. Build: xem README.md
cmake_minimum_required(VERSION 3.16)
# Phien ban firmware = noi dung version.txt
file(STRINGS "${CMAKE_CURRENT_LIST_DIR}/version.txt" PROJECT_VER LIMIT_COUNT 1)
include($ENV{IDF_PATH}/tools/cmake/project.cmake)
project(evcarhud_316)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_LIST_DIR}/version.txt")   # doi so phien ban la cau hinh lai
