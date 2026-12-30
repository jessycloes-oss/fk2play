package com.fk2play.audio;

import com.fk2play.Tr;

import java.util.Locale;

/**
 * 3.1 (issue #1) : compte les coupures de la musique, c'est-a-dire les moments ou la piste s'est
 * videe parce que le son de l'iPhone arrivait en retard. Le compteur « blocs jetes » ne voyait
 * que le probleme inverse (trop de son). Au-dela de 2 s sans son, c'est une pause, pas une coupure.
 */
final class AudioGaps {
    static final long MAX_GAP_MS = 2000;

    private long emptyAt = -1;
    private int count, sinceCount;
    private long total, max, sinceTotal, sinceMax;

    /** La piste vient de se vider. */
    synchronized void trackEmpty(long now) {
        if (emptyAt < 0) emptyAt = now;
    }

    /** Un bloc de musique arrive ; true s'il termine une coupure. */
    synchronized boolean dataArrived(long now) {
        if (emptyAt < 0) return false;
        long gap = now - emptyAt;
        emptyAt = -1;
        if (gap > MAX_GAP_MS) return false;
        count++; sinceCount++;
        total += gap; sinceTotal += gap;
        if (gap > max) max = gap;
        if (gap > sinceMax) sinceMax = gap;
        return true;
    }

    synchronized String text() { return format(count, total, max); }

    synchronized String takeSummary() {
        if (sinceCount == 0) return null;
        String s = format(sinceCount, sinceTotal, sinceMax);
        sinceCount = 0;
        sinceTotal = sinceMax = 0;
        return s;
    }

    private static String format(int n, long total, long max) {
        if (n == 0) return Tr.s("Coupures de la musique (reserve vide) : 0", "Music gaps (empty reserve): 0");
        return String.format(Locale.US, Tr.s("Coupures de la musique (reserve vide) : %d, attente du son moy %d ms, max %d ms",
                "Music gaps (empty reserve): %d, wait for sound avg %d ms, max %d ms"), n, total / n, max);
    }
}
