package com.fk2play;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.preference.CheckBoxPreference;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.PreferenceManager;

import java.util.Map;
import java.util.TreeMap;

/**
 * Reglages actifs (3.0), pour le diagnostic a distance :
 *  - une ligne compacte « cle=valeur » ecrite dans le journal de demarrage a chaque connexion
 *    du dongle, avec les valeurs reellement appliquees (images/s effectives, decodeur...) ;
 *  - la liste lisible (titre : valeur) dans Reglages -> Diagnostic -> « Reglages actifs ».
 */
public final class ActiveSettings {
    static final String PREF_KEY = "active_settings";

    private ActiveSettings() {}

    /** Cles internes (journaux, etats) : pas des reglages. */
    private static boolean internal(String k) {
        return ScreenMemory.isInternalKey(k) || k.startsWith("boot_log") || k.startsWith("cold_boots") || k.equals("key_log")
                || k.equals("honda_sw_status") || k.equals(CarPlayService.PREF_HW_CONFIRMED)
                || k.equals("media_delay");   // 3.0 : reglage retire (300 ms d'office)
    }

    static String version(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName + " (" + pi.versionCode + ")";
        } catch (Exception e) {
            return "?";
        }
    }

    /** Ligne compacte pour le journal (valeurs par defaut comprises). */
    static String compact(Context c) {
        PreferenceManager.setDefaultValues(c, R.xml.preferences, false);
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(c);
        StringBuilder b = new StringBuilder("FK2Play ").append(version(c));
        b.append(Tr.s(" | applique : ", " | applied: ")).append(Stats.requestedFps).append(Tr.s(" i/s", " fps"));
        b.append(", hw_confirmed=").append(p.getBoolean(CarPlayService.PREF_HW_CONFIRMED, false));
        b.append(" | ");
        TreeMap<String, Object> all = new TreeMap<String, Object>(p.getAll());
        // Cases a cocher absentes des preferences (reglage ajoute par une mise a jour, jamais
        // touche) : on affiche leur valeur par defaut de preferences.xml, celle qui s'applique.
        for (Map.Entry<String, Boolean> d : checkboxDefaults(c).entrySet()) {
            if (!all.containsKey(d.getKey())) all.put(d.getKey(), d.getValue());
        }
        boolean first = true;
        for (Map.Entry<String, Object> e : all.entrySet()) {
            if (internal(e.getKey())) continue;
            if (!first) b.append(' ');
            first = false;
            Object v = e.getValue();
            b.append(e.getKey()).append('=')
                    .append(v instanceof Boolean ? (((Boolean) v) ? "1" : "0") : String.valueOf(v));
        }
        return b.toString();
    }

    /** Cases a cocher declarees dans res/xml/preferences.xml, avec leur valeur par defaut. */
    private static Map<String, Boolean> checkboxDefaults(Context c) {
        final String ns = "http://schemas.android.com/apk/res/android";
        Map<String, Boolean> keys = new TreeMap<String, Boolean>();
        android.content.res.XmlResourceParser x = c.getResources().getXml(R.xml.preferences);
        try {
            int ev;
            while ((ev = x.next()) != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (ev == org.xmlpull.v1.XmlPullParser.START_TAG && "CheckBoxPreference".equals(x.getName())) {
                    String k = x.getAttributeValue(ns, "key");
                    if (k != null) keys.put(k, x.getAttributeBooleanValue(ns, "defaultValue", false));
                }
            }
        } catch (Exception ignored) {
        } finally {
            x.close();
        }
        return keys;
    }

    /** Liste lisible a partir de l'ecran des reglages (titre : valeur affichee). */
    static String readable(Context c, PreferenceGroup root) {
        StringBuilder b = new StringBuilder("FK2Play ").append(version(c))
                .append(Tr.s("\nImages/s demandees a l'iPhone : ", "\nFrame rate asked from the iPhone: "))
                .append(Stats.requestedFps > 0 ? String.valueOf(Stats.requestedFps) : "-");
        append(b, root);
        return b.toString();
    }

    private static void append(StringBuilder b, PreferenceGroup g) {
        for (int i = 0; i < g.getPreferenceCount(); i++) {
            Preference pr = g.getPreference(i);
            if (pr instanceof PreferenceCategory) {
                b.append("\n\n[").append(pr.getTitle()).append(']');
                append(b, (PreferenceGroup) pr);
            } else if (pr instanceof PreferenceGroup) {
                append(b, (PreferenceGroup) pr);
            } else if (pr instanceof CheckBoxPreference) {
                b.append('\n').append(pr.getTitle()).append(" : ")
                        .append(((CheckBoxPreference) pr).isChecked() ? Tr.s("oui", "yes") : Tr.s("non", "no"));
            } else if (pr instanceof ListPreference) {
                ListPreference l = (ListPreference) pr;
                CharSequence e = l.getEntry();
                b.append('\n').append(pr.getTitle()).append(" : ").append(e != null ? e : l.getValue());
            }
        }
    }
}
