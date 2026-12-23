"""Ereigniserkennung als globale Suche: der ganze Ballwechsel wird auf einmal erklärt, nicht Stück für Stück.

Idee: Zwischen zwei Ereignissen fliegt der Ball auf einem 3D-Bogen (Schwerkraft, Luftwiderstand, Spin). Jeder Bogen
hängt an einem Aufsprung, denn dort ist die Höhe bekannt. Gesucht ist die Folge
    Schlag -> Aufsprung (andere Seite) -> Schlag -> Aufsprung -> ...
mit den kleinsten Gesamtkosten aus
  - Abstand der Ballpunkte vom Bogen (robust, in Einheiten des erwarteten Rauschens),
  - Stetigkeit am Schlag: Bogen nach dem Aufsprung und Bogen zum nächsten Aufsprung treffen sich in 3D,
  - Vorwissen (Tempo, Absprungverhalten, Treffpunkt beim Spieler, Zeitabstände) als weiche Strafen,
  - einer festen Strafe je Ballpunkt, den kein Ballwechsel erklärt (Auftippen, Zuspielen).
Es gibt keinen "Anker", ohne den ein Punkt leer bliebe; ein schwacher Aufsprung wird durch seine Nachbarn gestützt.

Alle Bögen (Aufsprung-Kandidat x mögliche Schlagzeit) werden gemeinsam mit numpy angepasst (Gauß-Newton), danach
findet dynamische Programmierung die beste Folge. Bekannte Grenze: Volleys (Schlag ohne Aufsprung davor)."""
import numpy as np

from ballistic.court import BALL_RADIUS
from ballistic.physics import CD, G, K_AIR
from ballistic.trajectory import fit_anchored

# Kosten in Einheiten von -log(Wahrscheinlichkeit)
C_IDLE = 2.2       # je sichtbarem Ballpunkt ohne Erklärung
CAP = 9.0          # Deckel für einen einzelnen Ballpunkt (r²/σ²)
C_BOUNCE, C_HIT, C_START = 1.5, 1.5, 8.0
C_RESTART, T_PAUSE = 12.0, 2.0  # zwischen zwei Punkten liegen Sekunden: Neubeginn direkt nach einem Kettenende ist teuer
C_SKIP = 5.0        # Aufsprung auf der anderen Seite nicht gesehen (Lücke): Kette läuft trotzdem weiter
C_IDLE_SKIP = 1.8   # Ballpunkte in so einer Lücke
T_SKIP = (0.9, 2.6)  # Schlag -> Schlag, wenn der Aufsprung dazwischen fehlt [s]
C_MISS = 0.08      # je Bild ohne Ball innerhalb eines Bogens
T_IN = (0.22, 2.0)   # Flugzeit Schlag -> Aufsprung [s]
T_OUT = (0.03, 1.25)  # Aufsprung -> Schlag [s]


def side_name(s): return 'near' if s < 0 else 'far'


# ---------------------------------------------------------------- Bögen im Stapel anpassen
def _arc_paths(p0, v, cl, tau):
    """Flugbahnen durch p0 (A,3) mit v (A,3), Spin cl (A,) zu den Zeiten tau (A,J) (gleiches Vorzeichen, |tau| steigt).
    Rückgabe: P (A,J,3), Magnus-Wegablage je Spin-Einheit M (A,J,3), Widerstands-Faktor beta (A,J)."""
    A, J = tau.shape
    P = np.empty((A, J, 3)); M = np.empty((A, J, 3)); beta = np.empty((A, J))
    p = p0.copy(); vel = v.copy(); mv = np.zeros_like(p); mp = np.zeros_like(p); dv = np.zeros_like(p); dp = np.zeros_like(p)
    v2 = np.maximum((v * v).sum(1), 1.0); last = np.zeros(A)

    def acc(u):
        s = np.sqrt((u * u).sum(1)); h = np.sqrt(u[:, 0] ** 2 + u[:, 1] ** 2) + 1e-9
        drag = -(K_AIR * CD * s)[:, None] * u
        km = K_AIR * s; bx, by = -u[:, 1] / h, u[:, 0] / h
        mag = np.stack([km * by * u[:, 2], -km * bx * u[:, 2], km * (bx * u[:, 1] - by * u[:, 0])], 1)
        return drag, mag
    for j in range(J):
        h = (tau[:, j] - last)[:, None]; last = tau[:, j]
        d1, m1 = acc(vel); a1 = d1 + cl[:, None] * m1; a1[:, 2] -= G
        vm = vel + 0.5 * h * a1
        d2, m2 = acc(vm); a2 = d2 + cl[:, None] * m2; a2[:, 2] -= G
        p = p + h * vm; vel = np.clip(vel + h * a2, -90, 90)
        dp = dp + h * (dv + 0.5 * h * d1); dv = dv + h * d2
        mp = mp + h * (mv + 0.5 * h * m1); mv = mv + h * m2
        P[:, j] = p; M[:, j] = mp; beta[:, j] = (dp * v).sum(1) / v2
    return P, M, beta


