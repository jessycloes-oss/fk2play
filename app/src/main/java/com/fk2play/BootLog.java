package com.fk2play;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.preference.PreferenceManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Journal de demarrage (Reglages FK2Play -> Diagnostic), ajoute en 2.3.
 *
 * Note les etapes depuis le demarrage du Honda Connect : demarrage complet (BOOT_COMPLETED),
 * service CarPlay, service volant Honda, dongle, iPhone, son... avec l'heure et le temps
 * ecoule depuis le demarrage. Sert a savoir ou ca bloque quand CarPlay ne demarre pas seul,
 * et si le Honda redemarre « a froid » (logo Honda + longue attente) au lieu de reprendre.
 * Garde les 30 dernieres lignes ; repart de zero a chaque demarrage complet.
 */
public final class BootLog {
    static final String PREF_LOG = "boot_log";
    static final String PREF_COLD = "cold_boots";
    private static final String PREF_BOOT_ID = "boot_log_id";
    /** 2.3-test2 : heure du dernier arret propre (ACTION_SHUTDOWN), effacee au demarrage complet. */
    private static final String PREF_SHUTDOWN = "boot_log_shutdown";
    /** 2.3-test3 : dernier signe de vie de FK2Play (toutes les 30 s), lu au demarrage suivant. */
    private static final String PREF_ALIVE = "boot_log_alive";
    private static final String PREF_ALIVE_ID = "boot_log_alive_id";
    private static final int MAX_LINES = 80;

    private BootLog() {}

    /** Heure murale du demarrage (a 2 min pres : l'horloge du Honda peut etre recalee). */
    private static long bootWall() {
        return System.currentTimeMillis() - SystemClock.elapsedRealtime();
    }

    public static void add(Context c, String fr, String en) {
        add(c, Tr.s(fr, en), false);
    }

    /** Demarrage complet du Honda : nouveau journal et compteur des demarrages complets. */
    static void coldBoot(Context c) {
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(c);
        int n = p.getInt(PREF_COLD + "_n", 0) + 1;
        String when = new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date());
        // 2.3-test2 : avant d'effacer le journal, on garde la cause probable du demarrage complet.
        String old = p.getString(PREF_LOG, "");
        // 3.0-test (6e livraison) : les 8 dernieres lignes (etat du Honda juste avant la coupure).
        String last = "-";
        if (!old.isEmpty()) {
            String[] ol = old.split("\n");
            StringBuilder sb = new StringBuilder();
            for (int i = Math.max(0, ol.length - 8); i < ol.length; i++) sb.append("\n   ").append(ol[i]);
            last = sb.toString();
        }
        String shut = p.getString(PREF_SHUTDOWN, null);
        String alive = p.getString(PREF_ALIVE, null);
        p.edit().putInt(PREF_COLD + "_n", n)
                .putString(PREF_COLD, n + Tr.s(" (dernier : ", " (last: ") + when + ")")
                .remove(PREF_SHUTDOWN)
                .remove(PREF_ALIVE)
                .apply();
        add(c, Tr.s("Demarrage complet du Honda Connect (", "Honda Connect full boot (")
                + freeSpace() + ")", true);
        add(c, shut != null
                ? Tr.s("Arret precedent : arret complet demande par le Honda a ", "Previous stop: full shutdown requested by the Honda at ") + shut
                : Tr.s("Arret precedent : sans signal d'arret (coupure, plantage ou veille trop longue)",
                       "Previous stop: no shutdown signal (power cut, crash or long sleep)"), false);
        add(c, Tr.s("Dernieres lignes avant :", "Last lines before:") + last, false);
        if (alive != null) add(c, Tr.s("Dernier signe de vie de FK2Play : ", "FK2Play last alive: ") + alive, false);
    }

    /**
     * 2.3-test3 : signe de vie (toutes les 5 s depuis la 3.0-test 6e livraison, 30 s avant, pendant que le service tourne). Le Honda en
     * veille fige tout : le dernier signe dit quand FK2Play s'est arrete et dans quel etat.
     */
    static void alive(Context c, String state) {
        try {
            String when = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date())
                    + String.format(Locale.US, " (+%.1fs), ", SystemClock.elapsedRealtime() / 1000f);
            PreferenceManager.getDefaultSharedPreferences(c).edit()
                    .putString(PREF_ALIVE, when + state)
                    .putLong(PREF_ALIVE_ID, bootWall())
                    .apply();
        } catch (RuntimeException ignored) {
        }
    }

    /**
     * 2.3-test3 : au demarrage du service sans demarrage complet (reprise de veille ou relance),
     * on note le dernier signe de vie precedent : il donne l'heure de la mise en veille.
     */
    static void previousAlive(Context c) {
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(c);
        String alive = p.getString(PREF_ALIVE, null);
        if (alive == null || Math.abs(bootWall() - p.getLong(PREF_ALIVE_ID, 0)) > 120000) return;
        add(c, Tr.s("Signe de vie precedent : ", "Previous alive: ") + alive, false);
    }

    /** 2.3-test2 : le Honda annonce un arret complet (au prochain demarrage : logo Honda). */
    static void shutdown(Context c) {
        String when = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(new Date());
        add(c, Tr.s("Arret complet du Honda Connect annonce", "Honda Connect full shutdown announced"), false);
        PreferenceManager.getDefaultSharedPreferences(c).edit().putString(PREF_SHUTDOWN, when).commit();
    }

    private static synchronized void add(Context c, String msg, boolean reset) {
        try {
            SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(c);
            long id = p.getLong(PREF_BOOT_ID, 0);
            long now = bootWall();
            String log = p.getString(PREF_LOG, "");
            if (reset || Math.abs(now - id) > 120000) {
                log = "";
                id = now;
            }
            String line = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date())
                    + String.format(Locale.US, " (+%.1fs) ", SystemClock.elapsedRealtime() / 1000f) + msg;
            android.util.Log.i("FK2Boot", line);
            log = log.isEmpty() ? line : log + "\n" + line;
            String[] lines = log.split("\n");
            if (lines.length > MAX_LINES) {
                StringBuilder sb = new StringBuilder();
                for (int i = lines.length - MAX_LINES; i < lines.length; i++) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(lines[i]);
                }
                log = sb.toString();
            }
            // 3.0-test (6e livraison) : ecriture immediate. Avec apply() (differe), les dernieres
            // lignes avant une coupure de courant pouvaient etre perdues.
            p.edit().putLong(PREF_BOOT_ID, id).putString(PREF_LOG, log).commit();
        } catch (RuntimeException ignored) {
        }
    }

    /** Espace libre de la memoire interne : une memoire pleine ralentit le Honda Connect. */
    @SuppressWarnings("deprecation")
    static String freeSpace() {
        try {
            StatFs s = new StatFs(Environment.getDataDirectory().getPath());
            long free = (long) s.getAvailableBlocks() * s.getBlockSize();
            long total = (long) s.getBlockCount() * s.getBlockSize();
            return String.format(Locale.US, Tr.s("memoire libre %d Mo / %d Mo", "free storage %d MB / %d MB"),
                    free >> 20, total >> 20);
        } catch (RuntimeException e) {
            return Tr.s("memoire libre inconnue", "free storage unknown");
        }
    }
}
