// Prints the tone curve of films and what the HDR file makes of it. Usage: hdrtest ASSETS film... with film or film:scan:punch
#include "film.h"
int main(int c, char **a) {
    Film *f = film_open(a[1]); static float g[(HDR_HIGH - HDR_LOW) * HDR_STEPS];
    for (int i = 2; i < c; i++) {
        char p[512], *c1 = strchr(a[i], ':'), *c2 = c1 ? strchr(c1 + 1, ':') : 0; if (c1) *c1++ = 0; snprintf(p, sizeof p, "%s/stocks/%s.film", a[1], a[i]); FilmStock *s = stock_load(f, p); if (!s) return 1; if (c1) s->defaults.scan = (float)atof(c1); if (c2) s->defaults.punch = (float)atof(c2 + 1); double k = film_hdr(s, &s->defaults, g); printf("%s, print %+.1f stops, punch %.1f: takes over at %+.2f stops\n  light, stops from middle grey ", a[i], s->defaults.scan, s->defaults.punch, k);
        for (double L = -3; L <= 6; L += .5) printf("%6.1f", L);
        printf("\n  print, 1 = white              "); for (double L = -3; L <= 6; L += .5) printf("%6.2f", film_grey(s, &s->defaults, L));
        printf("\n  steepness of the print        "); for (double L = -3; L <= 6; L += .5) printf("%6.2f", 4 * log2(film_grey(s, &s->defaults, L + .125) / film_grey(s, &s->defaults, L - .125)));
        printf("\n  HDR file                      "); for (double L = -3; L <= 6; L += .5) printf("%6.2f", film_grey(s, &s->defaults, L) * g[(int)((L - HDR_LOW) * HDR_STEPS)]); printf("\n");
    }
    return 0;
}