def fit_arcs(cam, fps, uv, sig, tb, anchor_uv, anchor_sig, direction, t_max, iters=5, chunk=60):
    """Für jeden Aufsprung-Kandidaten (Zeit tb, Bildpunkt) und jede Bogenlänge k den Bogen anpassen.

    direction -1: Anflug (Bilder vor tb), +1: Absprung. Bogen k enthält die k Bilder neben dem Aufsprung; der
    zugehörige Schlag liegt auf dem Bild direkt danach. Unbekannt: Bodenpunkt (2), Geschwindigkeit (3), Spin (1)."""
    n = len(uv); B = len(tb); J = int(round(t_max * fps)); q = max(1, int(round(fps / 30.0)))
    ks = np.arange(q, J, q); K = len(ks); fb = tb * fps
    first = np.floor(fb - 1e-6) if direction < 0 else np.ceil(fb + 1e-6)
    first = first + direction * (abs(first - fb) < 0.3)  # Bild praktisch auf dem Aufsprung: zählt zum Ankerpunkt
    frames = (first[:, None] + direction * np.arange(J)[None]).astype(int)
    ok = (frames >= 0) & (frames < n); fr = np.clip(frames, 0, n - 1)
    obs = uv[fr]; vis = ok & ~np.isnan(obs[..., 0]); obs = np.nan_to_num(obs); s_obs = np.nan_to_num(sig[fr], nan=3.0)
    tau_all = frames / fps - tb[:, None]
    g0 = cam.backproject_to_height(anchor_uv, BALL_RADIUS); trav = np.sign(g0[:, 1])  # Flugrichtung: zum Spieler dieser Seite
    out = dict(side=trav, cost=np.full((B, K), np.inf), v=np.zeros((B, K, 3)), p_hit=np.full((B, K, 3), np.nan), pb=np.zeros((B, K, 3)),
               cl=np.zeros((B, K)), nobs=np.zeros((B, K), int), ks=ks, frames=frames, hit_frame=frames[:, ks])
    if direction < 0: mu, sd = np.array([0, 19.0, -6.0]), np.array([4.5, 9.0, 3.0])  # y, z unten je Flugzeit
    else: mu, sd = np.array([0, 11.5, 4.5]), np.array([3.5, 5.0, 2.0])
    Pm = cam.P; win = np.arange(J)[None, :] < ks[:, None]  # (K,J)
    for a in range(0, B, chunk):
        b = np.arange(a, min(B, a + chunk)); nb = len(b); A = nb * K
        rep = np.repeat(b, K); tau = tau_all[rep]
        W0 = (vis[b][:, None, :] & win[None]).reshape(A, J)
        m0 = np.tile(mu, (A, 1)); sd0 = np.tile(sd, (A, 1))
        if direction < 0:  # Flugzeit T bekannt -> Landetempo grob bekannt (Schlag nahe der Grundlinie, ~1 m hoch)
            T = np.maximum(-tau[np.arange(A), np.minimum(np.tile(ks, nb), J - 1)], 0.15)
            m0[:, 1] = np.minimum(0.8 * (abs(g0[rep, 1]) + 11.5) / T, 42); sd0[:, 1] = 2.0 + 0.3 * m0[:, 1]
            m0[:, 2] = -np.clip(0.9 * (0.5 * G * T + 1.0 / T), 3.5, 11); sd0[:, 2] = 2.2
        m0[:, 1] *= trav[rep]
        x = np.c_[g0[rep], m0, np.full(A, 0.05)]
        prior_mu = np.c_[m0, np.full(A, 0.05)]; prior_w = np.c_[1 / sd0, np.full(A, 1 / 0.12)]
        O = obs[rep]; S = s_obs[rep]; an = anchor_uv[rep]; sa = anchor_sig[rep]

        def predict(x):
            p0 = np.c_[x[:, :2], np.full(A, BALL_RADIUS)]
            P, M, beta = _arc_paths(p0, x[:, 2:5], x[:, 5], tau)
            h = P @ Pm[:, :3].T + Pm[:, 3]; dep = np.maximum(h[..., 2], 0.3)
            uvp = h[..., :2] / dep[..., None]; r = (O - uvp) / S[..., None]
            h0 = p0 @ Pm[:, :3].T + Pm[:, 3]; uv0 = h0[:, :2] / h0[:, 2:3]
            return P, M, beta, dep, uvp, r, h0, uv0

        for it in range(iters):
            P, M, beta, dep, uvp, r, h0, uv0 = predict(x)
            r2 = np.clip((r * r).sum(-1), 0, 1e8); w = W0 / (1 + r2 / (CAP if it > 1 else 400.0))
            # Ableitung Bild nach Ort (2x3), Ort nach Unbekannten
            D = (Pm[None, None, :2, :3] - uvp[..., None] * Pm[None, None, 2:3, :3]) / (dep * S)[..., None, None]
            c = (tau + 2 * beta)[..., None, None]
            Jm = np.concatenate([D[..., :2], D * c, (D @ M[..., None])], -1)  # (A,J,2,6)
            Jw = Jm * w[..., None, None]
            H = np.einsum('ajki,ajkl->ail', Jw, Jm, optimize=True); g = np.einsum('ajki,ajk->ai', Jw, r, optimize=True)
            D0 = (Pm[None, :2, :2] - uv0[..., None] * Pm[None, 2:3, :2]) / (h0[:, 2:3] * sa[:, None])[..., None]
            r0 = (an - uv0) / sa[:, None]
            H[:, :2, :2] += np.einsum('aki,akl->ail', D0, D0); g[:, :2] += np.einsum('aki,ak->ai', D0, r0)
            H[:, [2, 3, 4, 5], [2, 3, 4, 5]] += prior_w ** 2
            g[:, 2:] += prior_w ** 2 * (prior_mu - x[:, 2:])
            H[:, range(6), range(6)] *= 1.0 + 1e-6
            dx = np.linalg.solve(H, g[..., None])[..., 0]
            dx[:, 2:5] = np.clip(dx[:, 2:5], -12, 12); dx[:, :2] = np.clip(dx[:, :2], -3, 3); dx[:, 5] = np.clip(dx[:, 5], -.3, .3)
            x = x + dx; x[:, 2:5] = np.clip(x[:, 2:5], -65, 65); x[:, 5] = np.clip(x[:, 5], -.5, .5)
        P, M, beta, dep, uvp, r, h0, uv0 = predict(x)
        r2 = np.minimum((r * r).sum(-1), CAP)
        under = np.clip(-0.02 - P[..., 2], 0, 1) * win[np.tile(np.arange(K), nb)]  # Bogen darf nicht unter den Boden
        cost = 0.5 * (r2 * W0).sum(1) + 0.5 * np.minimum((((x[:, 2:] - prior_mu) * prior_w) ** 2).sum(1), 60)
        cost += 0.5 * np.minimum((((an - uv0) / sa[:, None]) ** 2).sum(1), 60) + 20 * under.max(1)
        cost += C_MISS * (win[np.tile(np.arange(K), nb)] & ~vis[rep]).sum(1)
        if direction < 0:  # Schlag -> Aufsprung muss übers Netz gehen (Netzbälle sind keine Ballwechsel)
            P = np.concatenate([np.c_[x[:, :2], np.full(A, BALL_RADIUS)][:, None], P], 1)  # Aufsprungpunkt voranstellen
            y = P[..., 1] * trav[rep][:, None]; cr = (y[:, :-1] > 0) & (y[:, 1:] <= 0); jc = cr.argmax(1); a_ = np.arange(A)
            y0, y1 = y[a_, jc], y[a_, jc + 1]; fr_ = np.where(cr.any(1), y0 / np.where(abs(y0 - y1) < 1e-9, 1, y0 - y1), 0)
            zn = P[a_, jc, 2] + fr_ * (P[a_, jc + 1, 2] - P[a_, jc, 2]); has = cr.any(1) & (jc < np.tile(ks, nb))
            P = P[:, 1:]
            cost += np.where(has, 0.5 * np.clip((0.95 - zn) / 0.12, 0, 10) ** 2, 0)
        cost += 0.5 * np.clip((3.0 - abs(x[:, 1])) / 1.2, 0, 3) ** 2  # Aufsprung direkt am Netz ist selten
        bad = (np.sign(x[:, 3]) != trav[rep]) | (x[:, 1] * trav[rep] < 0.5) | ((x[:, 4] > 0) if direction < 0 else (x[:, 4] < 0.3))
        cost[bad] = np.inf
        kk = np.tile(ks, nb); hp = P[np.arange(A), np.minimum(kk, J - 1)]
        valid = ok[b][:, ks].reshape(-1); cost[~valid] = np.inf
        out['cost'][b] = cost.reshape(nb, K); out['v'][b] = x[:, 2:5].reshape(nb, K, 3); out['cl'][b] = x[:, 5].reshape(nb, K)
        out['p_hit'][b] = hp.reshape(nb, K, 3); out['pb'][b] = np.c_[x[:, :2], np.full(A, BALL_RADIUS)].reshape(nb, K, 3)
        out['nobs'][b] = W0.sum(1).reshape(nb, K)
    return out


