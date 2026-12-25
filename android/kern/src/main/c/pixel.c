/*
 * Schleifen über alle Pixel für Nativ.kt. Der Übersetzer macht daraus Vektorbefehle; in Kotlin dauern sie auf dem Handy ein
 * Vielfaches und heizen es auf. Jede Funktion muss exakt dasselbe liefern wie ihr Gegenstück in Kotlin (KernTest vergleicht
 * beide): deshalb kein -ffast-math und kein Zusammenziehen von Mal und Plus (-ffp-contract=off).
 */
#include <jni.h>
#include <math.h>
#include <stdint.h>
#include <string.h>

#define NAME(f) Java_app_ballistic_kern_Nativ_##f
#define HOLE(t, a) t *a = (*env)->GetPrimitiveArrayCritical(env, j##a, 0)
#define GIB(a) (*env)->ReleasePrimitiveArrayCritical(env, j##a, a, 0)
#define LASS(a) (*env)->ReleasePrimitiveArrayCritical(env, j##a, a, JNI_ABORT) /* nur gelesen */
#define BLOCK 64

typedef const uint8_t *restrict Ebene;

static inline int begrenzt(int x) { return x < 0 ? 0 : x > 255 ? 255 : x; }
static inline int betrag(int x) { return x < 0 ? -x : x; }
static inline int max(int a, int b) { return a > b ? a : b; }
static inline int min(int a, int b) { return a < b ? a : b; }

/* Wie Bewegung.anders für n <= BLOCK Pixel: aus[k] = 1, wo sich Rot, Grün oder Blau um mehr als s unterscheiden. */
static int anders(Ebene y1, Ebene u1, Ebene v1, Ebene y2, Ebene u2, Ebene v2, int n, int dy, int du, int dv, int s, uint8_t *restrict aus) {
    uint8_t grob = 0;
    for (int k = 0; k < n; k++) {
        uint8_t a = y1[k] > y2[k] ? y1[k] - y2[k] : y2[k] - y1[k];
        uint8_t b = u1[k] > u2[k] ? u1[k] - u2[k] : u2[k] - u1[k];
        uint8_t c = v1[k] > v2[k] ? v1[k] - v2[k] : v2[k] - v1[k];
        grob |= (uint8_t)((a > dy) | (b > du) | (c > dv));
    }
    if (!grob) { memset(aus, 0, n); return 0; }
    uint8_t da = 0;
    for (int k = 0; k < n; k++) {
        int c1 = 298 * (y1[k] - 16) + 128, d1 = u1[k] - 128, e1 = v1[k] - 128;
        int c2 = 298 * (y2[k] - 16) + 128, d2 = u2[k] - 128, e2 = v2[k] - 128;
        int r = betrag(begrenzt((c1 + 409 * e1) >> 8) - begrenzt((c2 + 409 * e2) >> 8));
        int g = betrag(begrenzt((c1 - 100 * d1 - 208 * e1) >> 8) - begrenzt((c2 - 100 * d2 - 208 * e2) >> 8));
        int b = betrag(begrenzt((c1 + 516 * d1) >> 8) - begrenzt((c2 + 516 * d2) >> 8));
        uint8_t x = (r > s) | (g > s) | (b > s);
        aus[k] = x;
        da |= x;
    }
    return da;
}

JNIEXPORT void JNICALL NAME(halb)(JNIEnv *env, jobject o, jbyteArray jq, jint bw, jbyteArray jz, jint w, jint h) {
    HOLE(uint8_t, q); HOLE(uint8_t, z);
    for (int r = 0; r < h; r++) {
        Ebene a = q + 2 * r * bw, b = a + bw;
        uint8_t *restrict aus = z + r * w;
        for (int x = 0; x < w; x++) aus[x] = (uint8_t)((a[2 * x] + a[2 * x + 1] + b[2 * x] + b[2 * x + 1] + 2) >> 2);
    }
    GIB(z); LASS(q);
}

