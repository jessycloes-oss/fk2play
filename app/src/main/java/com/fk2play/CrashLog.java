package com.fk2play;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.preference.PreferenceManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 3.1 (issue #13 : FK2Play s'arrete au debut des appels). Deux traces, pour distinguer un
 * plantage de FK2Play d'un arret force par le Honda :
 *  - erreur Java non rattrapee : details gardes (Reglages, Diagnostic, « Dernier plantage ») ;
 *  - service relance dans le meme demarrage sans avoir ete arrete proprement : ligne au journal.
 */
public final class CrashLog implements Thread.UncaughtExceptionHandler {
    // Prefixe « boot_log » : cles internes, absentes de la ligne « Reglages » du journal.
    static final String PREF_LAST = "boot_log_crash";
    private static final String PREF_RUNNING = "boot_log_running";
    private static final String PREF_CRASHED = "boot_log_crashed";
    private static final int MAX_CHARS = 3000;

    private final Context ctx;
    private final Thread.UncaughtExceptionHandler next;

    private CrashLog(Context c, Thread.UncaughtExceptionHandler n) { ctx = c; next = n; }

    static void install(Context c) {
        Thread.setDefaultUncaughtExceptionHandler(
                new CrashLog(c.getApplicationContext() != null ? c.getApplicationContext() : c,
                        Thread.getDefaultUncaughtExceptionHandler()));
    }

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        try {
            CarPlayService s = CarPlayService.get();
            String text = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(new Date())
                    + ", FK2Play " + ActiveSettings.version(ctx) + ", thread " + t.getName()
                    + (s != null && s.isInCall() ? Tr.s(", en appel", ", in a call") : "")
                    + "\n" + android.util.Log.getStackTraceString(e);
            if (text.length() > MAX_CHARS) text = text.substring(0, MAX_CHARS);
            PreferenceManager.getDefaultSharedPreferences(ctx).edit()
                    .putString(PREF_LAST, text).putBoolean(PREF_CRASHED, true).commit();
            BootLog.add(ctx, "PLANTAGE de FK2Play : " + e, "FK2Play CRASH: " + e);
        } catch (Throwable ignored) {
        }
        if (next != null) next.uncaughtException(t, e);
    }

    private static long bootTime() { return System.currentTimeMillis() - SystemClock.elapsedRealtime(); }

    /** Le service precedent a ete arrete de force dans ce meme demarrage (a lire avant serviceStarted). */
    static boolean wasKilled(Context c) {
        long was = PreferenceManager.getDefaultSharedPreferences(c).getLong(PREF_RUNNING, 0);
        return was != 0 && CarPlayService.get() == null && Math.abs(was - bootTime()) < 120000;
    }

    /** Debut du service : le precedent s'est-il arrete sans prevenir, dans ce meme demarrage ? */
    static void serviceStarted(Context c) {
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(c);
        long was = p.getLong(PREF_RUNNING, 0);
        if (was != 0 && Math.abs(was - bootTime()) < 120000 && !p.getBoolean(PREF_CRASHED, false)) {
            BootLog.add(c, "FK2Play avait ete arrete de force (par le Honda, ou plantage natif)",
                    "FK2Play had been killed (by the Honda, or native crash)");
        }
        p.edit().putLong(PREF_RUNNING, bootTime()).remove(PREF_CRASHED).commit();
    }

    /** Arret normal du service. */
    static void serviceStopped(Context c) {
        PreferenceManager.getDefaultSharedPreferences(c).edit().remove(PREF_RUNNING).commit();
    }
}
