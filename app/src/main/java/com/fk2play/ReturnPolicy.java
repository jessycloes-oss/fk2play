package com.fk2play;

/**
 * 3.1 : faut-il ouvrir l'ecran CarPlay quand le dongle (re)apparait sur l'USB ?
 *
 * Avant, oui, toujours : si le dongle redemarrait pendant que l'on ecoutait la radio Honda,
 * FK2Play revenait par-dessus (issues #5 et #6). Desormais, si l'utilisateur avait quitte
 * l'ecran CarPlay et que le dongle n'a disparu qu'un court instant, FK2Play reste en
 * arriere-plan. Moteur coupe, veille ou redemarrage du Honda : ouverture automatique comme avant.
 *
 * Java pur (teste sans Android). Temps en ms ; 0 = inconnu.
 */
public final class ReturnPolicy {
    /** Au-dela, c'est un nouveau trajet et non un simple redemarrage du dongle. */
    static final long MAX_GONE_MS = 60000;
    /** Ecart entre temps reel et temps eveille qui signale une veille du Honda. */
    static final long SLEEP_MS = 5000;
    /** Tolerance sur l'heure de demarrage calculee. */
    static final long BOOT_TOLERANCE_MS = 120000;

    private ReturnPolicy() {}

    /** Apres un appel, l'arret force n'est plus attribue a l'appel au-dela de ce delai. */
    static final long CALL_MS = 1800000;

    /**
     * 3.1-beta2 (issue #5) : le Honda tue FK2Play pendant la radio, et chaque retour du dongle le
     * relancait (toutes les 15 s), ce qui coupait la radio. Arrete de force apres avoir quitte
     * CarPlay, FK2Play ne redemarre plus avant que l'utilisateur ne l'ouvre. Exception : arret
     * pendant un appel (issue #13), ou CarPlay doit se reconnecter tout seul.
     */
    static boolean stayStopped(boolean stayInBackground, boolean killedOrStopped, long callElapsed, long nowElapsed) {
        boolean call = callElapsed > 0 && nowElapsed >= callElapsed && nowElapsed - callElapsed < CALL_MS;
        return stayInBackground && killedOrStopped && !call;
    }

    static boolean stayInBackground(long leftElapsed, long leftUptime, long leftBoot,
                                    long goneElapsed, long nowElapsed, long nowUptime, long nowBoot) {
        if (leftElapsed <= 0 || nowElapsed < leftElapsed) return false;              // pas quitte, ou redemarrage
        if (Math.abs(nowBoot - leftBoot) > BOOT_TOLERANCE_MS) return false;           // autre demarrage
        long slept = (nowElapsed - leftElapsed) - (nowUptime - leftUptime);
        if (slept > SLEEP_MS) return false;                                           // veille entre-temps
        return goneElapsed < leftElapsed || nowElapsed - goneElapsed <= MAX_GONE_MS;  // courte absence
    }
}