/* Maske der Pixel, die sich vom Hintergrund unterscheiden (Spieler). */
JNIEXPORT void JNICALL NAME(vordergrund)(JNIEnv *env, jobject o, jbyteArray jy1, jbyteArray ju1, jbyteArray jv1, jbyteArray jy2, jbyteArray ju2,
                                         jbyteArray jv2, jbooleanArray junbekannt, jint n, jint dy, jint du, jint dv, jint s, jbyteArray jmaske) {
    HOLE(uint8_t, y1); HOLE(uint8_t, u1); HOLE(uint8_t, v1); HOLE(uint8_t, y2); HOLE(uint8_t, u2); HOLE(uint8_t, v2);
    HOLE(uint8_t, unbekannt); HOLE(uint8_t, maske);
    for (int i = 0; i < n; i += BLOCK) {
        int m = min(BLOCK, n - i);
        if (anders(y1 + i, u1 + i, v1 + i, y2 + i, u2 + i, v2 + i, m, dy, du, dv, s, maske + i))
            for (int k = i; k < i + m; k++) maske[k] &= !unbekannt[k];
    }
    GIB(maske); LASS(unbekannt); LASS(v2); LASS(u2); LASS(y2); LASS(v1); LASS(u1); LASS(y1);
}

/* still: so viele Prüfungen lang unverändert */
JNIEXPORT void JNICALL NAME(zaehleStill)(JNIEnv *env, jobject o, jbyteArray jy1, jbyteArray ju1, jbyteArray jv1, jbyteArray jy2, jbyteArray ju2,
                                         jbyteArray jv2, jint n, jint dy, jint du, jint dv, jint s, jshortArray jstill) {
    HOLE(uint8_t, y1); HOLE(uint8_t, u1); HOLE(uint8_t, v1); HOLE(uint8_t, y2); HOLE(uint8_t, u2); HOLE(uint8_t, v2);
    HOLE(int16_t, still);
    uint8_t t[BLOCK];
    for (int i = 0; i < n; i += BLOCK) {
        int m = min(BLOCK, n - i);
        anders(y1 + i, u1 + i, v1 + i, y2 + i, u2 + i, v2 + i, m, dy, du, dv, s, t);
        for (int k = 0; k < m; k++) still[i + k] = t[k] ? 0 : (int16_t)(still[i + k] + 1);
    }
    GIB(still); LASS(v2); LASS(u2); LASS(y2); LASS(v1); LASS(u1); LASS(y1);
}

/* fremd: so viele Prüfungen lang ununterbrochen anders als der Hintergrund */
JNIEXPORT void JNICALL NAME(zaehleFremd)(JNIEnv *env, jobject o, jbyteArray jmaske, jshortArray jfremd, jint n) {
    HOLE(uint8_t, maske); HOLE(int16_t, fremd);
    for (int i = 0; i < n; i++) { const int16_t k = fremd[i] < 30000 ? (int16_t)(fremd[i] + 1) : fremd[i]; fremd[i] = maske[i] ? k : 0; }
    GIB(fremd); LASS(maske);
}

/* ruhig: wie still gleich nach zaehleStill, aber ohne dass es der Schutz der Kästen später auf 0 setzt */
JNIEXPORT void JNICALL NAME(zaehleRuhig)(JNIEnv *env, jobject o, jshortArray jstill, jshortArray jruhig, jint n) {
    HOLE(int16_t, still); HOLE(int16_t, ruhig);
    for (int i = 0; i < n; i++) { const int16_t k = ruhig[i] < 30000 ? (int16_t)(ruhig[i] + 1) : ruhig[i]; ruhig[i] = still[i] ? k : 0; }
    GIB(ruhig); LASS(still);
}

/* Was schon lange anders ist als der Hintergrund und jetzt ruhig, gilt trotz Schutz als still. */
JNIEXPORT void JNICALL NAME(loese)(JNIEnv *env, jobject o, jshortArray jfremd, jshortArray jruhig, jshortArray jstill, jint n, jint lange, jint ab) {
    HOLE(int16_t, fremd); HOLE(int16_t, ruhig); HOLE(int16_t, still);
    const int16_t l = (int16_t)lange, a = (int16_t)ab;
    for (int i = 0; i < n; i++) still[i] = ((fremd[i] >= l) & (ruhig[i] >= a) & (still[i] < a)) ? a : still[i];
    GIB(still); LASS(ruhig); LASS(fremd);
}

