package com.fk2play.usb;

/** Tests de UsbRecovery (3.1-beta2). */
public class UsbRecoveryTest {
    static int fails;
    static void check(String name, boolean ok) {
        System.out.println((ok ? "  OK   " : "  ECHEC ") + name);
        if (!ok) fails++;
    }
    public static void main(String[] a) {
        UsbRecovery r = new UsbRecovery();
        check("1er echec : simple relance a 3 s", r.failed(100) == 1 && !r.shouldReset() && r.retryMs() == 3000);
        check("2e echec : reinitialisation", r.failed(100) == 2 && r.shouldReset());
        r.resetDone();
        check("une seule reinitialisation par palier", !r.shouldReset());
        r.failed(0);
        check("3e : rien", !r.shouldReset());
        r.failed(0);
        check("4e : seconde reinitialisation", r.shouldReset());
        r.resetDone();
        r.failed(0);
        check("5e : pas encore de message", !r.askReplug());
        r.failed(0);
        check("6e : rebrancher, relance a 15 s", r.askReplug() && r.retryMs() == 15000 && r.worthLogging());
        r.failed(0);
        check("7e : pas de ligne au journal", !r.worthLogging());
        check("session de 60 s puis erreur : on repart a 1", r.failed(60000) == 1 && !r.askReplug());
        r.failed(0);
        check("nouvelle serie : reinitialisation de nouveau possible", r.shouldReset());
        r.clear();
        check("iPhone connecte : zero", r.failures() == 0 && !r.shouldReset());
        if (fails > 0) { System.out.println(fails + " ECHEC(S)"); System.exit(1); }
        System.out.println("UsbRecovery : TOUS LES TESTS PASSENT");
    }
}
