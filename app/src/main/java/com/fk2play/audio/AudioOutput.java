package com.fk2play.audio;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Process;
import android.os.SystemClock;
import android.util.SparseArray;

import com.fk2play.Stats;
import com.fk2play.Tr;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Lecture du PCM envoye par le dongle.
 *
 * 1.7 : l'ecriture dans AudioTrack (bloquante) se fait hors du thread USB.
 *
 * 2.3 : un flux = un AudioTrack + un thread, par (type de flux, format). Avant, le flux
 * « alertes » de CarPlay (son d'un SMS, declencheur de l'appareil photo, guidage...), envoye EN
 * MEME TEMPS que la musique et au meme format 44,1 kHz, etait verse dans le MEME AudioTrack
 * que la musique : deux fois trop de son pour une seule piste -> piste saturee, blocs jetes,
 * coupures puis saccades. Desormais chaque flux a sa piste, Android les melange, et la musique
 * est baissee pendant une alerte (reglage « Baisser la musique pendant les alertes »).
 * Une petite reserve (150 ms) est constituee avant de jouer la musique pour encaisser les
 * a-coups du Wi-Fi de l'iPhone (appareil photo, envoi de message...).
 */
public class AudioOutput {
    /** ~0,6 s de son en attente au maximum par flux (blocs de 20 a 60 ms). */
    private static final int POOL = 24;
    /** Flux principal (musique, appels) ; les autres (alertes, guidage, Siri) sont annexes. */
    private static final int MAIN_AUDIO_TYPE = 1;
    /** Un flux annexe sans son depuis ce delai est ferme (et la musique remontee). */
    private static final long AUX_IDLE_MS = 1500;
    /** 3.1 : musique : controle de la piste vide quand aucun bloc n'arrive. */
    private static final long EMPTY_CHECK_MS = 20;

    /** Reglages (CarPlayService.loadConfig). */
    public static volatile boolean duckDuringAlerts = true;
    public static volatile float duckVolume = 0.35f;
    public static volatile int prebufferMs = 150;

    /** 3.1 : son cede a la radio Honda : la musique et les alertes recues ne sont plus jouees. */
    private volatile boolean muted;
    private volatile long lastMusic;

    public void setMuted(boolean m) {
        muted = m;
        if (m) stopAll();
    }

    /** De la musique CarPlay jouait-elle a l'instant ? */
    public boolean musicPlaying() { return SystemClock.uptimeMillis() - lastMusic < 2500; }

    private static volatile long dropped;
    /** 3.1 : coupures de la musique (reserve vide), depuis le lancement (Diagnostic). */
    private static final AudioGaps gaps = new AudioGaps();

    /** Coupures depuis le dernier appel, pour le journal ; null s'il n'y en a pas eu. */
    public static String takeGapSummary() {
        return gaps.takeSummary();
    }

    private static volatile String lastStreams = "";

    private static final class Chunk {
        byte[] d = new byte[8192];
        int len;
        boolean stop;
    }

    private final SparseArray<Stream> streams = new SparseArray<Stream>();
    private volatile boolean released;

    /** decodeType -> {frequence, canaux}. */
    static int[] format(int decodeType) {
        switch (decodeType) {
            case 1: case 2: return new int[]{44100, 2};
            case 3: return new int[]{8000, 1};
            case 4: return new int[]{48000, 2};
            case 5: return new int[]{16000, 1};
            case 6: return new int[]{24000, 1};
            case 7: return new int[]{16000, 2};
            default: return null;
        }
    }

    private static boolean isMusic(int decodeType) {
        return decodeType == 1 || decodeType == 2 || decodeType == 4;
    }

    /** Ancienne signature (tests) : flux principal. */
    public void write(int decodeType, byte[] data, int off, int len) {
        write(MAIN_AUDIO_TYPE, decodeType, data, off, len);
    }

    /** Thread USB : ne bloque jamais. */
    public void write(int audioType, int decodeType, byte[] data, int off, int len) {
        if (format(decodeType) == null || released) return;
        if (isMusic(decodeType)) {
            if (muted) return;
            if (audioType == MAIN_AUDIO_TYPE) lastMusic = SystemClock.uptimeMillis();
        }
        long t0 = System.nanoTime();
        int key = (audioType << 8) | decodeType;
        Stream s;
        synchronized (streams) {
            s = streams.get(key);
            if (s == null || !s.alive) {
                s = new Stream(audioType, decodeType);
                streams.put(key, s);
                s.start();
                describeStreams();
            }
        }
        s.offer(data, off, len);
        Stats.audioWrite(System.nanoTime() - t0);
    }