/* Was lange genug still ist, wird Hintergrund. */
JNIEXPORT void JNICALL NAME(uebernimm)(JNIEnv *env, jobject o, jbyteArray jy1, jbyteArray ju1, jbyteArray jv1, jbyteArray jy2, jbyteArray ju2,
                                       jbyteArray jv2, jbooleanArray junbekannt, jshortArray jstill, jint n, jint ab) {
    HOLE(uint8_t, y1); HOLE(uint8_t, u1); HOLE(uint8_t, v1); HOLE(uint8_t, y2); HOLE(uint8_t, u2); HOLE(uint8_t, v2);
    HOLE(uint8_t, unbekannt); HOLE(int16_t, still);
    for (int i = 0; i < n; i++) if (still[i] >= ab) {
        y2[i] = y1[i]; u2[i] = u1[i]; v2[i] = v1[i];
        unbekannt[i] = 0;
        still[i] = (int16_t)ab;
    }
    GIB(still); GIB(unbekannt); GIB(v2); GIB(u2); GIB(y2); LASS(v1); LASS(u1); LASS(y1);
}

/* Ballfarbene Pixel des mittleren Bilds, die sich von beiden Nachbarn unterscheiden, um eins verbreitert in die Maske. */
JNIEXPORT void JNICALL NAME(ballstellen)(JNIEnv *env, jobject o, jbyteArray jy0, jbyteArray ju0, jbyteArray jv0, jbyteArray jy1, jbyteArray ju1,
                                         jbyteArray jv1, jbyteArray jy2, jbyteArray ju2, jbyteArray jv2, jint w, jint h, jint dy, jint du, jint dv,
                                         jint s, jbyteArray jmaske) {
    HOLE(uint8_t, y0); HOLE(uint8_t, u0); HOLE(uint8_t, v0); HOLE(uint8_t, y1); HOLE(uint8_t, u1); HOLE(uint8_t, v1);
    HOLE(uint8_t, y2); HOLE(uint8_t, u2); HOLE(uint8_t, v2); HOLE(uint8_t, maske);
    uint8_t a[BLOCK], b[BLOCK];
    memset(maske, 0, (size_t)w * h);
    for (int y = 0; y < h; y++) for (int x0 = 0; x0 < w; x0 += BLOCK) {
        int m = min(BLOCK, w - x0), i = y * w + x0;
        if (!anders(y1 + i, u1 + i, v1 + i, y0 + i, u0 + i, v0 + i, m, dy, du, dv, s, a)) continue;
        if (!anders(y1 + i, u1 + i, v1 + i, y2 + i, u2 + i, v2 + i, m, dy, du, dv, s, b)) continue;
        for (int k = 0; k < m; k++) {
            if (!(a[k] & b[k])) continue;
            int c = 298 * (y1[i + k] - 16) + 128, d = u1[i + k] - 128, e = v1[i + k] - 128;
            int g = begrenzt((c - 100 * d - 208 * e) >> 8);
            if (g <= 120 || g + 25 < begrenzt((c + 516 * d) >> 8) || g + 25 < begrenzt((c + 409 * e) >> 8)) continue;
            int x = x0 + k, l = max(0, x - 1), r = min(w - 1, x + 1);
            for (int q = max(0, y - 1); q <= min(h - 1, y + 1); q++) memset(maske + q * w + l, 1, r - l + 1);
        }
    }
    GIB(maske); LASS(v2); LASS(u2); LASS(y2); LASS(v1); LASS(u1); LASS(y1); LASS(v0); LASS(u0); LASS(y0);
}

static int leer(const uint8_t *restrict a, int n) {
    uint8_t x = 0;
    for (int i = 0; i < n; i++) x |= a[i];
    return !x;
}

/* Eine Zeile waagrecht um 2 und um 3 Pixel verbreitern (oder == 1) bzw. verschmälern; neben dem Bild zählt nichts. */
static void quer(const uint8_t *a, int w, int oder, uint8_t *restrict r2, uint8_t *restrict r3) {
    uint8_t p[8192 + 8];
    memset(p, !oder, 3); memcpy(p + 3, a, w); memset(p + 3 + w, !oder, 3);
    if (oder) for (int x = 0; x < w; x++) {
        r2[x] = p[x + 1] | p[x + 2] | p[x + 3] | p[x + 4] | p[x + 5];
        r3[x] = p[x] | r2[x] | p[x + 6];
    } else for (int x = 0; x < w; x++) {
        r2[x] = p[x + 1] & p[x + 2] & p[x + 3] & p[x + 4] & p[x + 5];
        r3[x] = p[x] & r2[x] & p[x + 6];
    }
}

