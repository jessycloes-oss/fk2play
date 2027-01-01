package com.fk2play;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.preference.PreferenceManager;

/**
 * 3.1 : memoire de l'ecran CarPlay (quitte par l'utilisateur ? dongle disparu quand ? son cede a
 * la radio ?). Ecrite sur disque : le Honda peut arreter FK2Play pendant que la radio joue.
 */
final class ScreenMemory {
    private static final String LEFT_EL = "screen_left_elapsed", LEFT_UP = "screen_left_uptime",
            LEFT_BOOT = "screen_left_boot", GONE = "screen_dongle_gone", YIELDED = "screen_yielded",
            PARKED = "screen_parked", CALL = "screen_call", ATTACH = "screen_attach_ignored";

    private ScreenMemory() {}

    static boolean isInternalKey(String k) { return k.startsWith("screen_"); }

    private static SharedPreferences p(Context c) { return PreferenceManager.getDefaultSharedPreferences(c); }

    private static long boot() { return System.currentTimeMillis() - SystemClock.elapsedRealtime(); }

    static void left(Context c) {
        p(c).edit().putLong(LEFT_EL, SystemClock.elapsedRealtime()).putLong(LEFT_UP, SystemClock.uptimeMillis())
                .putLong(LEFT_BOOT, boot()).remove(GONE).remove(PARKED).apply();
    }

    static void shown(Context c) {
        p(c).edit().remove(LEFT_EL).remove(LEFT_UP).remove(LEFT_BOOT).remove(GONE).remove(YIELDED)
                .remove(PARKED).remove(CALL).remove(ATTACH).apply();
    }

    static void dongleGone(Context c) { p(c).edit().putLong(GONE, SystemClock.elapsedRealtime()).commit(); }

    static void yielded(Context c) { p(c).edit().putBoolean(YIELDED, true).commit(); }

    static boolean stayInBackground(Context c) {
        SharedPreferences s = p(c);
        return s.getBoolean("yield_radio", true)
                && ReturnPolicy.stayInBackground(s.getLong(LEFT_EL, 0), s.getLong(LEFT_UP, 0), s.getLong(LEFT_BOOT, 0),
                s.getLong(GONE, 0), SystemClock.elapsedRealtime(), SystemClock.uptimeMillis(), boot());
    }

    /** Appel en cours (ou fini) : sert si FK2Play est tue pendant l'appel. */
    static void call(Context c, boolean on) {
        p(c).edit().putLong(CALL, on ? SystemClock.elapsedRealtime() : 0).commit();
    }

    /** @param killed le service a ete arrete de force (voir CrashLog.wasKilled). */
    static boolean stayStopped(Context c, boolean killed) {
        SharedPreferences s = p(c);
        boolean r = ReturnPolicy.stayStopped(stayInBackground(c), killed || s.getBoolean(PARKED, false),
                s.getLong(CALL, 0), SystemClock.elapsedRealtime());
        if (r) s.edit().putBoolean(PARKED, true).commit();
        return r;
    }

    /** Compte les retours du dongle ignores (une seule ligne au journal, puis le total au retour). */
    static int attachIgnored(Context c) {
        int n = p(c).getInt(ATTACH, 0) + 1;
        p(c).edit().putInt(ATTACH, n).commit();
        return n;
    }

    static int attachIgnoredCount(Context c) { return p(c).getInt(ATTACH, 0); }

    /** Le son avait ete cede a la radio, et rien n'a change depuis (ni veille, ni redemarrage). */
    static boolean wasYielded(Context c) {
        return p(c).getBoolean(YIELDED, false) && stayInBackground(c);
    }
}