# ---------------------------------------------------------------- Aufsprung-Kandidaten
def _local_line(uv, f, side, fps, span=0.17, need=2):
    """Gerade/Parabel durch die nächsten Punkte einer Seite von f; gibt (Ort bei f, Steigung/Bild, Abstand, Anzahl)."""
    w = max(4, int(round(span * fps)))
    j = np.arange(int(np.floor(f - 1e-6)) - w + 1, int(np.floor(f - 1e-6)) + 1) if side < 0 else np.arange(int(np.ceil(f + 1e-6)), int(np.ceil(f + 1e-6)) + w)
    j = j[(j >= 0) & (j < len(uv))]; j = j[~np.isnan(uv[j, 0])]
    if len(j) < need: return None
    j = j[np.argsort(abs(j - f))][:max(4, int(0.14 * fps))]; d = j - f
    deg = 2 if len(j) >= 4 and np.ptp(d) >= 3 else 1
    A = np.vander(d, deg + 1); ww = 1.0 / (1 + (d / (0.1 * fps)) ** 2)
    c, *_ = np.linalg.lstsq(A * ww[:, None], uv[j] * ww[:, None], rcond=None)
    A1 = np.vander(d, 2); c1, *_ = np.linalg.lstsq(A1 * ww[:, None], uv[j] * ww[:, None], rcond=None)
    pos = c[-1] if abs(d).min() <= 1.5 else c1[-1]
    return pos, c1[0], abs(d).min(), len(j)


