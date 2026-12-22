package com.fk2play.video;

/**
 * 3.0 : « affichage immediat » pour le decodeur materiel du Tegra.
 *
 * Mesure en voiture : 403 ms en moyenne (jusqu'a 1,9 s) entre l'arrivee d'une image et son
 * affichage, alors que l'iPhone repond en 157 ms. Sans indication dans le SPS H.264 (parametres
 * de la sequence), un decodeur doit supposer que des images peuvent arriver dans le desordre et
 * en garde jusqu'a une dizaine en reserve (taille maximale du tampon d'images pour le niveau)
 * avant d'en afficher une. Quand l'ecran bouge peu, l'iPhone envoie peu d'images et la reserve
 * met des secondes a se vider.
 *
 * On reecrit donc le SPS pour y ajouter (ou corriger) « bitstream_restriction » :
 * max_num_reorder_frames = 0 et max_dec_frame_buffering = nombre d'images de reference (1 en
 * general) -> le decodeur affiche chaque image des qu'elle est decodee. Technique classique des
 * recepteurs de video en direct. Le reste du SPS est recopie bit pour bit.
 */
public final class SpsFixer {
    private SpsFixer() {}

    /** Derniere analyse, pour le journal (null si aucun SPS vu). */
    public static volatile String lastInfo;

    // ------------------------------------------------------------------ Lecture / ecriture de bits

    private static final class Reader {
        final byte[] b; final int end; int pos; // pos en bits
        Reader(byte[] b, int off, int len) { this.b = b; this.pos = off * 8; this.end = (off + len) * 8; }
        int bit() {
            if (pos >= end) throw new IllegalStateException("fin du SPS");
            int v = (b[pos >> 3] >> (7 - (pos & 7))) & 1;
            pos++;
            return v;
        }
        int bits(int n) { int v = 0; for (int i = 0; i < n; i++) v = (v << 1) | bit(); return v; }
        int ue() {
            int zeros = 0;
            while (bit() == 0) { if (++zeros > 31) throw new IllegalStateException("ue"); }
            return zeros == 0 ? 0 : (1 << zeros) - 1 + bits(zeros);
        }
        int se() { int k = ue(); return (k & 1) != 0 ? (k + 1) / 2 : -(k / 2); }
    }

    private static final class Writer {
        byte[] b = new byte[64]; int pos;
        void bit(int v) {
            if ((pos >> 3) >= b.length) { byte[] n = new byte[b.length * 2]; System.arraycopy(b, 0, n, 0, b.length); b = n; }
            if (v != 0) b[pos >> 3] |= (byte) (0x80 >> (pos & 7));
            pos++;
        }
        void bits(int v, int n) { for (int i = n - 1; i >= 0; i--) bit((v >> i) & 1); }
        void ue(int v) {
            int x = v + 1, len = 32 - Integer.numberOfLeadingZeros(x);
            for (int i = 0; i < len - 1; i++) bit(0);
            bits(x, len);
        }
        /** Recopie les bits [from, to[ de la lecture. */
        void copy(Reader r, int from, int to) {
            for (int p = from; p < to; p++) bit((r.b[p >> 3] >> (7 - (p & 7))) & 1);
        }
        byte[] finishWithTrailingBits() {
            bit(1);
            while ((pos & 7) != 0) bit(0);
            byte[] out = new byte[pos >> 3];
            System.arraycopy(b, 0, out, 0, out.length);
            return out;
        }
    }

    // ------------------------------------------------------------------ Echappement (0x000003)

    private static byte[] unescape(byte[] d, int off, int len) {
        byte[] out = new byte[len];
        int n = 0, zeros = 0;
        for (int i = off; i < off + len; i++) {
            int v = d[i] & 0xFF;
            if (zeros >= 2 && v == 3) { zeros = 0; continue; }
            out[n++] = (byte) v;
            zeros = v == 0 ? zeros + 1 : 0;
        }
        byte[] r = new byte[n];
        System.arraycopy(out, 0, r, 0, n);
        return r;
    }

