package com.fk2play.protocol;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * Pilote une session avec le dongle : sequence d'initialisation, battement de coeur
 * toutes les 2 s, lecture et distribution des messages.
 */
public class DongleSession {
    /** Debut du message d'etat "dongle pret" (FR / EN), reconnu par CarPlayService. */
    public static final String READY_PREFIX_FR = "Dongle initialise";
    public static final String READY_PREFIX_EN = "Dongle initialized";
    private static final long HEARTBEAT_MS = 2000;

    private final Transport transport;
    private final DongleConfig config;
    private final DongleListener listener;
    private final Object writeLock = new Object();

    private volatile boolean running;
    private Thread readerThread;
    private Thread heartbeatThread;
    private Thread closerThread;
    private Thread writerThread;
    /** Messages de l'interface (tactile, commandes) envoyes par un thread dedie. */
    private final ArrayDeque<Msg> outbox = new ArrayDeque<Msg>();
    private static final int OUTBOX_MAX = 64;
    /**
     * Option « tous les points d'un glissement » : au plus MAX_PENDING_MOVES points en attente, espaces
     * d'au plus MAX_MOVE_GAP_MS. Une file pleine se vide donc en 64 ms environ une fois le doigt leve.
     */
    static final int MAX_PENDING_MOVES = 8;
    static final int MAX_MOVE_GAP_MS = 8;
    /** Zone d'ecran du dongle deja reecrite pendant cette session (une seule fois suffit). */
    private boolean areaReset;

    public DongleSession(Transport transport, DongleConfig config, DongleListener listener) {
        this.transport = transport;
        this.config = config;
        this.listener = listener;
    }

    public void start() throws IOException {
        running = true;
        sendInit();

        readerThread = new Thread(new Runnable() {
            public void run() { readLoop(); }
        }, "dongle-reader");
        readerThread.setPriority(Thread.MAX_PRIORITY);
        readerThread.start();

        heartbeatThread = new Thread(new Runnable() {
            public void run() { heartbeatLoop(); }
        }, "dongle-heartbeat");
        heartbeatThread.start();

        writerThread = new Thread(new Runnable() {
            public void run() { writeLoop(); }
        }, "dongle-writer");
        writerThread.setPriority(Thread.MAX_PRIORITY);
        writerThread.start();
    }

