package com.fk2play;

import java.util.LinkedHashMap;
import java.util.Map;

/** Tests de HondaDiff (3.0-test, 6e livraison). */
public class HondaDiffTest {
    static int fails;
    static void check(String name, boolean ok) {
        System.out.println((ok ? "  OK   " : "  ECHEC ") + name);
        if (!ok) fails++;
    }
    static Map<String, String> m(String... kv) {
        Map<String, String> r = new LinkedHashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) r.put(kv[i], kv[i + 1]);
        return r;
    }
    public static void main(String[] a) {
        HondaDiff d = new HondaDiff();
        check("premiere lecture -> null", d.update(m("acc", "1", "clock", "0"), 0) == null);
        check("rien ne change -> vide", "".equals(d.update(m("acc", "1", "clock", "0"), 1000)));
        String r = d.update(m("acc", "0", "clock", "0"), 2000);
        check("acc change -> note : " + r, "acc 1 -> 0".equals(r));
        // horloge qui change chaque seconde : notee 7 fois puis en sourdine
        String last = "";
        int noted = 0;
        for (int i = 1; i <= 20; i++) {
            last = d.update(m("acc", "0", "clock", String.valueOf(i)), 2000 + i * 1000);
            if (!last.isEmpty()) noted++;
        }
        check("champ bavard mis en sourdine apres 7 changements (" + noted + ")", noted == HondaDiff.NOISY_MAX + 1);
        r = d.update(m("acc", "1", "clock", "99"), 30000);
        check("acc toujours note malgre la sourdine de clock : " + r, "acc 0 -> 1".equals(r));
        String r2 = d.update(m("acc", "1", "clock", "99", "nouveau", "5"), 31000);
        check("nouveau champ : " + r2, "nouveau null -> 5".equals(r2));
        if (fails > 0) { System.out.println("HondaDiff : " + fails + " ECHEC(S)"); System.exit(1); }
        System.out.println("HondaDiff : TOUS LES TESTS PASSENT");
    }
}
