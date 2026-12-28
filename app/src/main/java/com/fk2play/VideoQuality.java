package com.fk2play;

import android.os.SystemClock;

import java.util.Locale;

/**
 * Fluidite video mesuree (3.0), pour savoir si le Tegra tient le rythme demande (60 ou 30 i/s).
 *
 * CarPlay n'envoie pas un nombre fixe d'images : sur un ecran immobile, l'iPhone en envoie peu.
 * On compare donc les images RECUES du dongle et les images AFFICHEES : si l'autoradio suit,
 * les deux sont egales. La meilleure fenetre de 5 s (pendant un defilement, une carte qui bouge)
 * montre le rythme maximal reellement atteint.
 *
 * Une « seance » = l'ecran CarPlay affiche (de son ouverture a sa fermeture, ou jusqu'a la perte
 * de l'iPhone / du dongle). Son bilan est ecrit dans le journal de demarrage ; le Diagnostic montre
 * la seance en cours ou la derniere.
 */
public final class VideoQuality {
    private static final long WINDOW_MS = 5000;
    /** Seances trop courtes (passage furtif sur l'ecran) : pas de bilan. */
    private static final long MIN_SESSION_MS = 15000;

    private static boolean running;
    private static long start, recv, shown, dropped, skipped, latMax;
    private static long wStart, wRecv, wShown;
    private static float bestShown, bestRecv, worstRatio = 101f;
    private static String last;
    /**
     * Decodeur materiel : il affiche ses images dans son propre fil, et VideoPipeline n'en voit
     * qu'une partie. Les images affichees viennent alors de son compteur (hardwareRendered).
     */
    private static boolean hardware;
    // 3.0 : retard arrivee -> affichage mesure par le decodeur materiel
    private static long hwLatSum, hwLatCount, hwLatMax;
    // 3.0 : reaction de l'iPhone = toucher (ecran immobile) -> premiere nouvelle image recue
    private static long touchAt, reactSum, reactCount, reactMin, reactMax;
    private static long lastReceived;
    // cumul depuis le lancement (Diagnostic Tactile)
    private static long allReactSum, allReactCount, allReactMax;

    private VideoQuality() {}

    public static synchronized void sessionStart() {
        running = true;
        start = SystemClock.uptimeMillis();
        recv = shown = dropped = skipped = latMax = 0;
        hwLatSum = hwLatCount = hwLatMax = 0;
        touchAt = reactSum = reactCount = reactMax = 0;
        reactMin = Long.MAX_VALUE;
        wStart = start;
        wRecv = wShown = 0;
        bestShown = bestRecv = 0;
        worstRatio = 101f;
    }

    /**
     * Images de retour alors que l'ecran CarPlay est reste affiche (iPhone reconnecte) : nouvelle
     * seance, sauf si des images ont deja ete mesurees. L'attente avant la premiere ne compte pas.
     */
    public static synchronized void resume() { if (!running || recv == 0) sessionStart(); }

    /** Image recue du dongle alors que l'ecran CarPlay est affiche. */
    public static synchronized void received() {
        if (!running) return;
        long now = SystemClock.uptimeMillis();
        if (touchAt != 0) {
            long r = now - touchAt;
            touchAt = 0;
            if (r < 5000) {
                reactSum += r; reactCount++;
                if (r < reactMin) reactMin = r;
                if (r > reactMax) reactMax = r;
                allReactSum += r; allReactCount++;
                if (r > allReactMax) allReactMax = r;
            }
        }
        lastReceived = now;
        recv++;
        wRecv++;
        roll(SystemClock.uptimeMillis(), WINDOW_MS);
    }

    public static synchronized void shown(long latencyMs) {
        if (!running) return;
        if (!hardware) {
            shown++;
            wShown++;
            if (latencyMs > latMax && latencyMs < 10000) latMax = latencyMs;
        }
        roll(SystemClock.uptimeMillis(), WINDOW_MS);
    }

    public static synchronized void setHardware(boolean hw) { hardware = hw; }

    /** Retards arrivee -> affichage releves sur le decodeur materiel (ms). */
    public static synchronized void hardwareLatency(long sumMs, long count, long maxMs) {
        if (!running || count <= 0 || sumMs < 0) return;
        hwLatSum += sumMs;
        hwLatCount += count;
        if (maxMs > hwLatMax) hwLatMax = maxMs;
        if (maxMs > latMax) latMax = maxMs;
    }

