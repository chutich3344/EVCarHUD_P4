/* Am lich Viet Nam (mui gio +7), thuat toan Ho Ngoc Duc: duong lich -> am lich, can chi nam, so ngay toi Tet. */
#ifndef LUNAR_H
#define LUNAR_H

typedef struct {
    int day, month, year;   /* ngay / thang / nam am lich */
    int leap;               /* 1 = thang nhuan */
} lunar_t;

void lunar_from_solar(int dd, int mm, int yy, lunar_t *out);
/* ten nam can chi, vd 2026 -> "Bính Ngọ" (buf >= 24 byte) */
void lunar_year_name(int lunar_year, char *buf, int cap);
/* so ngay tu hom nay toi mung 1 Tet ke tiep; 0 = hom nay la mung 1 */
int lunar_days_to_tet(int dd, int mm, int yy);

/* le lon gan nhat (duong + am lich) trong `within` ngay toi: tra so ngay (0 = hom nay), -1 = khong co; *name = ten ngan */
int lunar_next_holiday(int dd, int mm, int yy, int within, const char **name);
/* am lich -> duong lich (thang thuong), tra nam duong lich */
int lunar_solar_of(int ld, int lm, int ly, int *dd, int *mm);

#endif