    private static byte[] escape(byte[] d) {
        byte[] out = new byte[d.length * 3 / 2 + 4];
        int n = 0, zeros = 0;
        for (byte x : d) {
            int v = x & 0xFF;
            if (zeros >= 2 && v <= 3) { out[n++] = 3; zeros = 0; }
            out[n++] = x;
            zeros = v == 0 ? zeros + 1 : 0;
        }
        byte[] r = new byte[n];
        System.arraycopy(out, 0, r, 0, n);
        return r;
    }

    // ------------------------------------------------------------------ SPS

    private static void skipScalingList(Reader r, int size) {
        int last = 8, next = 8;
        for (int j = 0; j < size; j++) {
            if (next != 0) next = (last + r.se() + 256) % 256;
            last = next == 0 ? last : next;
        }
    }

    private static void skipHrd(Reader r) {
        int cpbCnt = r.ue() + 1;
        r.bits(4); r.bits(4);
        for (int i = 0; i < cpbCnt; i++) { r.ue(); r.ue(); r.bit(); }
        r.bits(5); r.bits(5); r.bits(5); r.bits(5);
    }

    /**
     * Reecrit un SPS (charge utile RBSP, sans l'octet d'en-tete NAL) ; renvoie le nouveau RBSP,
     * ou null s'il est deja correct ou illisible.
     */
    static byte[] fixRbsp(byte[] rbsp) {
        Reader r = new Reader(rbsp, 0, rbsp.length);
        int profile = r.bits(8);
        r.bits(8);
        int level = r.bits(8);
        r.ue();
        if (profile == 100 || profile == 110 || profile == 122 || profile == 244 || profile == 44
                || profile == 83 || profile == 86 || profile == 118 || profile == 128
                || profile == 138 || profile == 139 || profile == 134 || profile == 135) {
            int chroma = r.ue();
            if (chroma == 3) r.bit();
            r.ue(); r.ue(); r.bit();
            if (r.bit() == 1) {
                for (int i = 0; i < (chroma != 3 ? 8 : 12); i++) {
                    if (r.bit() == 1) skipScalingList(r, i < 6 ? 16 : 64);
                }
            }
        }
        r.ue();
        int pocType = r.ue();
        if (pocType == 0) {
            r.ue();
        } else if (pocType == 1) {
            r.bit(); r.se(); r.se();
            int n = r.ue();
            for (int i = 0; i < n; i++) r.se();
        }
        int numRef = r.ue();
        r.bit();
        int wMbs = r.ue() + 1, hMap = r.ue() + 1;
        int frameMbsOnly = r.bit();
        if (frameMbsOnly == 0) r.bit();
        r.bit();
        if (r.bit() == 1) { r.ue(); r.ue(); r.ue(); r.ue(); }
        int vuiFlagPos = r.pos;
        int vuiPresent = r.bit();
        int wantDpb = Math.max(1, numRef);
        String before;
        Writer w = new Writer();
        if (vuiPresent == 0) {
            before = "VUI absente";
            w.copy(r, 0, vuiFlagPos);
            w.bit(1);                 // vui_parameters_present_flag
            for (int i = 0; i < 8; i++) w.bit(0);  // aspect, overscan, signal, chroma loc, timing, nal hrd, vcl hrd, pic_struct
        } else {
            if (r.bit() == 1) { if (r.bits(8) == 255) { r.bits(16); r.bits(16); } }
            if (r.bit() == 1) r.bit();
            if (r.bit() == 1) { r.bits(3); r.bit(); if (r.bit() == 1) { r.bits(8); r.bits(8); r.bits(8); } }
            if (r.bit() == 1) { r.ue(); r.ue(); }
            if (r.bit() == 1) { r.bits(32); r.bits(32); r.bit(); }
            int nal = r.bit(); if (nal == 1) skipHrd(r);
            int vcl = r.bit(); if (vcl == 1) skipHrd(r);
            if (nal == 1 || vcl == 1) r.bit();
            r.bit();
            int restrictPos = r.pos;
            if (r.bit() == 1) {
                r.bit(); r.ue(); r.ue(); r.ue(); r.ue();
                int reorder = r.ue(), dpb = r.ue();
                before = "reorder " + reorder + ", dpb " + dpb;
                if (reorder == 0 && dpb <= wantDpb) {
                    lastInfo = info(profile, level, wMbs, hMap, frameMbsOnly, numRef, before + " (deja immediat)");
                    return null;
                }
            } else {
                before = "sans restriction";
            }
            w.copy(r, 0, restrictPos);
        }
        // bitstream_restriction
        w.bit(1);
        w.bit(1);       // motion_vectors_over_pic_boundaries_flag
        w.ue(2);        // max_bytes_per_pic_denom (defaut)
        w.ue(1);        // max_bits_per_mb_denom (defaut)
        w.ue(16);       // log2_max_mv_length_horizontal (defaut)
        w.ue(16);       // log2_max_mv_length_vertical (defaut)
        w.ue(0);        // max_num_reorder_frames
        w.ue(wantDpb);  // max_dec_frame_buffering
        lastInfo = info(profile, level, wMbs, hMap, frameMbsOnly, numRef, before + " -> reorder 0, dpb " + wantDpb);
        return w.finishWithTrailingBits();
    }

