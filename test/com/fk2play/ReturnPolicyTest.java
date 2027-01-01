package com.fk2play;

/** Tests de ReturnPolicy (3.1). */
public class ReturnPolicyTest {
    static int fails;
    static void check(String name, boolean ok) {
        System.out.println((ok ? "  OK   " : "  ECHEC ") + name);
        if (!ok) fails++;
    }
    static final long B = 1700000000000L;
    public static void main(String[] a) {
        check("ecran jamais quitte -> ouvrir", !ReturnPolicy.stayInBackground(0, 0, 0, 0, 500000, 500000, B));
        check("radio, dongle revenu en 20 s -> arriere-plan", ReturnPolicy.stayInBackground(100000, 100000, B, 300000, 320000, 320000, B));
        check("radio, FK2Play tue, absence inconnue -> arriere-plan", ReturnPolicy.stayInBackground(100000, 100000, B, 0, 130000, 130000, B + 900));
        check("radio, dongle absent 10 min -> ouvrir", !ReturnPolicy.stayInBackground(100000, 100000, B, 300000, 900000, 900000, B));
        check("veille du Honda entre-temps -> ouvrir", !ReturnPolicy.stayInBackground(100000, 100000, B, 110000, 150000, 115000, B));
        check("Honda redemarre (compteur plus petit) -> ouvrir", !ReturnPolicy.stayInBackground(500000, 500000, B, 0, 40000, 40000, B + 600000));
        check("Honda redemarre (compteur plus grand) -> ouvrir", !ReturnPolicy.stayInBackground(20000, 20000, B, 0, 40000, 40000, B + 600000));
        // 3.1-beta2
        check("radio, tue -> reste arrete", ReturnPolicy.stayStopped(true, true, 0, 130000));
        check("radio, arret normal (dongle redemarre) -> relance", !ReturnPolicy.stayStopped(true, false, 0, 130000));
        check("tue mais nouveau trajet -> relance", !ReturnPolicy.stayStopped(false, true, 0, 130000));
        check("tue pendant un appel -> relance", !ReturnPolicy.stayStopped(true, true, 100000, 130000));
        check("appel vieux de 40 min -> reste arrete", ReturnPolicy.stayStopped(true, true, 100000, 2500000));
        if (fails > 0) { System.out.println(fails + " ECHEC(S)"); System.exit(1); }
        System.out.println("ReturnPolicy : TOUS LES TESTS PASSENT");
    }
}