    /**
     * Doigt pose sur l'ecran CarPlay. Seulement si l'ecran etait immobile (aucune image depuis
     * 250 ms) : la prochaine image recue est alors la reponse de l'iPhone au toucher.
     */
    public static synchronized void touchDown() {
        if (!running) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastReceived > 250) touchAt = now;
    }

    /** Diagnostic Tactile : reaction moyenne de l'iPhone depuis le lancement. */
    public static synchronized String reactionDiagnostic() {
        if (allReactCount == 0) return Tr.s("Reaction de l'iPhone : pas encore mesuree (toucher un ecran immobile)",
                "iPhone reaction: not measured yet (touch a still screen)");
        return String.format(Locale.US, Tr.s("Reaction de l'iPhone (toucher -> nouvelle image recue) : moy %d ms, max %d ms (%d mesures)",
                "iPhone reaction (touch -> new frame received): avg %d ms, max %d ms (%d samples)"),
                allReactSum / allReactCount, allReactMax, allReactCount);
    }

    /** Images affichees par le decodeur materiel depuis le dernier releve. */
    public static synchronized void hardwareRendered(long n) {
        if (!running || n <= 0) return;
        shown += n;
        wShown += n;
        roll(SystemClock.uptimeMillis(), WINDOW_MS);
    }

    public static synchronized void dropped(int n) { if (running) dropped += n; }

    public static synchronized void skipped() { if (running) skipped++; }

    private static void roll(long now, long minMs) {
        long dt = now - wStart;
        if (dt < minMs || dt <= 0) return;
        float r = wRecv * 1000f / dt, s = wShown * 1000f / dt;
        if (r > bestRecv) bestRecv = r;
        if (s > bestShown) bestShown = s;
        // Fenetre « chargee » (au moins 10 i/s recues) : part des images reellement affichees.
        if (r >= 10f) {
            float ratio = 100f * Math.min(wShown, wRecv) / wRecv;
            if (ratio < worstRatio) worstRatio = ratio;
        }
        wStart = now;
        wRecv = wShown = 0;
    }

    private static String format(long now) {
        long dur = Math.max(1, now - start);
        float r = recv * 1000f / dur, s = shown * 1000f / dur;
        int pct = recv > 0 ? (int) Math.min(100, 100 * shown / recv) : 0;
        return String.format(Locale.US, Tr.s(
                        "Video : %d i/s demandees ; recues %.1f i/s, affichees %.1f i/s (%d %%) ; meilleures 5 s : %.1f affichees / %.1f recues%s ; jetees %d, sautees %d ; retard max %d ms ; %s",
                        "Video: %d fps requested; received %.1f fps, shown %.1f fps (%d %%); best 5 s: %.1f shown / %.1f received%s; dropped %d, skipped %d; max delay %d ms; %s"),
                Stats.requestedFps, r, s, pct, bestShown, bestRecv,
                worstRatio <= 100f ? String.format(Locale.US, Tr.s(" ; pire 5 s chargees : %d %% affichees", "; worst busy 5 s: %d %% shown"), (int) worstRatio) : "",
                dropped, skipped, latMax, duration(dur))
                + (hwLatCount > 0 ? String.format(Locale.US, Tr.s(" ; Tegra : arrivee -> affichage moy %d ms, max %d ms",
                        "; Tegra: arrival -> display avg %d ms, max %d ms"), hwLatSum / hwLatCount, hwLatMax) : "")
                + (reactCount > 0 ? String.format(Locale.US, Tr.s(" ; reaction iPhone : moy %d ms (min %d, max %d, %d touchers)",
                        "; iPhone reaction: avg %d ms (min %d, max %d, %d touches)"), reactSum / reactCount, reactMin, reactMax, reactCount) : "");
    }

    private static String duration(long ms) {
        long s = ms / 1000;
        return s >= 120 ? (s / 60) + " min" : s + " s";
    }

    /** Fin de seance : bilan pour le journal (null si trop courte ou sans image). */
    public static synchronized String sessionEnd() {
        if (!running) return null;
        running = false;
        long now = SystemClock.uptimeMillis();
        roll(now, 2000);    // ferme la fenetre en cours si elle dure au moins 2 s
        if (now - start < MIN_SESSION_MS || shown == 0) return null;
        last = format(now);
        return last;
    }

    /** Diagnostic : seance en cours, sinon derniere seance. */
    public static synchronized String diagnostic() {
        if (running && shown > 0) return Tr.s("En cours - ", "Running - ") + format(SystemClock.uptimeMillis());
        if (last != null) return Tr.s("Derniere seance - ", "Last session - ") + last;
        return Tr.s("Pas encore de mesure (afficher CarPlay quelques secondes)",
                "No measurement yet (show CarPlay for a few seconds)");
    }
}
