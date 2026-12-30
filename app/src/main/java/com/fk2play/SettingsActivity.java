package com.fk2play;

import android.os.Bundle;
import android.preference.PreferenceActivity;

/**
 * Reglages (PreferenceActivity : disponible des Android 1.0).
 * Accessible par la touche MENU dans FK2Play et par sa propre icone « Reglages FK2Play ».
 */
public class SettingsActivity extends PreferenceActivity {
    /** Ouvrir les reglages n'est pas « quitter CarPlay » : la musique continue. */
    static volatile boolean visible;

    @Override
    protected void onPause() {
        visible = false;
        super.onPause();
        CarPlayService s = CarPlayService.get();
        if (s != null) s.scheduleYieldCheck();
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        addPreferencesFromResource(R.xml.preferences);
    }

    /** Recharge l'ecran au retour du test du micro, qui peut avoir change des reglages. */
    @Override
    @SuppressWarnings("deprecation")
    protected void onResume() {
        super.onResume();
        setPreferenceScreen(null);
        addPreferencesFromResource(R.xml.preferences);
        android.preference.Preference log = findPreference(MediaKeys.PREF_KEY_LOG);
        String keys = getPreferenceManager().getSharedPreferences().getString(MediaKeys.PREF_KEY_LOG, "");
        if (log != null && !keys.isEmpty()) log.setSummary(keys);
        android.preference.Preference vd = findPreference("video_decoder_status");
        if (vd != null) vd.setSummary(com.fk2play.video.VideoPipeline.decoderDiagnostic());
        android.preference.Preference sw = findPreference(HondaSteering.PREF_STATUS);
        String st = getPreferenceManager().getSharedPreferences().getString(HondaSteering.PREF_STATUS, "");
        CarPlayService cs = CarPlayService.get();
        if (sw != null && !st.isEmpty()) {
            if (cs != null && cs.steering() != null && cs.steering().refreshCount() > 0) {
                st += Tr.s(" - reannonces : ", " - refreshes: ") + cs.steering().refreshCount();
            }
            sw.setSummary(st);
        }
        android.preference.Preference as = findPreference(ActiveSettings.PREF_KEY);
        if (as != null) {
            as.setOnPreferenceClickListener(new android.preference.Preference.OnPreferenceClickListener() {
                public boolean onPreferenceClick(android.preference.Preference pref) {
                    new android.app.AlertDialog.Builder(SettingsActivity.this)
                            .setTitle(pref.getTitle())
                            .setMessage(ActiveSettings.readable(SettingsActivity.this, getPreferenceScreen()))
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                    return true;
                }
            });
        }
        android.preference.Preference hs = findPreference("honda_state");
        if (hs != null) {
            hs.setOnPreferenceClickListener(new android.preference.Preference.OnPreferenceClickListener() {
                public boolean onPreferenceClick(android.preference.Preference pref) {
                    String cur = HondaWatch.currentState().replace(", ", "\n");
                    String lc = HondaWatch.lastChange();
                    new android.app.AlertDialog.Builder(SettingsActivity.this)
                            .setTitle(pref.getTitle())
                            .setMessage((lc != null ? Tr.s("Dernier changement : ", "Last change: ") + lc + "\n\n" : "") + cur)
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                    return true;
                }
            });
        }
        android.preference.Preference vq = findPreference("video_quality");
        if (vq != null) vq.setSummary(VideoQuality.diagnostic());
        android.preference.Preference au = findPreference("audio_status");
        if (au != null) au.setSummary(com.fk2play.audio.AudioOutput.diagnostic());
        android.preference.Preference to = findPreference("touch_status");
        if (to != null) to.setSummary(Stats.touchDiagnostic());
        android.content.SharedPreferences sp = getPreferenceManager().getSharedPreferences();
        android.preference.Preference bl = findPreference(BootLog.PREF_LOG);
        final String blog = sp.getString(BootLog.PREF_LOG, "");
        if (bl != null && !blog.isEmpty()) {
            // Android 4.0 n'affiche que 4 lignes : les plus recentes ; journal complet a l'appui.
            String[] lines = blog.split("\n");
            StringBuilder last = new StringBuilder();
            for (int i = Math.max(0, lines.length - 4); i < lines.length; i++) {
                if (last.length() > 0) last.append('\n');
                last.append(lines[i]);
            }
            bl.setSummary(last.toString());
            bl.setOnPreferenceClickListener(new android.preference.Preference.OnPreferenceClickListener() {
                public boolean onPreferenceClick(android.preference.Preference pref) {
                    new android.app.AlertDialog.Builder(SettingsActivity.this)
                            .setTitle(pref.getTitle())
                            .setMessage(blog)
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                    return true;
                }
            });
        }
        android.preference.Preference cr = findPreference(CrashLog.PREF_LAST);
        final String crash = sp.getString(CrashLog.PREF_LAST, "");
        if (cr != null && !crash.isEmpty()) {
            String[] cl = crash.split("\n");
            cr.setSummary(cl[0] + (cl.length > 1 ? "\n" + cl[1] : ""));
            cr.setOnPreferenceClickListener(new android.preference.Preference.OnPreferenceClickListener() {
                public boolean onPreferenceClick(android.preference.Preference pref) {
                    new android.app.AlertDialog.Builder(SettingsActivity.this)
                            .setTitle(pref.getTitle())
                            .setMessage(crash)
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                    return true;
                }
            });
        }
        android.preference.Preference cb = findPreference(BootLog.PREF_COLD);
        String cold = sp.getString(BootLog.PREF_COLD, "");
        if (cb != null) cb.setSummary((cold.isEmpty() ? Tr.s("Aucun depuis l'installation", "None since installation") : cold)
                + " - " + BootLog.freeSpace());
    }
}
