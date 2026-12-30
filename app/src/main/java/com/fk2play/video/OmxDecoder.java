package com.fk2play.video;

import android.os.SystemClock;
import android.view.Surface;

/**
 * Decodage H.264 MATERIEL du Tegra 3 (OMX via libstagefright d'Android 4.0.4), rendu direct a l'ecran.
 *
 * Base sur le module omxvideocodec d'OpenDroidAuto, (c) MaKi983 / MaKi83, reutilise dans FK2Play avec
 * son accord (XDA, 16 nov. 2026). Bibliotheque native separee (libfk2omx.so) : si elle ne se charge pas
 * ou si le decodeur materiel echoue, FK2Play repasse automatiquement sur FFmpeg.
 *
 * Lie a son ecran : il ne survit pas sans Surface (pas de decodage en arriere-plan pendant un appel ;
 * dans ce cas FFmpeg prend le relais, puis le decodeur materiel reprend a la prochaine image cle).
 */
public class OmxDecoder implements VideoDecoder {
    private static boolean loaded;
    private static String loadError;
    /** Le decodeur materiel a echoue sur cet autoradio : plus d'essai jusqu'au redemarrage de FK2Play. */
    private static volatile boolean broken;
    private static volatile String brokenReason;

    static {
        try {
            System.loadLibrary("fk2omx");
            loaded = true;
        } catch (Throwable t) {
            loaded = false;
            loadError = t.getClass().getSimpleName() + " : " + t.getMessage();
            android.util.Log.w("FK2Play", "Decodeur materiel indisponible : " + loadError);
        }
    }

    public static boolean isAvailable() { return loaded && !broken; }

    /** Tests dans l'emulateur uniquement (APK debug) : accepte le decodeur OMX logiciel d'Android. */
    public static volatile boolean allowSoftwareOmxForTests;

    /** Pour le diagnostic : pourquoi le decodeur materiel n'est pas utilise. */
    public static String unavailableReason() {
        if (!loaded) return com.fk2play.Tr.s("bibliotheque non chargee (", "library not loaded (") + loadError + ")";
        if (broken) return brokenReason;
        return null;
    }

    static void markBroken(String why) {
        broken = true;
        brokenReason = why;
        android.util.Log.w("FK2Play", "Decodeur materiel abandonne : " + why);
    }

    /** Images recues sans aucun affichage au-dela desquelles on considere que le decodeur ne marche pas. */
    private static final int MAX_FRAMES_WITHOUT_OUTPUT = 90;
    private static final long MAX_MS_WITHOUT_OUTPUT = 4000;

    /**
     * 3.1 : reglage « Reduire le retard de l'image (essai) » : 0 = comme en 3.0, 1 = une image a la
     * fois dans le decodeur, 2 = pareil, et la derniere image est poussee quand l'ecran s'arrete.
     */
    public static volatile int delayMode;
    /** L'essai a bloque l'image : retour au mode 0 jusqu'au redemarrage de FK2Play. */
    private static volatile boolean delayModeFailed;
    private static final int MODE_MAX_FRAMES = 45;
    private static final long MODE_MAX_MS = 2500;
    private int mode;
    /** Le decodeur est a recreer en mode 0 (ce n'est pas une panne du materiel). */
    boolean restartWithoutMode;

    public static int activeDelayMode() { return delayModeFailed ? 0 : delayMode; }
    public static boolean delayModeFailed() { return delayModeFailed; }

    private long handle;
    private int fedSinceOutput;
    private long firstFedWithoutOutput;
    private boolean everRendered;
    /** Le decodeur a jete des images (retard) : VideoPipeline demande une image cle. */
    volatile boolean keyframeWanted;

    @Override
    public boolean init(Surface surface, int width, int height) {
        if (!isAvailable() || surface == null) return false;
        mode = delayModeFailed ? 0 : delayMode;
        try {
            handle = nativeCreate(surface, width, height, 30, !allowSoftwareOmxForTests, mode);
        } catch (Throwable t) {
            markBroken(com.fk2play.Tr.s("erreur a l'initialisation : ", "initialisation error: ") + t);
            handle = 0;
        }
        if (handle == 0 && !broken) markBroken(com.fk2play.Tr.s("aucun decodeur H.264 materiel sur cet autoradio", "no hardware H.264 decoder on this head unit"));
        return handle != 0;
    }

    @Override
    public boolean keepsStateWithoutSurface() { return false; }

    @Override
    public boolean setSurface(Surface surface, boolean showLast) { return false; }

    @Override
    public int decode(byte[] data, int off, int len, boolean show) {
        if (handle == 0) return -1;
        // 3.0 : horloge CLOCK_MONOTONIC (= uptimeMillis), la meme que le code natif pour mesurer
        // le retard entre l'arrivee de l'image et son affichage.
        int r = nativeDecode(handle, data, off, len, SystemClock.uptimeMillis() * 1000L);
        if (r < 0) {
            markBroken(com.fk2play.Tr.s("le decodeur materiel ne repond plus", "the hardware decoder stopped responding"));
            return -1;
        }
        if ((r & 2) != 0) keyframeWanted = true;
        if ((r & 1) != 0) {
            everRendered = true;
            fedSinceOutput = 0;
            return SHOWN;
        }
        // Garde-fou : des images entrent mais rien ne sort -> repli sur FFmpeg.
        long now = SystemClock.uptimeMillis();
        if (fedSinceOutput++ == 0) firstFedWithoutOutput = now;
        if (mode != 0 && fedSinceOutput > MODE_MAX_FRAMES && now - firstFedWithoutOutput > MODE_MAX_MS) {
            delayModeFailed = true;
            restartWithoutMode = true;
            return -1;
        }
        if (!everRendered && fedSinceOutput > MAX_FRAMES_WITHOUT_OUTPUT
                && now - firstFedWithoutOutput > MAX_MS_WITHOUT_OUTPUT) {
            markBroken(com.fk2play.Tr.s("aucune image affichee par le decodeur materiel", "no frame shown by the hardware decoder"));
            return -1;
        }
        return NOTHING;
    }

    /** Le decodeur materiel affiche lui-meme ses images. */
    @Override
    public boolean renderPending() { return false; }

    @Override
    public void setFast(boolean fast) { }

    @Override
    public void forgetLast() { }

    /**
     * 3.0 : {images affichees, jetees, somme des retards arrivee -> affichage (ms), nombre de
     * mesures, retard max (ms)} depuis la creation du decodeur ; null si indisponible.
     */
    public long[] stats() {
        if (handle == 0) return null;
        try {
            return nativeStats(handle);
        } catch (Throwable t) {
            return null;
        }
    }

    public String info() {
        return handle == 0 ? "" : nativeInfo(handle);
    }

    @Override
    public void release() {
        if (handle != 0) {
            long h = handle;
            handle = 0;
            nativeRelease(h);
        }
    }

    @Override
    public String name() {
        return com.fk2play.Tr.s("Materiel (Tegra)", "Hardware (Tegra)");
    }

    private static native long nativeCreate(Surface surface, int width, int height, int fps, boolean hwOnly, int delayMode);

    private static native long[] nativeStats(long handle);

    private static native int nativeDecode(long handle, byte[] data, int off, int len, long timeUs);

    private static native String nativeInfo(long handle);

    private static native void nativeRelease(long handle);
}