/* Lücken schließen: mit einer 7er-Ellipse (halbe Breiten 0, 2, 3, 3, 3, 2, 0) verbreitern, dann ebenso verschmälern. */
JNIEXPORT void JNICALL NAME(schliesse)(JNIEnv *env, jobject o, jbyteArray jmaske, jbyteArray jdick, jint w, jint h) {
    HOLE(uint8_t, maske); HOLE(uint8_t, dick);
    uint8_t r2[8][8192], r3[8][8192];
    memset(dick, 0, (size_t)w * h);
    for (int y = 0; y < h; y++) {
        const uint8_t *a = maske + y * w;
        if (leer(a, w)) continue;
        quer(a, w, 1, r2[0], r3[0]);
        for (int dy = max(-3, -y); dy <= min(3, h - 1 - y); dy++) {
            const uint8_t *restrict q = betrag(dy) == 3 ? a : betrag(dy) == 2 ? r2[0] : r3[0];
            uint8_t *restrict z = dick + (y + dy) * w;
            for (int x = 0; x < w; x++) z[x] |= q[x];
        }
    }
    int bis = 0; /* so viele Zeilen sind schon waagrecht verschmälert; behalten werden die letzten acht */
    for (int y = 0; y < h; y++) {
        uint8_t *restrict z = maske + y * w;
        for (; bis <= min(h - 1, y + 2); bis++) quer(dick + bis * w, w, 0, r2[bis & 7], r3[bis & 7]);
        memcpy(z, dick + y * w, w);
        if (leer(z, w)) continue;
        for (int dy = max(-3, -y); dy <= min(3, h - 1 - y); dy++) {
            const int n = y + dy;
            const uint8_t *restrict q = betrag(dy) == 3 ? dick + n * w : betrag(dy) == 2 ? r2[n & 7] : r3[n & 7];
            for (int x = 0; x < w; x++) z[x] &= q[x];
        }
    }
    GIB(dick); GIB(maske);
}

/*
 * Zusammenhängende Flecken (8er-Nachbarschaft) ab der Stelle von, höchstens platz Stück; die Maske ist dort danach leer. Je Fleck fünf
 * Zahlen (x, y, Breite, Höhe, Fläche) und zwei Summen (x, y). In zahlen[5 * platz] steht, wo es weitergeht.
 */
JNIEXPORT jint JNICALL NAME(flecken)(JNIEnv *env, jobject o, jbyteArray jm, jint w, jint h, jintArray jstapel, jint von, jint platz, jintArray jzahlen, jlongArray jsummen) {
    HOLE(uint8_t, m); HOLE(int, stapel); HOLE(int, zahlen); HOLE(int64_t, summen);
    const int alle = w * h;
    int k = 0, i = von;
    while (i < alle && k < platz) {
        uint64_t z;
        if (i + 8 <= alle && (memcpy(&z, m + i, 8), !z)) { i += 8; continue; }
        if (!m[i]) { i++; continue; }
        int n = 0, x0 = w, x1 = 0, y0 = h, y1 = 0, fl = 0;
        int64_t sx = 0, sy = 0;
        stapel[n++] = i; m[i] = 0;
        while (n > 0) {
            const int j = stapel[--n], y = j / w, x = j - y * w;
            x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y);
            sx += x; sy += y; fl++;
            const int l = x > 0, r = x < w - 1;
            for (int q = max(0, y - 1); q <= min(h - 1, y + 1); q++) {
                uint8_t *p = m + q * w + x;
                if (l && p[-1]) { p[-1] = 0; stapel[n++] = q * w + x - 1; }
                if (p[0]) { p[0] = 0; stapel[n++] = q * w + x; }
                if (r && p[1]) { p[1] = 0; stapel[n++] = q * w + x + 1; }
            }
        }
        int *a = zahlen + 5 * k;
        a[0] = x0; a[1] = y0; a[2] = x1 - x0 + 1; a[3] = y1 - y0 + 1; a[4] = fl;
        summen[2 * k] = sx; summen[2 * k + 1] = sy;
        k++; i++;
    }
    zahlen[5 * platz] = min(i, alle);
    GIB(summen); GIB(zahlen); GIB(stapel); GIB(m);
    return k;
}

