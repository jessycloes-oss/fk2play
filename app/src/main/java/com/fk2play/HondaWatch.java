package com.fk2play;

import android.content.Context;
import android.os.Handler;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 3.0-test (6e livraison) : surveillance de l'etat interne du Honda Connect, pour comprendre
 * ce qui se passe quand on coupe le contact.
 *
 * Constat du 21 dec. 2026 : le Honda s'est eteint (logo Honda au demarrage suivant) alors que
 * FK2Play decodait encore sur le Tegra, avant que l'USB du dongle ne tombe. Il faut donc un signal
 * plus precoce que la perte du dongle. On lit chaque seconde tous les champs de
 * StateMgrService.getAllState() (service Fujitsu Ten, methode decouverte par MaKi83 pour
 * OpenDroidAuto, reimplementee ici par reflexion, sans bibliotheque Honda) et on note dans le
 * journal de demarrage chaque champ qui change. Un champ qui change sans arret (horloge, compteur)
 * est mis en sourdine apres quelques changements pour ne pas noyer le journal.
 *
 * Sur un appareil qui n'est pas un Honda Connect, le service est absent et rien n'est fait.
 */
public final class HondaWatch {
    private static final String SERVICE = "StateMgrService";
    private static final long POLL_MS = 1000;

    private static volatile String current = null;
    private static volatile String diag = null;
    private static volatile String lastChange = null;

    private final Context ctx;
    private final Handler handler = new Handler();
    private Object manager;
    private Method getAllState;
    private Field[] fields;
    private final HondaDiff differ = new HondaDiff();
    private boolean started;
    private int errors;

    public HondaWatch(Context c) {
        ctx = c.getApplicationContext();
    }

    /** Etat complet actuel (Diagnostic). */
    public static String currentState() {
        if (current != null) return current;
        return diag != null ? diag : Tr.s("pas encore lu", "not read yet");
    }

    /** Dernier changement note (ajoute au signe de vie). */
    public static String lastChange() {
        return lastChange;
    }

    public void start() {
        if (started) return;
        started = true;
        try {
            manager = ctx.getSystemService(SERVICE);
            if (manager == null) {
                diag = Tr.s("service StateMgrService absent (pas un Honda Connect ?)",
                        "StateMgrService missing (not a Honda Connect?)");
                return;
            }
            getAllState = manager.getClass().getMethod("getAllState");
        } catch (Throwable t) {
            manager = null;
            diag = Tr.s("indisponible : ", "unavailable: ") + t;
            BootLog.add(ctx, "Etat du Honda " + diag, "Honda state " + diag);
            return;
        }
        handler.post(poll);
    }

    public void stop() {
        started = false;
        handler.removeCallbacks(poll);
    }

    private final Runnable poll = new Runnable() {
        public void run() {
            if (!started) return;
            read();
            handler.postDelayed(this, POLL_MS);
        }
    };

    private void read() {
        Map<String, String> now;
        try {
            Object info = getAllState.invoke(manager);
            if (info == null) {
                diag = Tr.s("aucun etat renvoye", "no state returned");
                return;
            }
            if (fields == null) fields = collectFields(info.getClass());
            now = new LinkedHashMap<String, String>();
            for (Field f : fields) now.put(f.getName(), valueOf(f.get(info)));
            errors = 0;
        } catch (Throwable t) {
            diag = Tr.s("erreur de lecture : ", "read error: ") + t;
            if (++errors == 1) BootLog.add(ctx, "Etat du Honda : " + diag, "Honda state: " + diag);
            return;
        }
        current = join(now, null);
        String d = differ.update(now, android.os.SystemClock.uptimeMillis());
        if (d == null) {
            BootLog.add(ctx, "Etat du Honda au depart : " + current, "Honda state at start: " + current);
        } else if (!d.isEmpty()) {
            String when = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date());
            lastChange = when + " " + d;
            BootLog.add(ctx, "Honda : " + d, "Honda: " + d);
        }
    }

    /** Champs publics d'abord ; sinon tous les champs declares (classe et parents). */
    private static Field[] collectFields(Class<?> c) {
        List<Field> out = new ArrayList<Field>();
        for (Field f : c.getFields()) {
            if (!Modifier.isStatic(f.getModifiers())) out.add(f);
        }
        if (out.isEmpty()) {
            for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
                for (Field f : k.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    try { f.setAccessible(true); } catch (Throwable ignored) { continue; }
                    out.add(f);
                }
            }
        }
        return out.toArray(new Field[out.size()]);
    }

    private static String valueOf(Object v) {
        if (v == null) return "null";
        if (v.getClass().isArray()) {
            StringBuilder sb = new StringBuilder("[");
            int n = Array.getLength(v);
            for (int i = 0; i < n && i < 16; i++) {
                if (i > 0) sb.append(' ');
                sb.append(Array.get(v, i));
            }
            if (n > 16) sb.append(" ...");
            return sb.append(']').toString();
        }
        String s = String.valueOf(v);
        return s.length() > 60 ? s.substring(0, 60) + "..." : s;
    }

    private static String join(Map<String, String> m, String sep) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (sb.length() > 0) sb.append(sep != null ? sep : ", ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }
}