    /** Sequence d'ouverture (ordre repris de node-carplay). */
    void sendInit() throws IOException {
        DongleConfig c = config;
        send(Messages.sendNumber("/tmp/screen_dpi", c.dpi));
        send(Messages.open(c));
        send(Messages.sendNumber("/tmp/night_mode", c.nightMode ? 1 : 0));
        send(Messages.sendNumber("/tmp/hand_drive_mode", c.handDrive));
        send(Messages.sendNumber("/tmp/charge_mode", 1));
        send(Messages.sendString("/etc/box_name", c.boxName));
        send(Messages.boxSettings(c, System.currentTimeMillis() / 1000L));
        send(Messages.command(Msg.CMD_WIFI_ENABLE));
        send(Messages.command(c.wifi5g ? Msg.CMD_WIFI_5G : Msg.CMD_WIFI_24G));
        send(Messages.command(c.useCarMic ? Msg.CMD_MIC_CAR : Msg.CMD_MIC_BOX));
        send(Messages.command(c.audioOverUsb ? Msg.CMD_AUDIO_TRANSFER_OFF : Msg.CMD_AUDIO_TRANSFER_ON));
        listener.onStatus(com.fk2play.Tr.fr() ? READY_PREFIX_FR + ", en attente de l'iPhone..." : READY_PREFIX_EN + ", waiting for the iPhone...");
        // Demande de connexion auto au dernier iPhone apparie (sans fil)
        new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(1000);
                    if (running) send(Messages.command(Msg.CMD_WIFI_CONNECT));
                } catch (Exception ignored) { }
            }
        }, "dongle-autoconnect").start();
    }

    public void send(Msg m) throws IOException {
        byte[] data = m.encode();
        synchronized (writeLock) {
            transport.write(data);
        }
    }

    /**
     * Envoi asynchrone depuis l'UI ou le thread USB : ne bloque jamais l'appelant (le transfert
     * USB se fait dans le thread « dongle-writer » ; les erreurs remontent via onError).
     * Les glissements du doigt en attente sont fusionnes : seule la derniere position part,
     * l'iPhone suit donc le doigt sans retard meme si l'USB est occupe.
     */
    public void sendQuietly(Msg m) {
        synchronized (outbox) {
            if (m.type == Msg.TOUCH && Messages.isTouchMove(m)) {
                Msg last = outbox.peekLast();
                if (last != null && last.type == Msg.TOUCH && Messages.isTouchMove(last)) {
                    if (m.gapMs == 0) outbox.pollLast();
                    else if (pendingMoves() >= MAX_PENDING_MOVES) thinPendingMoves(m);
                }
            }
            if (outbox.size() >= OUTBOX_MAX) outbox.pollFirst();
            outbox.addLast(m);
            outbox.notify();
        }
    }

    public void sendTouch(int action, float x, float y) {
        sendQuietly(Messages.touch(action, x, y));
    }

    /**
     * Comme sendTouch, mais les glissements en attente ne sont pas fusionnes : l'iPhone recoit tout le
     * trajet du doigt. Le message n'a pas d'heure : des points envoyes d'un coup feraient croire a un
     * geste tres rapide. On garde donc un ecart entre eux (elapsedMs = temps depuis le point precedent).
     */
    public void sendTouchPoint(int action, float x, float y, long elapsedMs) {
        Msg m = Messages.touch(action, x, y);
        if (action != Msg.TOUCH_DOWN) {
            m.gapMs = (int) Math.max(1, Math.min(MAX_MOVE_GAP_MS, elapsedMs));
            m.spanMs = Math.max(1, elapsedMs);
        }
        sendQuietly(m);
    }

    /** Glissements en attente a la fin de la file (a appeler avec le verrou outbox). */
    private int pendingMoves() {
        int n = 0;
        for (Iterator<Msg> it = outbox.descendingIterator(); it.hasNext(); n++) {
            Msg p = it.next();
            if (p.type != Msg.TOUCH || !Messages.isTouchMove(p)) break;
        }
        return n;
    }

    /**
     * File pleine : on retire le glissement le plus rapproche de ses voisins dans le temps, pour garder
     * des points repartis sur tout le trajet. Retirer toujours le dernier ferait un saut en fin de geste,
     * juste avant le relache. « added » est le point qui va etre ajoute (verrou outbox tenu).
     */
    private void thinPendingMoves(Msg added) {
        Msg next = added, drop = null, heir = null;
        for (Iterator<Msg> it = outbox.descendingIterator(); it.hasNext(); ) {
            Msg p = it.next();
            if (p.type != Msg.TOUCH || !Messages.isTouchMove(p)) break;
            if (drop == null || p.spanMs + next.spanMs < drop.spanMs + heir.spanMs) {
                drop = p;
                heir = next;
            }
            next = p;
        }
        if (drop == null) return;
        heir.spanMs += drop.spanMs;
        outbox.removeLastOccurrence(drop);
    }

    public void sendCommand(int cmd) {
        sendQuietly(Messages.command(cmd));
    }

    private void writeLoop() {
        long lastTouchAt = System.nanoTime();
        while (running) {
            Msg m;
            synchronized (outbox) {
                while (running && outbox.isEmpty()) {
                    try {
                        outbox.wait(500);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                m = outbox.pollFirst();
            }
            if (m == null) continue;
            if (m.gapMs > 0) {
                long waitMs = m.gapMs - (System.nanoTime() - lastTouchAt) / 1000000L;
                if (waitMs > 0) {
                    try {
                        Thread.sleep(waitMs);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
            try {
                send(m);
                if (m.type == Msg.TOUCH) lastTouchAt = System.nanoTime();
            } catch (IOException e) {
                if (running) listener.onError(e);
                return;
            }
        }
    }

    /**
     * Arret non bloquant (appelable depuis le thread UI sans risque d'ANR).
     * Le lien USB n'est ferme qu'une fois le thread de lecture sorti : fermer la connexion
     * pendant qu'un autre thread est dans bulkTransfer() peut faire planter le natif d'Android 4.0.
     */
    public synchronized void stop() {
        if (closerThread != null) return;
        running = false;
        final Thread r = readerThread, h = heartbeatThread, w = writerThread;
        if (h != null) h.interrupt();
        if (r != null) r.interrupt();
        if (w != null) w.interrupt();
        closerThread = new Thread(new Runnable() {
            public void run() {
                try {
                    if (r != null) r.join(2000);
                    if (h != null) h.join(1500);
                    if (w != null) w.join(1500);
                } catch (InterruptedException ignored) { }
                synchronized (writeLock) {
                    transport.close();
                }
            }
        }, "dongle-closer");
        closerThread.start();
    }

    /** Attend la liberation complete du dongle (a appeler hors thread UI avant de rouvrir). */
    public void awaitTermination(long ms) {
        Thread c;
        synchronized (this) { c = closerThread; }
        if (c == null) return;
        try { c.join(ms); } catch (InterruptedException ignored) { }
    }

    public boolean isRunning() {
        return running;
    }

    private void heartbeatLoop() {
        while (running) {
            try {
                Thread.sleep(HEARTBEAT_MS);
                send(Messages.heartbeat());
            } catch (InterruptedException e) {
                return;
            } catch (IOException e) {
                if (running) listener.onError(e);
                return;
            }
        }
    }

    private void readLoop() {
        byte[] header = new byte[Msg.HEADER_SIZE];
        byte[] payload = new byte[512 * 1024];
        while (running) {
            try {
                transport.readFully(header, 0, Msg.HEADER_SIZE);
                int[] tl = Msg.decodeHeader(header);
                int type = tl[0], len = tl[1];
                if (len > payload.length) payload = new byte[len];
                if (len > 0) transport.readFully(payload, 0, len);
                dispatch(type, payload, len);
            } catch (Msg.ProtocolException e) {
                // Desynchronisation : on signale et on continue (le prochain en-tete valide resynchronise
                // rarement ; en pratique il faut relancer la session)
                listener.onError(e);
                running = false;
            } catch (IOException e) {
                if (running) listener.onError(e);
                running = false;
            } catch (RuntimeException e) {
                listener.onError(e);
            }
        }
    }

    void dispatch(int type, byte[] p, int len) {
        ByteBuffer b = ByteBuffer.wrap(p, 0, len).order(ByteOrder.LITTLE_ENDIAN);
        switch (type) {
            case Msg.PLUGGED: {
                int phoneType = len >= 4 ? b.getInt() : 0;
                boolean wireless = len >= 8 && b.getInt() == 1;
                listener.onPhoneConnected(phoneType, wireless);
                break;
            }
            case Msg.UNPLUGGED:
                listener.onPhoneDisconnected();
                break;
            case Msg.VIDEO_DATA: {
                if (len <= 20) break;
                int w = b.getInt();
                int h = b.getInt();
                listener.onVideo(w, h, p, 20, len - 20);
                break;
            }
            case Msg.AUDIO_DATA: {
                if (len < 12) break;
                int decodeType = b.getInt();
                b.getFloat(); // volume
                int audioType = b.getInt();
                int rest = len - 12;
                if (rest == 1) {
                    listener.onAudioCommand(p[12] & 0xFF);
                } else if (rest == 4) {
                    // volumeDuration : ignore
                } else if (rest > 0) {
                    listener.onAudio(audioType, decodeType, p, 12, rest);
                }
                break;
            }
            case Msg.PHASE: {
                int phase = len >= 4 ? b.getInt() : -1;
                listener.onStatus(com.fk2play.Tr.s("Phase dongle : ", "Dongle phase: ") + phase);
                if (phase == Msg.PHASE_REJECTED) {
                    // Vu avec un dongle deja utilise ailleurs : phase 7 puis 13 a chaque connexion, a cause
                    // d'une ancienne zone d'ecran gardee dans le dongle. On ne la reecrit qu'apres un
                    // refus, jamais quand tout va bien.
                    boolean rewrite = !areaReset;
                    if (rewrite) {
                        areaReset = true;
                        sendQuietly(Messages.viewArea(config));
                        sendQuietly(Messages.safeArea(config));
                    }
                    listener.onScreenRejected(config.width, config.height, rewrite);
                }
                break;
            }
            case Msg.SOFTWARE_VERSION:
                listener.onStatus(com.fk2play.Tr.s("Firmware dongle : ", "Dongle firmware: ") + new String(p, 0, len).trim());
                break;
            case Msg.WIFI_DEVICE_NAME:
            case Msg.BT_DEVICE_NAME:
                listener.onStatus(com.fk2play.Tr.s("Appareil : ", "Device: ") + new String(p, 0, len).trim());
                break;
            default:
                // HEARTBEAT, COMMAND, MEDIA_DATA, etc. : ignores
                break;
        }
    }
}
