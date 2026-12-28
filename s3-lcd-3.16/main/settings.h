/* Cai dat luu trong NVS */
#pragma once
#include <stdbool.h>
#include <stdint.h>
int settings_get_mode(void);                 /* UI_MODE_* */
void settings_set_mode(int mode);
bool settings_get_demo(void);                /* che do trinh dien */
void settings_set_demo(bool on);
bool settings_get_rotated(void);
void settings_set_rotated(bool on);
int settings_get_source(void);               /* UI_SRC_* */
void settings_set_source(int s);
int settings_get_night_bright(int def);      /* do sang ban dem, % */
void settings_set_night_bright(int v);
int settings_get_tz(void);                   /* phut */
void settings_set_tz(int tz);