    private static String info(int profile, int level, int wMbs, int hMap, int frameMbsOnly, int numRef, String vui) {
        return com.fk2play.Tr.s("SPS iPhone : profil ", "iPhone SPS: profile ") + profile
                + com.fk2play.Tr.s(", niveau ", ", level ") + level + ", " + (wMbs * 16) + "x" + (hMap * 16 * (2 - frameMbsOnly))
                + ", ref " + numRef + ", " + vui;
    }

    /**
     * Unite d'acces Annex-B : si elle contient un SPS a corriger, renvoie une nouvelle unite
     * (copie) ; sinon null. Ne leve jamais d'exception (un SPS illisible est laisse tel quel).
     */
    public static byte[] fixAccessUnit(byte[] d, int len) {
        try {
            int i = 0;
            while (i + 3 < len) {
                int sc = startCode(d, i, len);
                if (sc < 0) return null;
                int nalStart = sc;
                int next = startCode(d, nalStart, len);
                int nalEnd = next < 0 ? len : next - (next >= 4 && d[next - 4] == 0 ? 4 : 3);
                if ((d[nalStart] & 0x1F) == 7 && nalEnd - nalStart > 4) {
                    byte[] rbsp = unescape(d, nalStart + 1, nalEnd - nalStart - 1);
                    byte[] fixed = fixRbsp(rbsp);
                    if (fixed == null) return null;
                    byte[] payload = escape(fixed);
                    int newLen = nalStart + 1 + payload.length + (len - nalEnd);
                    byte[] out = new byte[newLen];
                    System.arraycopy(d, 0, out, 0, nalStart + 1);
                    System.arraycopy(payload, 0, out, nalStart + 1, payload.length);
                    System.arraycopy(d, nalEnd, out, nalStart + 1 + payload.length, len - nalEnd);
                    return out;
                }
                if (next < 0) return null;
                i = next - 3;
                if (i <= sc) i = sc + 1;
            }
        } catch (RuntimeException e) {
            lastInfo = "SPS illisible : " + e.getMessage();
        }
        return null;
    }

    /** Position juste apres le prochain code de debut (00 00 01) a partir de from, ou -1. */
    private static int startCode(byte[] d, int from, int len) {
        for (int i = from; i + 2 < len; i++) {
            if (d[i] == 0 && d[i + 1] == 0 && d[i + 2] == 1) return i + 3;
        }
        return -1;
    }
}
