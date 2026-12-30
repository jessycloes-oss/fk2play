package com.fk2play.audio;

public class AudioGapsTest {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("  OK  " + what);
    }

    public static void main(String[] a) {
        System.out.println("== Coupures de la musique ==");
        AudioGaps g = new AudioGaps();
        check(!g.dataArrived(100), "lecture normale : pas de coupure");
        check(g.takeSummary() == null, "rien a noter au journal");
        g.trackEmpty(1000);
        g.trackEmpty(1100);
        check(g.dataArrived(1300), "reprise apres 300 ms : une coupure");
        check(g.text().contains(": 1,") && g.text().contains("300 ms"), "duree comptee depuis le premier constat");
        g.trackEmpty(5000);
        check(!g.dataArrived(9000), "4 s sans son : pause, pas une coupure");
        g.trackEmpty(10000);
        check(g.dataArrived(10100), "seconde coupure");
        check(g.takeSummary().contains(": 2,"), "journal : 2 coupures");
        check(g.takeSummary() == null && g.text().contains(": 2,"), "journal remis a zero, total conserve");
    }
}
