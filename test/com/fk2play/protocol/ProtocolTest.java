package com.fk2play.protocol;

import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.*;

/** Tests sans materiel : un faux dongle repond comme un Carlinkit. Lancer : scripts/run_protocol_tests.sh */
public class ProtocolTest {
    static int failures = 0;
    static void check(boolean ok, String what) {
        System.out.println((ok ? "  OK   " : "  ECHEC ") + what);
        if (!ok) failures++;
    }

    /** Faux transport : ce que l'app ecrit est analyse, ce que le "dongle" envoie est lu. */
    static class FakeTransport implements Transport {
        final PipedInputStream fromDongle = new PipedInputStream(1 << 20);
        final PipedOutputStream dongleOut;
        final List<Msg> sent = Collections.synchronizedList(new ArrayList<Msg>());
        final List<Long> sentAt = Collections.synchronizedList(new ArrayList<Long>());
        final ByteArrayOutputStream pending = new ByteArrayOutputStream();
        FakeTransport() throws IOException { dongleOut = new PipedOutputStream(fromDongle); }
        public void readFully(byte[] b, int off, int len) throws IOException {
            int done = 0;
            while (done < len) { int n = fromDongle.read(b, off + done, len - done); if (n < 0) throw new EOFException(); done += n; }
        }
        volatile int writeDelayMs;
        public synchronized void write(byte[] d) throws IOException {
            if (writeDelayMs > 0) try { Thread.sleep(writeDelayMs); } catch (InterruptedException e) { throw new IOException(e); }
            try {
                int[] tl = Msg.decodeHeader(d);
                if (d.length != 16 + tl[1]) throw new IOException("longueur incoherente");
                sent.add(new Msg(tl[0], Arrays.copyOfRange(d, 16, d.length)));
                sentAt.add(System.nanoTime());
            } catch (Msg.ProtocolException e) { throw new IOException(e); }
        }
        public void close() { try { dongleOut.close(); } catch (IOException ignored) {} }
        void dongleSends(Msg m) throws IOException { dongleOut.write(m.encode()); dongleOut.flush(); }
    }

    /** Messages tactiles envoyes depuis « from » : {action, x, microsecondes depuis le precedent}. */
    static List<int[]> touches(FakeTransport tr, int from) {
        List<int[]> r = new ArrayList<int[]>();
        long prev = 0;
        for (int i = from; i < tr.sentAt.size(); i++) {
            Msg m = tr.sent.get(i);
            if (m.type != Msg.TOUCH) continue;
            ByteBuffer b = ByteBuffer.wrap(m.payload).order(ByteOrder.LITTLE_ENDIAN);
            long at = tr.sentAt.get(i);
            r.add(new int[]{b.getInt(), b.getInt(), (int) ((at - prev) / 1000L)});
            prev = at;
        }
        return r;
    }

    static class Recorder implements DongleListener {
        final BlockingQueue<String> events = new LinkedBlockingQueue<String>();
        byte[] lastVideo; int lastAudioType = -1; int lastAudioLen; int lastAudioStream = -1;
        public void onPhoneConnected(int t, boolean w) { events.add("connected:" + t + ":" + w); }
        public void onPhoneDisconnected() { events.add("disconnected"); }
        public void onScreenRejected(int w, int h, boolean r) { events.add("rejected:" + w + "x" + h + ":" + r); }
        public void onVideo(int w, int h, byte[] d, int o, int l) { lastVideo = Arrays.copyOfRange(d, o, o + l); events.add("video:" + w + "x" + h + ":" + l); }
        public void onAudio(int at, int t, byte[] d, int o, int l) { lastAudioStream = at;  lastAudioType = t; lastAudioLen = l; events.add("audio:" + t + ":" + l); }
        public void onAudioCommand(int c) { events.add("audiocmd:" + c); }
        public void onStatus(String m) { }
        public void onError(Exception e) { events.add("error:" + e.getMessage()); }
        String next() throws InterruptedException { String s = events.poll(3, TimeUnit.SECONDS); return s == null ? "(timeout)" : s; }
    }

    /** Contenus envoyes au dongle pour ce fichier, dans l'ordre. */
    static List<byte[]> files(FakeTransport tr, String path) throws Exception {
        List<byte[]> found = new ArrayList<byte[]>();
        synchronized (tr.sent) {
            for (Msg m : tr.sent) {
                if (m.type != Msg.SEND_FILE) continue;
                ByteBuffer b = ByteBuffer.wrap(m.payload).order(ByteOrder.LITTLE_ENDIAN);
                byte[] name = new byte[b.getInt()]; b.get(name);
                byte[] content = new byte[b.getInt()]; b.get(content);
                if (new String(name, "US-ASCII").equals(path + "\0")) found.add(content);
            }
        }
        return found;
    }