/* Erstes Byte ab von mit gesetztem Bit aus bits, sonst bis. Fast alles ist null, deshalb acht auf einmal. */
JNIEXPORT jint JNICALL NAME(naechstes)(JNIEnv *env, jobject o, jbyteArray jm, jint von, jint bis, jint bits) {
    HOLE(uint8_t, m);
    const uint64_t viele = 0x0101010101010101ull * (uint8_t)bits;
    int i = von;
    while (i < bis) {
        uint64_t x;
        if (i + 8 <= bis && (memcpy(&x, m + i, 8), (x & viele) == 0)) { i += 8; continue; }
        if (m[i] & bits) break;
        i++;
    }
    LASS(m);
    return min(i, bis);
}

/* Eine Farbebene bilinear verkleinern: erst zwei Zeilen mischen, dann je zwei Spalten. */
static void mische(const uint8_t *q, int breite, int oben, int unten, int gy, uint16_t *restrict t) {
    const uint8_t *restrict a = q + oben * breite, *restrict b = q + unten * breite;
    for (int x = 0; x < breite; x++) t[x] = (uint16_t)((256 - gy) * a[x] + gy * b[x]);
}

JNIEXPORT void JNICALL NAME(netzeingabe)(JNIEnv *env, jobject o, jbyteArray jy, jbyteArray ju, jbyteArray jv, jint w, jint h, jintArray jsa, jintArray jsb,
                                         jintArray jsg, jintArray jza, jintArray jzb, jintArray jzg, jint bz, jint hz, jbyteArray jz) {
    HOLE(uint8_t, y); HOLE(uint8_t, u); HOLE(uint8_t, v); HOLE(int, sa); HOLE(int, sb); HOLE(int, sg); HOLE(int, za); HOLE(int, zb); HOLE(int, zg);
    HOLE(uint8_t, z);
    const int n = bz * hz, wc = w / 2, c_max = wc - 1, cz_max = h / 2 - 1;
    uint16_t ty[8192], tu[4096], tv[4096]; /* siehe Nativ.BREIT */
    int hell[1024], du[1024], dv[1024]; /* bz ist 512 */
    for (int r = 0; r < hz; r++) {
        uint8_t *restrict rot = z + r * bz, *restrict gruen = rot + n, *restrict blau = gruen + n;
        if (za[r] < 0) { memset(rot, 0, bz); memset(gruen, 0, bz); memset(blau, 0, bz); continue; }
        mische(y, w, za[r], zb[r], zg[r], ty);
        mische(u, wc, min(za[r] >> 1, cz_max), min(zb[r] >> 1, cz_max), zg[r], tu);
        mische(v, wc, min(za[r] >> 1, cz_max), min(zb[r] >> 1, cz_max), zg[r], tv);
        for (int x = 0; x < bz; x++) {
            if (sa[x] < 0) { hell[x] = 16; du[x] = dv[x] = 0; continue; } /* neben dem Bild: schwarz */
            const int g = sg[x], l = min(sa[x] >> 1, c_max), m = min(sb[x] >> 1, c_max);
            hell[x] = ((256 - g) * ty[sa[x]] + g * ty[sb[x]] + 32768) >> 16;
            du[x] = (((256 - g) * tu[l] + g * tu[m] + 32768) >> 16) - 128;
            dv[x] = (((256 - g) * tv[l] + g * tv[m] + 32768) >> 16) - 128;
        }
        for (int x = 0; x < bz; x++) {
            const int c = 298 * (hell[x] - 16) + 128;
            rot[x] = (uint8_t)begrenzt((c + 409 * dv[x]) >> 8);
            gruen[x] = (uint8_t)begrenzt((c - 100 * du[x] - 208 * dv[x]) >> 8);
            blau[x] = (uint8_t)begrenzt((c + 516 * du[x]) >> 8);
        }
    }
    GIB(z); LASS(zg); LASS(zb); LASS(za); LASS(sg); LASS(sb); LASS(sa); LASS(v); LASS(u); LASS(y);
}