def bounce_candidates(cam, uv, fps, px_per_m, lo, hi, min_jump=1.0):
    """Stellen, an denen die Bildbahn nach oben abknickt (jeder Aufsprung tut das), plus Ränder von Lücken."""
    grid = np.arange(lo + 1, hi, 0.5); J = np.zeros(len(grid)); info = [None] * len(grid)
    for g, f in enumerate(grid):
        L = _local_line(uv, f, -1, fps); R = _local_line(uv, f, +1, fps)
        if L is None and R is None: continue
        if L is not None and R is not None:
            jump = (L[1][1] - R[1][1]) * fps  # px/s nach oben
            mism = np.linalg.norm(L[0] - R[0]); pos = (L[0] / (1 + L[2]) + R[0] / (1 + R[2])) / (1 / (1 + L[2]) + 1 / (1 + R[2]))
            sp = 0.5 * (np.linalg.norm(L[1]) + np.linalg.norm(R[1]))
            if mism > 12 + 0.8 * sp: continue
            J[g] = jump / px_per_m(cam, pos, BALL_RADIUS); info[g] = (pos, 1.5 + 0.05 * sp + 0.3 * mism + 1.0 * max(L[2], R[2]))
        else:
            X = L or R
            if X[2] > 3 or X[3] < 3: continue
            info[g] = (X[0], 3.0 + 0.1 * np.linalg.norm(X[1]) * (1 + X[2])); J[g] = min_jump
    keep = set()
    for g in range(len(grid)):
        if info[g] is None or J[g] < min_jump: continue
        nb = J[max(0, g - 3):g + 4]
        if J[g] >= nb.max() - 1e-9 or J[g] >= 4.0 and J[g] >= 0.75 * nb.max():
            for d in (-2, 0, 2) if J[g] < 4.0 else (-2, -1, 0, 1, 2):
                if 0 <= g + d < len(grid) and info[g + d] is not None: keep.add(g + d)
    f = []; P = []; S = []
    for g in sorted(keep):
        x, y = cam.backproject_to_height([info[g][0]], BALL_RADIUS)[0]
        if abs(x) > 8.5 or not 0.5 < abs(y) < 17.5 or cam.depth([[x, y, 0]])[0] < 0.5: continue
        f.append(grid[g]); P.append(info[g][0]); S.append(info[g][1])
    return np.array(f), np.array(P).reshape(-1, 2), np.array(S)


