package com.fk2play.usb;

/**
 * 3.1-beta2 : que faire apres des erreurs USB a la suite ? Avant, FK2Play rouvrait le dongle toutes
 * les 3 s sans fin. Java pur (teste sans Android). Temps en ms.
 */
public final class UsbRecovery {
    /** Une session qui a tenu plus longtemps remet le compteur a zero. */
    static final long HEALTHY_MS = 20000;
    public static final int GIVE_UP = 6;
    static final long RETRY_MS = 3000, SLOW_RETRY_MS = 15000;

    private int failures, resetAt;

    /** @param sessionMs duree de la session qui vient d'echouer (0 = pas ouverte). */
    public synchronized int failed(long sessionMs) {
        if (sessionMs > HEALTHY_MS) clear();
        return ++failures;
    }

    public synchronized int failures() { return failures; }

    /** L'iPhone est connecte, ou le dongle a ete debranche : on repart de zero. */
    public synchronized void clear() { failures = 0; resetAt = 0; }

    /** Avant la prochaine ouverture : reinitialiser le port USB (apres 2 puis 4 echecs). */
    public synchronized boolean shouldReset() { return (failures == 2 || failures == 4) && resetAt != failures; }

    public synchronized void resetDone() { resetAt = failures; }

    /** Il faut demander a l'utilisateur de rebrancher le dongle. */
    public synchronized boolean askReplug() { return failures >= GIVE_UP; }

    public synchronized long retryMs() { return askReplug() ? SLOW_RETRY_MS : RETRY_MS; }

    /** Journal limite a 80 lignes : toutes les erreurs jusqu'au message, puis une sur dix. */
    public synchronized boolean worthLogging() { return failures <= GIVE_UP || failures % 10 == 0; }
}