    /** Fin d'un flux : on libere les pistes pour rendre la main au Honda Connect. */
    public void stopAll() {
        synchronized (streams) {
            for (int i = 0; i < streams.size(); i++) streams.valueAt(i).finish();
            streams.clear();
        }
        describeStreams();
    }

    /** Fin du service. */
    public void release() {
        released = true;
        stopAll();
    }

    /** Une alerte joue-t-elle en ce moment ? (pour baisser la musique) */
    private boolean auxActive() {
        long now = SystemClock.uptimeMillis();
        synchronized (streams) {
            for (int i = 0; i < streams.size(); i++) {
                Stream s = streams.valueAt(i);
                if (s.audioType != MAIN_AUDIO_TYPE && s.alive && now - s.lastData < AUX_IDLE_MS) return true;
            }
        }
        return false;
    }

    private void updateDucking() {
        boolean duck = duckDuringAlerts && auxActive();
        synchronized (streams) {
            for (int i = 0; i < streams.size(); i++) {
                Stream s = streams.valueAt(i);
                if (s.audioType == MAIN_AUDIO_TYPE && isMusic(s.decodeType)) s.setDucked(duck);
            }
        }
    }

    private void forget(Stream s) {
        synchronized (streams) {
            int i = streams.indexOfValue(s);
            if (i >= 0) streams.removeAt(i);
        }
        describeStreams();
        updateDucking();
    }

    /** Flux vus depuis le lancement (Diagnostic). */
    private static final java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<String>();

    private void describeStreams() {
        synchronized (seen) {
            synchronized (streams) {
                for (int i = 0; i < streams.size(); i++) seen.add(streams.valueAt(i).label());
            }
            StringBuilder b = new StringBuilder();
            for (String l : seen) {
                if (b.length() > 0) b.append(", ");
                b.append(l);
            }
            lastStreams = b.toString();
        }
    }

    /** Diagnostic (Reglages). */
    public static String diagnostic() {
        String s = lastStreams.isEmpty() ? Tr.s("aucun flux pour l'instant", "no stream yet") : lastStreams;
        return Tr.s("Flux recus : ", "Streams received: ") + s
                + Tr.s("\nBlocs jetes (son en retard) : ", "\nDropped blocks (late audio): ") + dropped
                + "\n" + gaps.text();
    }

    /** Un flux audio de CarPlay : sa file, son thread, son AudioTrack. */
    private final class Stream implements Runnable {
        final int audioType, decodeType;
        final ArrayBlockingQueue<Chunk> queue = new ArrayBlockingQueue<Chunk>(POOL + 1);
        final ArrayBlockingQueue<Chunk> free = new ArrayBlockingQueue<Chunk>(POOL + 1);
        volatile boolean alive = true;
        volatile long lastData = SystemClock.uptimeMillis();
        private AudioTrack track;
        private boolean playing;
        private int bufferedBytes;
        /** 3.1 : images audio ecrites dans la piste (modulo 2^32, comme la tete de lecture). */
        private int writtenFrames;
        private long createdAt;
        private volatile boolean ducked;
        private boolean appliedDuck;
        private Thread thread;

        Stream(int audioType, int decodeType) {
            this.audioType = audioType;
            this.decodeType = decodeType;
            for (int i = 0; i < POOL; i++) free.offer(new Chunk());
        }

        String label() {
            int[] f = format(decodeType);
            String kind = audioType == MAIN_AUDIO_TYPE
                    ? (isMusic(decodeType) ? Tr.s("musique", "music") : Tr.s("appel", "call"))
                    : Tr.s("alerte/guidage", "alert/navigation") + " (" + audioType + ")";
            return kind + " " + (f[0] / 1000f) + " kHz";
        }

        void start() {
            thread = new Thread(this, "audio-" + audioType + "-" + decodeType);
            thread.start();
        }

        void offer(byte[] data, int off, int len) {
            lastData = SystemClock.uptimeMillis();
            Chunk c = free.poll();
            if (c == null) {
                // Le son a pris trop de retard : on jette le bloc le plus ancien.
                c = queue.poll();
                if (c == null || c.stop) {
                    if (c != null) queue.offer(c);
                    return;
                }
                dropped++;
            }
            len &= ~1;
            if (c.d.length < len) c.d = new byte[len];
            System.arraycopy(data, off, c.d, 0, len);
            c.len = len;
            c.stop = false;
            if (!queue.offer(c)) free.offer(c);
        }

        void finish() {
            alive = false;
            Chunk c;
            while ((c = queue.poll()) != null) free.offer(c);
            Chunk stop = new Chunk();
            stop.stop = true;
            queue.offer(stop);
        }

        void setDucked(boolean d) { ducked = d; }

