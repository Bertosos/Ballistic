/*
 * Schleifen über alle Pixel für Nativ.kt. Der Übersetzer macht daraus Vektorbefehle; in Kotlin dauern sie auf dem Handy ein
 * Vielfaches und heizen es auf. Jede Funktion muss exakt dasselbe liefern wie ihr Gegenstück in Kotlin (KernTest vergleicht
 * beide): deshalb kein -ffast-math und kein Zusammenziehen von Mal und Plus (-ffp-contract=off).
 */
#include <jni.h>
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

/* Lücken schließen: mit einer 7er-Ellipse verbreitern, dann ebenso verschmälern. */
JNIEXPORT void JNICALL NAME(schliesse)(JNIEnv *env, jobject o, jbyteArray jmaske, jbyteArray jdick, jint w, jint h) {
    static const int BREITE[] = {0, 2, 3, 3, 3, 2, 0};
    HOLE(uint8_t, maske); HOLE(uint8_t, dick);
    memset(dick, 0, (size_t)w * h);
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
        if (!maske[y * w + x]) continue;
        for (int dy = max(-3, -y); dy <= min(3, h - 1 - y); dy++) {
            int r = BREITE[dy + 3], a = max(0, x - r);
            memset(dick + (y + dy) * w + a, 1, min(w - 1, x + r) + 1 - a);
        }
    }
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
        int voll = dick[y * w + x];
        for (int dy = max(-3, -y); voll && dy <= min(3, h - 1 - y); dy++) {
            int r = BREITE[dy + 3];
            for (int p = max(0, x - r); p <= min(w - 1, x + r); p++) if (!dick[(y + dy) * w + p]) { voll = 0; break; }
        }
        maske[y * w + x] = (uint8_t)voll;
    }
    GIB(dick); GIB(maske);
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
