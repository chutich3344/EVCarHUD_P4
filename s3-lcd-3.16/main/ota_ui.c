/* Man "Dang cap nhat firmware" (goi trong khoa LVGL); tach khoi ota.c de xem thu duoc tren PC */
#include "ota_ui.h"
#include "dashboard.h"
#include "ui_fonts.h"

static lv_obj_t *u_scr, *u_title, *u_pct, *u_bar, *u_fill, *u_sub, *u_spin;

void ota_ui_show(const char *title, int pct, const char *sub)
{
    if (!u_scr) {
        u_scr = lv_obj_create(lv_layer_top());
        lv_obj_remove_style_all(u_scr);
        lv_obj_set_size(u_scr, UI_W, UI_H);
        lv_obj_set_style_bg_color(u_scr, lv_color_hex(0x0B1220), 0);
        lv_obj_set_style_bg_opa(u_scr, LV_OPA_COVER, 0);
        u_title = lv_label_create(u_scr);
        lv_obj_set_style_text_font(u_title, &ui_font_txt26, 0);
        lv_obj_set_style_text_color(u_title, lv_color_white(), 0);
        lv_obj_set_width(u_title, UI_W - 32);
        lv_obj_set_style_text_align(u_title, LV_TEXT_ALIGN_CENTER, 0);
        lv_obj_align(u_title, LV_ALIGN_TOP_MID, 0, 56);
        u_pct = lv_label_create(u_scr);
        lv_obj_set_style_text_font(u_pct, &ui_font_num40, 0);
        lv_obj_set_style_text_color(u_pct, lv_color_hex(0x22C55E), 0);
        lv_obj_align(u_pct, LV_ALIGN_TOP_MID, 0, 116);
        u_bar = lv_obj_create(u_scr);
        lv_obj_remove_style_all(u_bar);
        lv_obj_set_size(u_bar, UI_W - 64, 16);
        lv_obj_set_style_radius(u_bar, 8, 0);
        lv_obj_set_style_bg_color(u_bar, lv_color_hex(0x1F2A3D), 0);
        lv_obj_set_style_bg_opa(u_bar, LV_OPA_COVER, 0);
        lv_obj_align(u_bar, LV_ALIGN_TOP_MID, 0, 184);
        u_fill = lv_obj_create(u_bar);
        lv_obj_remove_style_all(u_fill);
        lv_obj_set_size(u_fill, 0, 16);
        lv_obj_set_style_radius(u_fill, 8, 0);
        lv_obj_set_style_bg_color(u_fill, lv_color_hex(0x22C55E), 0);
        lv_obj_set_style_bg_opa(u_fill, LV_OPA_COVER, 0);
        u_spin = lv_spinner_create(u_scr);                          /* vong quay nhu man cap nhat ban P4 */
        lv_obj_set_size(u_spin, 44, 44);
        lv_obj_align(u_spin, LV_ALIGN_TOP_MID, -110, 112);
        lv_spinner_set_anim_params(u_spin, 900, 90);
        lv_obj_set_style_arc_width(u_spin, 5, LV_PART_MAIN);
        lv_obj_set_style_arc_color(u_spin, lv_color_hex(0x1F2A3D), LV_PART_MAIN);
        lv_obj_set_style_arc_width(u_spin, 5, LV_PART_INDICATOR);
        lv_obj_set_style_arc_color(u_spin, lv_color_hex(0x22C55E), LV_PART_INDICATOR);
        u_sub = lv_label_create(u_scr);
        lv_obj_set_style_text_font(u_sub, &ui_font_txt20, 0);
        lv_obj_set_style_text_color(u_sub, lv_color_hex(0x94A3B8), 0);
        lv_obj_set_width(u_sub, UI_W - 32);
        lv_obj_set_style_text_align(u_sub, LV_TEXT_ALIGN_CENTER, 0);
        lv_obj_align(u_sub, LV_ALIGN_TOP_MID, 0, 226);
    }
    lv_label_set_text(u_title, title);
    if (pct >= 0) {
        lv_label_set_text_fmt(u_pct, "%d%%", pct > 100 ? 100 : pct);
        lv_obj_set_width(u_fill, (UI_W - 64) * (pct > 100 ? 100 : pct) / 100);
    }
    lv_obj_align(u_pct, LV_ALIGN_TOP_MID, 0, 116);
    lv_label_set_text(u_sub, sub ? sub : "");
    lv_obj_remove_flag(u_scr, LV_OBJ_FLAG_HIDDEN);
}

void ota_ui_hide(void) { if (u_scr) lv_obj_add_flag(u_scr, LV_OBJ_FLAG_HIDDEN); }