/* Summe jedes zweiten Pixels in s x s großen Feldern. */
JNIEXPORT void JNICALL NAME(felder)(JNIEnv *env, jobject o, jbyteArray jq, jint w, jint s, jintArray jz, jint bz, jint hz) {
    HOLE(uint8_t, q); HOLE(int, z);
    uint16_t t[8192];
    for (int r = 0; r < hz; r++) {
        int *restrict aus = z + r * bz;
        memset(t, 0, sizeof t);
        for (int y = r * s; y < (r + 1) * s; y += 2) { Ebene a = q + y * w; for (int x = 0; x < bz * s; x++) t[x] += a[x]; }
        for (int c = 0; c < bz; c++) { int g = 0; for (int x = c * s; x < (c + 1) * s; x += 2) g += t[x]; aus[c] = g; }
    }
    GIB(z); LASS(q);
}

/* Mittel über 4 x 4 Pixel, mal s. */
JNIEXPORT void JNICALL NAME(verkleinere)(JNIEnv *env, jobject o, jbyteArray jq, jint bw, jfloat s, jfloatArray jz, jint w, jint h) {
    HOLE(uint8_t, q); HOLE(float, z);
    uint16_t t[8192];
    for (int y = 0; y < h; y++) {
        Ebene a = q + 4 * y * bw, b = a + bw, c = b + bw, d = c + bw;
        float *restrict aus = z + y * w;
        for (int x = 0; x < 4 * w; x++) t[x] = (uint16_t)(a[x] + b[x] + c[x] + d[x]);
        for (int x = 0; x < w; x++) aus[x] = (float)(t[4 * x] + t[4 * x + 1] + t[4 * x + 2] + t[4 * x + 3]) * s;
    }
    GIB(z); LASS(q);
}

/* Mittel über 13 x 13 Felder abziehen, am Rand wiederholt (Stufe.ohneMittel). z: Zwischenspeicher so groß wie das Bild. */
JNIEXPORT void JNICALL NAME(ohneMittel)(JNIEnv *env, jobject o, jfloatArray ja, jfloatArray jz, jfloatArray jaus, jint w, jint h) {
    HOLE(float, a); HOLE(float, z); HOLE(float, aus);
    enum { R = 6 };
    for (int y = 0; y < h; y++) {
        const float *restrict q = a + y * w;
        float *restrict t = z + y * w, s = 0;
        for (int k = -R; k <= R; k++) s += q[max(0, min(k, w - 1))];
        for (int x = 0; x < w; x++) { t[x] = s; s += q[min(x + R + 1, w - 1)] - q[max(x - R, 0)]; }
    }
    float s[8192];
    memset(s, 0, sizeof s);
    for (int k = -R; k <= R; k++) { const float *restrict t = z + max(0, min(k, h - 1)) * w; for (int x = 0; x < w; x++) s[x] += t[x]; }
    for (int y = 0; y < h; y++) {
        const float *restrict q = a + y * w, *restrict unten = z + min(y + R + 1, h - 1) * w, *restrict oben = z + max(y - R, 0) * w;
        float *restrict t = aus + y * w;
        for (int x = 0; x < w; x++) { t[x] = q[x] - s[x] / 169.0f; s[x] += unten[x] - oben[x]; }
    }
    GIB(aus); GIB(z); LASS(a);
}

/* Helligkeit und Steigungen an der Stelle (u, v) wie Bezugsbild.werte; 0 außerhalb. */
static inline float steil_x(const float *d, int w, int x, int o) { return x == 0 ? d[o + 1] - d[o] : x == w - 1 ? d[o] - d[o - 1] : (d[o + 1] - d[o - 1]) / 2.0f; }
static inline float steil_y(const float *d, int w, int h, int y, int o) { return y == 0 ? d[o + w] - d[o] : y == h - 1 ? d[o] - d[o - w] : (d[o + w] - d[o - w]) / 2.0f; }