# ---------------------------------------------------------------- Vorwissen
def _hit_prior(p, serve=False):
    """Strafe für den Treffpunkt: beim Spieler (y ~ Grundlinie), in schlagbarer Höhe."""
    y = abs(p[..., 1]); z = p[..., 2]
    if serve: c = ((y - 11.9) / 1.2) ** 2 + ((z - 2.6) / 0.5) ** 2
    else: c = (np.where(y < 12.5, (y - 12.5) / 3.5, (y - 12.5) / 2.0)) ** 2 + np.where(z > 1.0, (z - 1.0) / 0.7, (z - 1.0) / 0.55) ** 2
    c = c + np.where(abs(p[..., 0]) > 5.5, ((abs(p[..., 0]) - 5.5) / 1.5) ** 2, 0)
    return 0.5 * np.nan_to_num(c, nan=60.0)


def _bounce_physics(fin, fout, i):
    """Passt der Absprung zum Anflug (Rücksprung, Reibung, Richtung)? Bezugs-Bögen mit ~0,35 s."""
    def ref(F):
        ok = np.isfinite(F['cost'][i]) & (F['nobs'][i] >= 3)
        if not ok.any(): return None
        k = np.flatnonzero(ok); return F['v'][i, k[np.argmin(abs(k - len(F['ks']) * 0.2))]]
    a, b = ref(fin), ref(fout)
    if a is None or b is None: return 1.5
    ez = np.log(max(b[2], .2) / max(-a[2], .2)); ha, hb = np.hypot(*a[:2]), np.hypot(*b[:2])
    dirn = np.degrees(np.arctan2(a[0] * b[1] - a[1] * b[0], a[:2] @ b[:2]))
    return 0.5 * min(((ez - np.log(.78)) / .4) ** 2 + ((np.log(max(hb, .5) / max(ha, .5)) - np.log(.68)) / .35) ** 2 + (dirn / 14.0) ** 2, 24)


def _t_prior(dt, kind):
    if kind == 'in': return 0.5 * np.where(dt < 0.45, (dt - .45) / .1, np.where(dt > 1.2, (dt - 1.2) / .5, 0)) ** 2
    return 0.5 * np.where(dt < 0.35, (dt - .35) / .15, np.where(dt > 0.8, (dt - .8) / .2, 0)) ** 2


