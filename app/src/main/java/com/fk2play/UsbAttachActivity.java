package com.fk2play;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * 3.1 : recoit le branchement du dongle (USB_DEVICE_ATTACHED), sans rien afficher.
 * Ouvre l'ecran CarPlay comme avant, sauf si l'utilisateur l'avait quitte (radio Honda...) et que
 * le dongle n'a fait que redemarrer : la session reprend alors en arriere-plan.
 */
public class UsbAttachActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (CarPlayService.get() == null && ScreenMemory.stayStopped(this, CrashLog.wasKilled(this))) {
            if (ScreenMemory.attachIgnored(this) == 1) {
                BootLog.add(this, "Dongle rebranche : FK2Play avait ete arrete apres la sortie de CarPlay, il reste arrete (radio)",
                        "Dongle back: FK2Play had been killed after CarPlay was left, it stays stopped (radio)");
            }
        } else if (ScreenMemory.stayInBackground(this)) {
            BootLog.add(this, "Dongle rebranche : ecran CarPlay quitte avant, FK2Play reste en arriere-plan",
                    "Dongle back: CarPlay screen was left before, FK2Play stays in the background");
            startService(new Intent(this, CarPlayService.class));
        } else {
            BootLog.add(this, "Dongle branche : ouverture de l'ecran CarPlay", "Dongle plugged in: opening the CarPlay screen");
            startActivity(new Intent(this, CarPlayActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        }
        finish();
    }
}