        public void run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
            android.util.Log.i("FK2Audio", "flux ouvert : " + label());
            boolean aux = audioType != MAIN_AUDIO_TYPE;
            boolean music = !aux && isMusic(decodeType);
            try {
                while (alive) {
                    Chunk c = queue.poll(aux ? 250 : music && playing ? EMPTY_CHECK_MS : 500,
                            TimeUnit.MILLISECONDS);
                    if (c == null) {
                        if (aux && SystemClock.uptimeMillis() - lastData > AUX_IDLE_MS) {
                            alive = false;          // alerte terminee : piste fermee
                        } else if (!playing && bufferedBytes > 0) {
                            startPlaying();         // fin de rafale : ne pas garder la reserve
                        } else if (music && playing && track != null && trackEmpty()) {
                            rebuildReserve();
                        }
                        if (aux) updateDucking();
                        continue;
                    }
                    if (c.stop) break;
                    try {
                        if (aux) updateDucking();
                        if (music) {
                            // La piste a pu se vider entre deux blocs arrives au compte-gouttes.
                            if (playing && track != null && trackEmpty()) rebuildReserve();
                            if (gaps.dataArrived(SystemClock.uptimeMillis())) {
                                android.util.Log.i("FK2Audio", "coupure de la musique : " + gaps.text());
                            }
                        }
                        write(c);
                    } catch (Exception ignored) {
                    } finally {
                        free.offer(c);
                    }
                }
            } catch (InterruptedException ignored) {
            } finally {
                alive = false;
                releaseTrack();
                forget(this);
                android.util.Log.i("FK2Audio", "flux ferme : " + label() + ", blocs jetes au total : " + dropped);
            }
        }

        /** La piste a joue tout ce qu'on lui a donne (a 5 ms pres). */
        private boolean trackEmpty() {
            return writtenFrames - track.getPlaybackHeadPosition() <= format(decodeType)[0] / 200;
        }

        /**
         * 3.1 : la piste est vide (Wi-Fi en retard). On arrete la lecture tout de suite pour
         * reconstituer la reserve : une seule coupure nette. Avant, on attendait 500 ms sans aucun
         * bloc : avec des blocs au compte-gouttes, le son restait hache sans jamais se reconstituer.
         */
        private void rebuildReserve() {
            track.pause();
            playing = false;
            bufferedBytes = 0;
            createdAt = SystemClock.uptimeMillis();
            gaps.trackEmpty(createdAt);
        }

        private void write(Chunk c) {
            if (track == null) {
                track = create();
                if (track == null) return;
                createdAt = SystemClock.uptimeMillis();
                playing = false;
                bufferedBytes = 0;
                writtenFrames = 0;
            }
            if (ducked != appliedDuck) {
                appliedDuck = ducked;
                android.util.Log.i("FK2Audio", (ducked ? "musique baissee" : "musique remontee") + " (" + label() + ")");
                float v = ducked ? duckVolume : 1f;
                track.setStereoVolume(v, v);
            }
            int[] f = format(decodeType);
            int n = track.write(c.d, 0, c.len);
            if (n > 0) writtenFrames += n / (f[1] * 2);
            if (!playing) {
                bufferedBytes += c.len;
                int want = isMusic(decodeType) ? prebufferMs * f[0] / 1000 * f[1] * 2 : 0;
                if (bufferedBytes >= want || SystemClock.uptimeMillis() - createdAt > 2L * prebufferMs + 100) {
                    startPlaying();
                }
            }
        }

        private void startPlaying() {
            if (track != null && !playing) {
                track.play();
                playing = true;
            }
        }

        private AudioTrack create() {
            int[] f = format(decodeType);
            int ch = f[1] == 2 ? AudioFormat.CHANNEL_OUT_STEREO : AudioFormat.CHANNEL_OUT_MONO;
            int min = AudioTrack.getMinBufferSize(f[0], ch, AudioFormat.ENCODING_PCM_16BIT);
            // Musique : la reserve doit tenir dans le tampon avant play(), sinon write() se bloque.
            int size = Math.max(min * 4, 16384);
            if (isMusic(decodeType)) size = Math.max(size, f[0] / 1000 * f[1] * 2 * Math.max(400, prebufferMs + 250));
            AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC, f[0], ch,
                    AudioFormat.ENCODING_PCM_16BIT, size, AudioTrack.MODE_STREAM);
            if (t.getState() != AudioTrack.STATE_INITIALIZED) {
                t.release();
                return null;
            }
            appliedDuck = false;
            return t;
        }

        private void releaseTrack() {
            AudioTrack t = track;
            track = null;
            if (t != null) {
                try { t.pause(); t.flush(); t.release(); } catch (Exception ignored) { }
            }
        }
    }
}