# ---------------------------------------------------------------- Suche
def search(cam, uv, fps, tb, fin, fout, lo, hi):
    """Beste Folge von Ballwechseln in Bild lo..hi. Rückgabe: Liste von Ketten [(start_hit, b, hit, b, ..., Ende)]."""
    B = len(tb); seen = ~np.isnan(uv[:, 0]); cum = np.r_[0, np.cumsum(seen)] * C_IDLE
    n = hi + 2; q = int(fout['ks'][0])
    side = fin['side']; node = np.array([_bounce_physics(fin, fout, i) for i in range(B)]) + C_BOUNCE
    hin = fin['hit_frame']; hout = fout['hit_frame']; dt_in = tb[:, None] - hin / fps; dt_out = hout / fps - tb[:, None]
    Cin = fin['cost'] + _t_prior(dt_in, 'in'); Cin[(dt_in < T_IN[0]) | (dt_in > T_IN[1])] = np.inf
    Cout = fout['cost'] + _t_prior(dt_out, 'out'); Cout[(dt_out < T_OUT[0]) | (dt_out > T_OUT[1])] = np.inf
    wrong_in = fin['p_hit'][..., 1] * side[:, None] > -3.0; Cin[wrong_in] = np.inf  # Schlag muss von der anderen Seite kommen
    start = np.minimum(_hit_prior(fin['p_hit'], True), _hit_prior(fin['p_hit']) + 1.0) + C_START
    # closed[f]: beste Kosten für alles bis einschließlich Bild f-1, kein Ballwechsel läuft
    closed = np.full(n + 1, np.inf); closed[:lo + 1] = 0.0; from_b = [None] * (n + 1)
    best = np.full(B, np.inf); back = [None] * B
    by_end = {}
    order = np.argsort(tb); f_done = lo
    end_cost = fout['cost'].copy()

    def advance(f_to):
        nonlocal f_done
        while f_done < min(f_to, n):
            f = f_done; c = closed[f] + (C_IDLE if seen[f] else 0) if f < len(seen) else closed[f]; src = None
            for (i, k) in by_end.pop(f + 1, []):
                cc = best[i] + end_cost[i, k]
                if cc < c: c, src = cc, (i, k)
            closed[f + 1] = c; from_b[f + 1] = src; f_done += 1
    for ptr, i in enumerate(order):
        # alle Zustände bis zum frühestmöglichen Schlag müssen stehen: Schlagbilder < Aufsprungbild
        advance(int(np.floor(tb[i] * fps)))
        ci = Cin[i]; cand = np.flatnonzero(np.isfinite(ci))
        if not len(cand): continue
        h = hin[i][cand]
        hc = np.clip(h, 0, n); hp = np.clip(h - int(T_PAUSE * fps), lo, n); mc = len(cum) - 1
        idle = closed[hp] + cum[np.minimum(hc, mc)] - cum[np.minimum(hp, mc)]  # seit T_PAUSE kein Ballwechsel
        c0 = np.minimum(idle, closed[hc] + C_RESTART) + ci[cand] + start[i][cand]
        m = int(np.argmin(c0)); best_c, bk = c0[m], ('start', int(cand[m]))
        # Vorgänger-Aufsprünge auf der anderen Seite
        prev = [j for j in order[:ptr] if np.isfinite(best[j]) and side[j] == -side[i] and tb[i] - tb[j] < T_IN[1] + T_OUT[1]]
        for j in prev:
            # gemeinsames Schlagbild
            kj = np.searchsorted(hout[j], h); kj = np.clip(kj, 0, hout.shape[1] - 1)
            good = abs(hout[j][kj] - h) <= q // 2
            if not good.any(): continue
            cj = np.where(good, Cout[j][kj], np.inf); a = fout['p_hit'][j][kj]; b_ = fin['p_hit'][i][cand]
            if not np.isfinite(cj).any(): continue
            d = (a - b_) / np.array([0.6, 1.8, 0.5]); cont = 0.5 * np.minimum((d * d).sum(1), 40)
            c1 = best[j] + cj + ci[cand] + np.nan_to_num(cont, nan=20) + _hit_prior(0.5 * (a + b_)) + C_HIT
            m = int(np.argmin(c1))
            if c1[m] < best_c: best_c, bk = c1[m], ('hit', int(cand[m]), int(j), int(kj[m]))
        # Vorgänger auf derselben Seite: dazwischen Schlag, ungesehener Aufsprung drüben, Schlag zurück
        for j in [j for j in order[:ptr] if np.isfinite(best[j]) and side[j] == side[i] and 1.3 < tb[i] - tb[j] < T_SKIP[1] + T_IN[1] + 0.6]:
            gap = (h[:, None] - hout[j][None]) / fps
            seen_cost = (cum[np.clip(h, 0, len(cum) - 1)][:, None] - cum[np.clip(hout[j] + 1, 0, len(cum) - 1)][None]) / C_IDLE * C_IDLE_SKIP
            tot = (ci[cand] + _hit_prior(fin['p_hit'][i][cand]))[:, None] + (Cout[j] + _hit_prior(fout['p_hit'][j]))[None] + np.maximum(seen_cost, 0)
            tot = tot + 0.5 * np.where(gap < 1.2, (gap - 1.2) / .2, np.where(gap > 2.0, (gap - 2.0) / .4, 0)) ** 2
            tot = np.where((gap < T_SKIP[0]) | (gap > T_SKIP[1]), np.inf, tot) + best[j] + C_SKIP + 2 * C_HIT + C_BOUNCE
            m = np.unravel_index(int(np.argmin(tot)), tot.shape)
            if tot[m] < best_c: best_c, bk = tot[m], ('skip', int(cand[m[0]]), int(j), int(m[1]))
        best[i] = best_c + node[i]; back[i] = bk
        for k in range(fout['ks'].size):  # Ballwechsel endet nach dem Absprung-Bogen
            if np.isfinite(end_cost[i, k]): by_end.setdefault(min(int(hout[i, k]), n), []).append((i, k))
        by_end.setdefault(min(int(np.ceil(tb[i] * fps)) + 1, n), []).append((i, 0)) if np.isfinite(end_cost[i, 0]) else None
    advance(n)
    chains = []; f = n
    while f > lo:
        if from_b[f] is None: f -= 1; continue
        i, k_end = from_b[f]; chain = [('end', int(hout[i, k_end]), k_end)]
        while True:
            bk = back[i]; chain.append(('bounce', int(i), bk[1])); chain.append(('hit', int(hin[i][bk[1]])))
            if bk[0] == 'start': break
            i = bk[2]
            if bk[0] == 'skip': chain += [('lost', None), ('hit', int(hout[i, bk[3]]), int(i), int(bk[3]))]
        chains.append(chain[::-1]); f = chain[-1][1]
    return chains[::-1]