static inline int werte(const float *d, int w, int h, double u, double v, float *restrict aus) {
    if (!(u >= 0 && v >= 0 && u < w - 1 && v < h - 1)) return 0;
    const int x = (int)u, y = (int)v, o = y * w + x, o2 = o + w;
    const float p = (float)(u - x), q = (float)(v - y);
    aus[0] = (d[o] * (1 - p) + d[o + 1] * p) * (1 - q) + (d[o2] * (1 - p) + d[o2 + 1] * p) * q;
    aus[1] = (steil_x(d, w, x, o) * (1 - p) + steil_x(d, w, x + 1, o + 1) * p) * (1 - q) + (steil_x(d, w, x, o2) * (1 - p) + steil_x(d, w, x + 1, o2 + 1) * p) * q;
    aus[2] = (steil_y(d, w, h, y, o) * (1 - p) + steil_y(d, w, h, y, o + 1) * p) * (1 - q) + (steil_y(d, w, h, y + 1, o2) * (1 - p) + steil_y(d, w, h, y + 1, o2 + 1) * p) * q;
    return 1;
}

/* Die k-kleinste Zahl; ordnet a um. */
static double kte(double *a, int n, int k) {
    int l = 0, r = n - 1;
    while (l < r) {
        const double p = a[(l + r) / 2];
        int i = l, j = r;
        while (i <= j) {
            while (a[i] < p) i++;
            while (p < a[j]) j--;
            if (i <= j) { const double t = a[i]; a[i] = a[j]; a[j] = t; i++; j--; }
        }
        if (k <= j) r = j; else if (k >= i) l = i; else break;
    }
    return a[k];
}

static double mitte(double *a, int n) {
    const double b = kte(a, n, n / 2);
    if (n % 2) return b;
    double c = a[0]; /* links davon liegt nichts Größeres */
    for (int i = 1; i < n / 2; i++) if (a[i] > c) c = a[i];
    return 0.5 * (c + b);
}

/* Richtungen (x, y) drehen: a, c danach, u, v im Vollbild ohne Objektivfehler. */
static void blicke(const double *restrict x, const double *restrict y, int n, const double *restrict m, double f, double bw, double bh,
                   double *restrict a, double *restrict c, double *restrict u, double *restrict v) {
    const double m0 = m[0], m1 = m[1], m2 = m[2], m3 = m[3], m4 = m[4], m5 = m[5], m6 = m[6], m7 = m[7], m8 = m[8];
    for (int i = 0; i < n; i++) {
        const double z = m6 * x[i] + m7 * y[i] + m8;
        a[i] = (m0 * x[i] + m1 * y[i] + m2) / z; c[i] = (m3 * x[i] + m4 * y[i] + m5) / z;
        u[i] = f * a[i] + bw / 2.0; v[i] = f * c[i] + bh / 2.0;
    }
}

/* Linse.verzerre mit 6 Runden für n <= BLOCK Punkte. */
static void verzerre(int n, double cx, double cy, double r2, double k1, double k2, double *restrict u, double *restrict v) {
    double e[BLOCK], g[BLOCK], s[BLOCK], t[BLOCK];
    for (int i = 0; i < n; i++) { s[i] = e[i] = u[i] - cx; t[i] = g[i] = v[i] - cy; }
    for (int k = 0; k < 6; k++) for (int i = 0; i < n; i++) {
        const double p = (s[i] * s[i] + t[i] * t[i]) / r2, l = 1 + k1 * p + k2 * p * p;
        s[i] = e[i] / l; t[i] = g[i] / l;
    }
    for (int i = 0; i < n; i++) { u[i] = cx + s[i]; v[i] = cy + t[i]; }
}

/*
 * Vergleichspunkte (wert, x, y) mit der Drehung m im Bild d (w x h, verkleinert um maße[0]) nachschlagen, siehe Bezugsbild.fein.
 * maße: Verkleinerung, Brennweite, Breite, Höhe des Vollbilds, k1, k2, 1 = mit Linse. Ergebnis: Zahl der sichtbaren Punkte. schritt: in aus
 * die Gleichung für die beste kleine Drehung (9 + 3 Zahlen), sonst in aus[0] die Ähnlichkeit. Unter 30 Punkten bleibt aus leer.
 */