    static ByteBuffer le(int n) { return ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN); }

    public static void main(String[] a) throws Exception {
        System.out.println("== Encodage ==");
        byte[] hb = Messages.heartbeat().encode();
        check(hb.length == 16, "heartbeat = 16 octets");
        check(hb[0] == (byte)0xAA && hb[1] == 0x55 && hb[2] == (byte)0xAA && hb[3] == 0x55, "magic 0x55AA55AA little-endian");
        ByteBuffer h = ByteBuffer.wrap(hb).order(ByteOrder.LITTLE_ENDIAN);
        h.getInt(); h.getInt(); int t = h.getInt(); int c = h.getInt();
        check(t == 0xAA && c == ~0xAA, "type 0xAA et controle ~type");

        Msg touch = Messages.touch(Msg.TOUCH_DOWN, 0.5f, 1.2f);
        ByteBuffer tb = ByteBuffer.wrap(touch.payload).order(ByteOrder.LITTLE_ENDIAN);
        check(tb.getInt() == 14 && tb.getInt() == 5000 && tb.getInt() == 10000, "tactile mis a l'echelle 0..10000 et borne");

        Msg sf = Messages.sendNumber("/tmp/screen_dpi", 160);
        ByteBuffer sb = ByteBuffer.wrap(sf.payload).order(ByteOrder.LITTLE_ENDIAN);
        int nl = sb.getInt(); byte[] name = new byte[nl]; sb.get(name);
        check(new String(name, "US-ASCII").equals("/tmp/screen_dpi\0") && sb.getInt() == 4 && sb.getInt() == 160, "SendFile nom NUL-termine + contenu");

        boolean rejected = false;
        try { byte[] bad = hb.clone(); bad[12] = 0; Msg.decodeHeader(bad); } catch (Msg.ProtocolException e) { rejected = true; }
        check(rejected, "en-tete corrompu rejete");

        System.out.println("== Choix du micro ==");
        DongleConfig mc = new DongleConfig();
        check(mc.micCommand() == 7, "par defaut : micro de la voiture (7)");
        mc.useCarMic = false;
        check(mc.micCommand() == 15, "micro voiture decoche : micro du dongle (15)");
        mc.usePhoneMic = true;
        check(mc.micCommand() == 21, "micro de l'iPhone (21)");
        mc.useCarMic = true;
        check(mc.micCommand() == 21, "micro de l'iPhone prioritaire sur celui de la voiture");
        FakeTransport mt = new FakeTransport();
        mc.useCarMic = false;
        new DongleSession(mt, mc, new Recorder()).sendInit();
        int phone = 0, other = 0;
        synchronized (mt.sent) {
            for (Msg m : mt.sent) {
                if (m.type != Msg.COMMAND) continue;
                int cmd = ByteBuffer.wrap(m.payload).order(ByteOrder.LITTLE_ENDIAN).getInt();
                if (cmd == 21) phone++;
                if (cmd == 7 || cmd == 15) other++;
            }
        }
        check(phone == 1 && other == 0, "ouverture : une seule commande de micro, la 21");

        System.out.println("== Session avec faux dongle ==");
        FakeTransport tr = new FakeTransport();
        Recorder rec = new Recorder();
        DongleConfig cfg = new DongleConfig();
        DongleSession s = new DongleSession(tr, cfg, rec);
        s.start();
        Thread.sleep(1300);
        List<Integer> types = new ArrayList<Integer>();
        synchronized (tr.sent) { for (Msg m : tr.sent) types.add(m.type); }
        check(types.size() >= 12, "sequence d'init envoyee (" + types.size() + " messages)");
        check(types.get(0) == Msg.SEND_FILE && types.get(1) == Msg.OPEN, "DPI puis OPEN en tete");
        Msg open = tr.sent.get(1);
        ByteBuffer ob = ByteBuffer.wrap(open.payload).order(ByteOrder.LITTLE_ENDIAN);
        check(ob.getInt() == 800 && ob.getInt() == 480 && ob.getInt() == 30 && ob.getInt() == 5, "OPEN 800x480 30 i/s H.264");
        boolean hasConnect = false;
        synchronized (tr.sent) { for (Msg m : tr.sent) if (m.type == Msg.COMMAND && ByteBuffer.wrap(m.payload).order(ByteOrder.LITTLE_ENDIAN).getInt() == Msg.CMD_WIFI_CONNECT) hasConnect = true; }
        check(hasConnect, "commande wifiConnect envoyee apres 1 s");

        tr.dongleSends(new Msg(Msg.PLUGGED, le(8).putInt(3).putInt(1).array()));
        check(rec.next().equals("connected:3:true"), "PLUGGED -> CarPlay sans fil");

        byte[] h264 = {0,0,0,1,0x67,1,2,3,0,0,0,1,0x65,9,9,9};
        ByteBuffer vb = le(20 + h264.length); vb.putInt(800).putInt(480).putInt(0).putInt(0).putInt(0).put(h264);
        tr.dongleSends(new Msg(Msg.VIDEO_DATA, vb.array()));
        check(rec.next().equals("video:800x480:16") && Arrays.equals(rec.lastVideo, h264), "VIDEO_DATA -> H.264 intact");

        byte[] pcm = new byte[4096];
        ByteBuffer ab = le(12 + pcm.length); ab.putInt(4).putFloat(1f).putInt(1).put(pcm);
        tr.dongleSends(new Msg(Msg.AUDIO_DATA, ab.array()));
        check(rec.next().equals("audio:4:4096"), "AUDIO_DATA PCM 48 kHz");
        check(rec.lastAudioStream == 1, "AUDIO_DATA : flux principal (audioType 1)");

        // 2.3 : alerte (SMS, appareil photo) envoyee en meme temps que la musique, flux 2
        ByteBuffer ab2 = le(12 + 1024); ab2.putInt(2).putFloat(1f).putInt(2).put(new byte[1024]);
        tr.dongleSends(new Msg(Msg.AUDIO_DATA, ab2.array()));
        check(rec.next().equals("audio:2:1024") && rec.lastAudioStream == 2, "AUDIO_DATA : flux alerte (audioType 2) distingue");

        ByteBuffer cb = le(13); cb.putInt(5).putFloat(0f).putInt(3).put((byte) Msg.AUDIO_SIRI_START);
        tr.dongleSends(new Msg(Msg.AUDIO_DATA, cb.array()));
        check(rec.next().equals("audiocmd:8"), "commande audio SIRI_START");

        // Gros message (> 16 Ko) pour verifier la reassemblage
        byte[] big = new byte[300000]; new Random(1).nextBytes(big); big[0]=0;big[1]=0;big[2]=1;big[3]=0x65;
        ByteBuffer bb = le(20 + big.length); bb.putInt(800).putInt(480).putInt(0).putInt(0).putInt(0).put(big);
        tr.dongleSends(new Msg(Msg.VIDEO_DATA, bb.array()));
        check(rec.next().startsWith("video:800x480:300000") && Arrays.equals(rec.lastVideo, big), "trame video de 300 Ko reassemblee");

        tr.dongleSends(new Msg(Msg.HEARTBEAT, null));
        tr.dongleSends(new Msg(Msg.UNPLUGGED, null));
        check(rec.next().equals("disconnected"), "UNPLUGGED -> deconnexion (heartbeat ignore)");

        System.out.println("== Negociation refusee (phase 13) ==");
        String view = "/etc/RiddleBoxData/HU_VIEWAREA_INFO", safe = "/etc/RiddleBoxData/HU_SAFEAREA_INFO";
        for (int phase : new int[]{7, 8, 0}) tr.dongleSends(new Msg(Msg.PHASE, le(4).putInt(phase).array()));
        tr.dongleSends(new Msg(Msg.UNPLUGGED, null));
        check(rec.next().equals("disconnected"), "phases 7, 8 et 0 : aucun refus signale");
        check(files(tr, view).isEmpty() && files(tr, safe).isEmpty(), "zone d'ecran du dongle intacte sans refus");
        for (int i = 0; i < 2; i++) {
            tr.dongleSends(new Msg(Msg.PHASE, le(4).putInt(13).array()));
            check(rec.next().equals("rejected:800x480:" + (i == 0)), "phase 13 -> refus signale (" + (i + 1) + ")");
            tr.dongleSends(new Msg(Msg.UNPLUGGED, null));
            check(rec.next().equals("disconnected"), "puis deconnexion de l'iPhone (" + (i + 1) + ")");
        }
        Thread.sleep(300);
        List<byte[]> v = files(tr, view), sa = files(tr, safe);
        check(v.size() == 1 && sa.size() == 1, "zone d'ecran reecrite une seule fois par session");
        check(v.size() == 1 && Arrays.equals(v.get(0), le(24).putInt(800).putInt(480).putInt(800).putInt(480).putInt(0).putInt(0).array()),
                "zone d'image 800x480 en 0,0");
        check(sa.size() == 1 && Arrays.equals(sa.get(0), le(20).putInt(800).putInt(480).putInt(0).putInt(0).putInt(0).array()),
                "zone de securite 800x480 en 0,0");

        System.out.println("== Tactile (1.7 : envoi asynchrone, glissements fusionnes) ==");
        tr.writeDelayMs = 3;   // USB lent / occupe
        int before = tr.sent.size();
        long t0 = System.nanoTime();
        s.sendTouch(Msg.TOUCH_DOWN, 0.1f, 0.5f);
        for (int i = 1; i <= 60; i++) s.sendTouch(Msg.TOUCH_MOVE, 0.1f + i * 0.01f, 0.5f);
        s.sendTouch(Msg.TOUCH_UP, 0.7f, 0.5f);
        long callMs = (System.nanoTime() - t0) / 1000000L;
        check(callMs < 20, "62 evenements tactiles sans bloquer l'appelant (" + callMs + " ms)");
        Thread.sleep(600);
        tr.writeDelayMs = 0;
        List<Msg> touches = new ArrayList<Msg>();
        synchronized (tr.sent) { for (Msg m : tr.sent.subList(before, tr.sent.size())) if (m.type == Msg.TOUCH) touches.add(m); }
        int moves = 0, lastMoveX = -1;
        for (Msg m : touches) {
            ByteBuffer pb = ByteBuffer.wrap(m.payload).order(ByteOrder.LITTLE_ENDIAN);
            int act = pb.getInt(), x = pb.getInt();
            if (act == Msg.TOUCH_MOVE) { moves++; lastMoveX = x; }
        }
        int firstAct = ByteBuffer.wrap(touches.get(0).payload).order(ByteOrder.LITTLE_ENDIAN).getInt();
        int lastAct = ByteBuffer.wrap(touches.get(touches.size() - 1).payload).order(ByteOrder.LITTLE_ENDIAN).getInt();
        check(firstAct == Msg.TOUCH_DOWN && lastAct == Msg.TOUCH_UP, "appui et relache jamais perdus, dans l'ordre");
        check(moves >= 1 && moves < 60, "glissements fusionnes (" + moves + " envoyes sur 60)");
        check(lastMoveX == 7000, "derniere position du doigt transmise (x=" + lastMoveX + ")");

        System.out.println("== Tactile : option « tous les points » ==");
        int b1 = tr.sent.size();
        s.sendTouchPoint(Msg.TOUCH_DOWN, 0.1f, 0.5f, 0);
        for (int i = 1; i <= 6; i++) s.sendTouchPoint(Msg.TOUCH_MOVE, 0.1f + i * 0.1f, 0.5f, 16);
        s.sendTouchPoint(Msg.TOUCH_UP, 0.7f, 0.5f, 16);
        Thread.sleep(300);
        List<int[]> pts = touches(tr, b1);
        boolean ordered = pts.size() == 8 && pts.get(0)[0] == Msg.TOUCH_DOWN && pts.get(7)[0] == Msg.TOUCH_UP;
        for (int i = 1; ordered && i <= 6; i++) ordered = pts.get(i)[0] == Msg.TOUCH_MOVE && Math.abs(pts.get(i)[1] - 1000 - i * 1000) <= 1;
        check(ordered, "6 points groupes : tous envoyes, dans l'ordre (" + pts.size() + " messages)");
        boolean spaced = pts.size() == 8;
        for (int i = 1; spaced && i < 8; i++) spaced = pts.get(i)[2] >= 6000;
        check(spaced, "points groupes espaces, pas envoyes d'un coup");

        int b2 = tr.sent.size();
        s.sendTouchPoint(Msg.TOUCH_DOWN, 0.1f, 0.5f, 0);
        for (int i = 1; i <= 60; i++) s.sendTouchPoint(Msg.TOUCH_MOVE, 0.1f + i * 0.01f, 0.5f, 16);
        s.sendTouchPoint(Msg.TOUCH_UP, 0.7f, 0.5f, 16);
        Thread.sleep(400);
        pts = touches(tr, b2);
        int n = pts.size();
        check(n >= 3 && n <= 2 + DongleSession.MAX_PENDING_MOVES + 1, "retard limite : " + (n - 2) + " glissements envoyes sur 60");
        check(pts.get(0)[0] == Msg.TOUCH_DOWN && pts.get(n - 1)[0] == Msg.TOUCH_UP && pts.get(n - 2)[1] == 7000,
                "appui, derniere position et relache jamais perdus");
        int maxStep = 0;
        for (int i = 1; i < n; i++) maxStep = Math.max(maxStep, pts.get(i)[1] - pts.get(i - 1)[1]);
        check(maxStep <= 2000, "file pleine : points repartis, pas de saut final (plus grand pas " + maxStep + " sur 6000)");

        Thread.sleep(2300);
        int beats = 0;
        synchronized (tr.sent) { for (Msg m : tr.sent) if (m.type == Msg.HEARTBEAT) beats++; }
        check(beats >= 1, "heartbeat envoye toutes les 2 s (" + beats + ")");

        s.stop();
        System.out.println(failures == 0 ? "\nTOUS LES TESTS PASSENT" : "\n" + failures + " ECHEC(S)");
        System.exit(failures == 0 ? 0 : 1);
    }
}