# ---------------------------------------------------------------- Ereignisse aus den Ketten
def _final_hit(cam, uv, fps, f_end, side, px_per_m):
    """Schlag nach dem letzten Aufsprung (Ball geht danach ins Netz/Aus, kein weiterer Aufsprung zu sehen)?
    Ja, wenn der Ball nach einem deutlichen Knick zur anderen Seite wegfliegt. Rückgabe: Bild des Schlags oder None."""
    w = max(3, int(round(0.15 * fps))); n = len(uv)
    a = [j for j in range(max(0, f_end - 2 * w), f_end + 1) if j < n and not np.isnan(uv[j, 0])][-w - 1:]
    b = [j for j in range(f_end + 1, min(n, f_end + 1 + int(0.7 * fps))) if not np.isnan(uv[j, 0])][:w + 1]
    if len(a) < 3 or len(b) < 4 or b[-1] - b[0] > 2 * w: return None
    m = px_per_m(cam, uv[a[-1]], 1.0); ca, cb = np.polyfit(a, uv[a], 1), np.polyfit(b, uv[b], 1)
    dv = (cb[0] - ca[0]) * fps / m
    if np.linalg.norm(dv) < 7.0: return None
    if side < 0 and cb[0][1] * fps / m > -2.0: return None  # vorn: Ball muss sich im Bild nach oben entfernen
    ts = np.linspace(a[-1], b[0], 40)  # Schlagzeit: wo sich beide Bahnen am nächsten kommen
    d = np.linalg.norm((ca[0] - cb[0]) * ts[:, None] + ca[1] - cb[1], axis=1)
    return int(round(ts[np.argmin(d)]))


