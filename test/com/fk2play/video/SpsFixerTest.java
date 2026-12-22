package com.fk2play.video;

/** Tests de SpsFixer (Java pur). SPS d'un flux x264 baseline 800x480, en 3 variantes. */
public class SpsFixerTest {
    static int failures;

    static void ok(boolean c, String m) {
        System.out.println((c ? "  OK   " : "  ECHEC ") + m);
        if (!c) failures++;
    }

    static void check(String name, byte[] sps) {
        byte[] fixed = SpsFixer.fixAccessUnit(sps, sps.length);
        ok(fixed != null && SpsFixer.lastInfo.endsWith("reorder 0, dpb 1"), name + " : SPS reecrit (" + SpsFixer.lastInfo + ")");
        byte[] again = fixed == null ? null : SpsFixer.fixAccessUnit(fixed, fixed.length);
        ok(fixed != null && again == null && SpsFixer.lastInfo.contains("deja immediat"), name + " : relu comme deja immediat");
    }

    public static void main(String[] a) {
        check("novui", new byte[]{0,0,0,1,103,66,-64,31,-38,3,32,-10,64});
        check("norestrict", new byte[]{0,0,0,1,103,66,-64,31,-38,3,32,-10,-64,68,0,0,3,0,4,0,0,3,0,-16,16});
        check("dpb12", new byte[]{0,0,0,1,103,66,-64,31,-38,3,32,-10,-64,68,0,0,3,0,4,0,0,3,0,-16,54,-126,33,22,54});
        byte[] x264 = new byte[]{0,0,0,1,103,66,-64,31,-38,3,32,-10,-64,68,0,0,3,0,4,0,0,3,0,-16,60,96,-54,-128};
        ok(SpsFixer.fixAccessUnit(x264, x264.length) == null, "SPS x264 deja correct : laisse tel quel");
        byte[] junk = {0, 0, 0, 1, 0x67, 1};
        ok(SpsFixer.fixAccessUnit(junk, junk.length) == null, "SPS tronque : laisse tel quel, sans plantage");
        byte[] noSps = {0, 0, 0, 1, 0x65, 1, 2, 3};
        ok(SpsFixer.fixAccessUnit(noSps, noSps.length) == null, "image sans SPS : inchangee");
        if (failures > 0) { System.out.println(failures + " ECHEC(S)"); System.exit(1); }
        System.out.println("SPS : TOUS LES TESTS PASSENT");
    }
}
