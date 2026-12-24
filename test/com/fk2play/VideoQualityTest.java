package com.fk2play;

import android.os.SystemClock;

/** Seances de mesure de fluidite. Lancer : scripts/run_protocol_tests.sh */
public class VideoQualityTest {
    static int failures = 0;
    static void check(boolean ok, String what) {
        System.out.println((ok ? "  OK   " : "  ECHEC ") + what);
        if (!ok) failures++;
    }

    /** n images recues et affichees, une toutes les 50 ms (20 i/s). */
    static void frames(int n) {
        for (int i = 0; i < n; i++) {
            SystemClock.now += 50;
            VideoQuality.received();
            VideoQuality.shown(10);
        }
    }

    public static void main(String[] a) {
        java.util.Locale.setDefault(java.util.Locale.ENGLISH);
        VideoQuality.sessionStart();          // ecran CarPlay ouvert
        frames(400);
        String first = VideoQuality.sessionEnd();   // iPhone perdu, ecran toujours affiche
        check(first != null && first.contains("20 s"), "bilan a la perte de l'iPhone");
        check(VideoQuality.sessionEnd() == null, "pas de second bilan sans nouvelle seance");

        SystemClock.now += 60000;             // une minute sans iPhone
        VideoQuality.resume();                // les images reviennent
        frames(400);
        check(VideoQuality.diagnostic().startsWith("Running - "), "mesure relancee apres la reconnexion");
        VideoQuality.resume();                // deja en cours : ne doit rien effacer
        String second = VideoQuality.sessionEnd();
        check(second != null && second.contains("received 20.0 fps") && second.contains("20 s"),
                "la minute sans iPhone ne compte pas, la mesure en cours est gardee");

        VideoQuality.sessionStart();          // ecran rouvert pendant que l'iPhone est absent
        SystemClock.now += 60000;
        VideoQuality.resume();
        frames(400);
        String third = VideoQuality.sessionEnd();
        check(third != null && third.contains("received 20.0 fps"), "l'attente de la premiere image ne compte pas");

        System.out.println(failures == 0 ? "VideoQuality : TOUS LES TESTS PASSENT" : "VideoQuality : " + failures + " ECHEC(S)");
        if (failures > 0) System.exit(1);
    }
}