JNIEXPORT jint JNICALL NAME(passe)(JNIEnv *env, jobject o, jfloatArray jwert, jdoubleArray jx, jdoubleArray jy, jint n, jfloatArray jd, jint w, jint h,
                                   jdoubleArray jmasse, jdoubleArray jm, jboolean schritt, jdoubleArray jaus) {
    HOLE(float, wert); HOLE(double, x); HOLE(double, y); HOLE(float, d); HOLE(double, masse); HOLE(double, m); HOLE(double, aus);
    const double q = masse[0], f = masse[1], bw = masse[2], bh = masse[3], k1 = masse[4], k2 = masse[5];
    const double cx = bw / 2.0, cy = bh / 2.0, r2 = cx * cx + cy * cy, fq = f / q;
    float hell[4096][3], soll[4096]; /* siehe Nativ.PUNKTE */
    double px[4096], py[4096], b[4096];
    int zahl = 0;
    for (int ab = 0; ab < n; ab += BLOCK) { /* in Blöcken, damit der Übersetzer die Linse in Vektorbefehlen rechnet */
        const int nb = min(BLOCK, n - ab);
        double a[BLOCK], c[BLOCK], u[BLOCK], v[BLOCK];
        blicke(x + ab, y + ab, nb, m, f, bw, bh, a, c, u, v);
        if (masse[6] != 0) verzerre(nb, cx, cy, r2, k1, k2, u, v);
        for (int i = 0; i < nb; i++) {
            if (!werte(d, w, h, u[i] / q - 0.5, v[i] / q - 0.5, hell[zahl])) continue;
            px[zahl] = a[i]; py[zahl] = c[i]; soll[zahl] = wert[ab + i]; zahl++;
        }
    }
    if (zahl >= 30 && schritt) {
        for (int i = 0; i < zahl; i++) b[i] = fabs((double)(hell[i][0] - soll[i]));
        const double stufe = 1.5 * (1.4826 * mitte(b, zahl) + 1.0);
        memset(aus, 0, 12 * sizeof(double));
        for (int i = 0; i < zahl; i++) {
            const double e = hell[i][0] - soll[i], g = 1 + (e / stufe) * (e / stufe), gew = 1 / (g * g), u = px[i], v = py[i], ix = hell[i][1], iy = hell[i][2];
            const double j[3] = {-ix * fq * u * v - iy * fq * (1 + v * v), ix * fq * (1 + u * u) + iy * fq * u * v, -ix * fq * v + iy * fq * u};
            for (int c = 0; c < 3; c++) { for (int k = 0; k < 3; k++) aus[3 * c + k] += gew * j[c] * j[k]; aus[9 + c] -= gew * j[c] * e; }
        }
    } else if (zahl >= 30) {
        double ma = 0, mb = 0, ab = 0, aa = 0, bb = 0;
        for (int i = 0; i < zahl; i++) { ma += soll[i]; mb += hell[i][0]; }
        ma /= zahl; mb /= zahl;
        for (int i = 0; i < zahl; i++) { const double s = soll[i] - ma, t = hell[i][0] - mb; ab += s * t; aa += s * s; bb += t * t; }
        aus[0] = ab / sqrt(aa * bb + 1e-9);
    }
    GIB(aus); LASS(m); LASS(masse); LASS(d); LASS(y); LASS(x); LASS(wert);
    return zahl;
}

/* Eine Bildebene aus dem Decoder dicht gepackt übernehmen; quer: Abstand der Pixel in der Quelle. */
JNIEXPORT void JNICALL NAME(ebene)(JNIEnv *env, jobject o, jobject puffer, jint ab, jint zeile, jint quer, jbyteArray jz, jint w, jint h) {
    const uint8_t *q = (const uint8_t *)(*env)->GetDirectBufferAddress(env, puffer) + ab;
    HOLE(uint8_t, z);
    for (int y = 0; y < h; y++, q += zeile) {
        uint8_t *restrict aus = z + y * w;
        if (quer == 1) memcpy(aus, q, w);
        else if (quer == 2) { for (int x = 0; x < w; x++) aus[x] = q[2 * x]; }
        else for (int x = 0; x < w; x++) aus[x] = q[x * quer];
    }
    GIB(z);
}