def _lost_bounce(cam, uv, sig, fps, fout, j, k, h2):
    """Aufsprung nicht gesehen, aber ein Stück Flug nach dem Schlag: Bogen am Schlag (Ort aus dem Absprung-Bogen)
    festmachen und bis zum Boden verlängern. Verschiebt dabei auch den Schlag auf das am besten passende Bild.
    Rückgabe (Schlagbild, Ort Schlag, Zeit, Ort Aufsprung) oder None."""
    best = None; w = int(round(0.25 * fps)); side = fout['side'][j]
    for q in range(max(0, k - w), min(len(fout['ks']), k + w // 2 + 1)):
        c0, p0, h = fout['cost'][j, q], fout['p_hit'][j, q], int(fout['hit_frame'][j, q])
        if not np.isfinite(c0) or not 0.05 < p0[2] < 3.5: continue
        fr = np.arange(h + 1, min(h2 - int(0.12 * fps), len(uv))); fr = fr[~np.isnan(uv[fr, 0])] if len(fr) else fr
        if len(fr) < 5: continue
        fl = fit_anchored(cam, fr / fps, uv[fr], h / fps, p0)
        if fl is None: continue
        r2 = (((cam.project(fl.state_at(fr / fps)[0]) - uv[fr]) / sig[fr][:, None]) ** 2).sum(1)
        c = c0 + float(_hit_prior(p0)) + 0.5 * np.minimum(r2, CAP).sum()
        ts = np.arange(h / fps + 0.25, h2 / fps, 0.004); P, V = fl.state_at(ts)
        g = np.flatnonzero((P[:, 2] <= BALL_RADIUS) & (V[:, 2] < 0))
        if not len(g) or np.median(r2) > CAP: continue
        t_b, pb = ts[g[0]], P[g[0]]
        if pb[1] * side > -0.5 or abs(pb[1]) > 15 or abs(pb[0]) > 7 or t_b < fr[-1] / fps - 0.05: continue
        if best is None or c < best[0]: best = (c, h, p0, float(t_b), pb)
    return best[1:] if best else None


def find_events(cam, uv, sig, fps, px_per_m, lo, hi):
    """Alle Ereignisse in Bild lo..hi (ein zusammenhängendes Stück ohne Schnitt)."""
    f, P, s = bounce_candidates(cam, uv, fps, px_per_m, lo, hi)
    if not len(f): return []
    tb = f / fps
    fin = fit_arcs(cam, fps, uv, sig, tb, P, s, -1, T_IN[1]); fout = fit_arcs(cam, fps, uv, sig, tb, P, s, +1, T_OUT[1])

    def hit(frame, pos=None, side=None, src=None):
        return dict(kind='hit', t=frame / fps, frame=int(frame), pos=np.full(3, np.nan) if pos is None else np.array(pos, float), side=side, estimated=False, src=src)

    def bounce(t, pos, side, estimated, **kw):
        return dict(kind='bounce', t=float(t), frame=int(round(t * fps)), pos=np.array(pos, float), side=side, estimated=estimated, **kw)

    def with_final_hit(items, f_end, k):
        """Kette endet mit einem Aufsprung: folgt noch ein Schlag ohne weiteren Aufsprung (Netz, Aus)?"""
        b = items[-1]; fh = _final_hit(cam, uv, fps, f_end, fout['side'][b['src']], px_per_m)
        if fh is None or fh / fps - b['t'] < 0.2: return items  # so kurz danach: noch der Knick des Aufsprungs selbst
        return items + [hit(fh, fout['p_hit'][b['src'], k], b['side'])]

    rallies = []
    for ch in search(cam, uv, fps, tb, fin, fout, lo, hi):
        items = []
        for it in ch:
            if it[0] == 'hit': items.append(hit(it[1], src=it[2:]))
            elif it[0] == 'lost': items.append(None)
            elif it[0] == 'bounce':
                i, k = it[1], it[2]; sd = side_name(fin['side'][i])
                items.append(bounce(tb[i], fin['pb'][i, k], sd, False, src=i, kmh=float(np.linalg.norm(fin['v'][i, k]) * 3.6)))
                items[-2].update(pos=fin['p_hit'][i, k].copy(), side='far' if sd == 'near' else 'near')
            else: items = with_final_hit(items, it[1], it[2])
        # ungesehene Aufsprünge ergänzen: aus dem sichtbaren Flug nach dem Schlag, sonst zeitlich geschätzt
        n = 0
        while n < len(items):
            if items[n] is None:
                h1, h2 = items[n - 1], items[n + 1]; sd = h2['side']; h1['side'] = 'far' if sd == 'near' else 'near'
                lb = _lost_bounce(cam, uv, sig, fps, fout, *h1['src'], h2['frame'])
                if lb:
                    h1.update(frame=lb[0], t=lb[0] / fps, pos=lb[1].copy()); items[n] = bounce(lb[2], lb[3], sd, True)
                elif np.sum(~np.isnan(uv[h1['frame'] + 2:h2['frame'] - 1, 0])) >= 0.2 * fps:
                    # Ball war zu sehen, flog aber nicht übers Netz ins Feld (Netzball): hier endet der Ballwechsel
                    k = int(h1['src'][1]); rallies.append(with_final_hit(items[:n - 1], h1['frame'], k)); items = items[n + 1:]; n = 0
                    continue
                else:
                    T = h2['t'] - h1['t']; y = 8.5 if sd == 'far' else -8.5  # meist ~0,5 s vor dem Schlag dort
                    items[n] = bounce(h2['t'] - float(np.clip(0.38 * T, 0.35, 0.6)), [0.5 * np.nan_to_num(h2['pos'][0]), y, BALL_RADIUS], sd, True)
            n += 1
        rallies.append(items)
    ev = []
    for items in rallies:
        dt = items[0]['t'] - ev[-1]['t'] if ev else np.inf
        if dt < 0.4 and ev[-1]['kind'] == 'hit' and items[0]['side'] == ev[-1]['side']:
            ev.pop()  # derselbe Schlag: Ende der einen und Anfang der nächsten Kette
        elif dt < T_PAUSE and sum(e['kind'] == 'bounce' for e in items) < 2:
            continue  # einzelner Aufsprung kurz nach dem Punktende: ausrollender Ball
        ev += items
    for e in ev: e.pop('src', None)
    return ev
