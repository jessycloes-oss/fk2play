package com.fk2play;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.preference.PreferenceManager;

/**
 * Demarrage complet du Honda Connect (2.3). Au demarrage « a froid », le mode LastMode du
 * Honda ne relance pas toujours FK2Play et le dongle, deja branche, ne declenche pas
 * USB_DEVICE_ATTACHED. On demarre donc le service CarPlay, qui ouvrira l'ecran CarPlay
 * apres un court delai si le dongle est present (reglage « Demarrage automatique »).
 */
public class BootReceiver extends BroadcastReceiver {
    private static final String SIM_BOOT_FILE = "/data/local/tmp/fk2boot.bin";

    @Override
    public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_SHUTDOWN.equals(i.getAction())) {
            BootLog.shutdown(c);
            return;
        }
        if (!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) return;
        BootLog.coldBoot(c);
        if (!PreferenceManager.getDefaultSharedPreferences(c).getBoolean("auto_start", true)) {
            BootLog.add(c, "Demarrage automatique desactive", "Auto start disabled");
            return;
        }
        Intent svc = new Intent(c, CarPlayService.class).putExtra(CarPlayService.EXTRA_BOOT, true);
        // Test emulateur (APK de debug uniquement) : faux dongle au demarrage complet.
        if ((c.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                && new java.io.File(SIM_BOOT_FILE).exists()) {
            svc.putExtra(CarPlayService.EXTRA_SIM_FILE, SIM_BOOT_FILE);
        }
        c.startService(svc);
    }
}
