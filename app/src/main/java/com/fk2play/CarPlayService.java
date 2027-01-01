package com.fk2play;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.IBinder;
import android.preference.PreferenceManager;
import android.view.Surface;

import com.fk2play.audio.AudioOutput;
import com.fk2play.audio.MicInput;
import com.fk2play.protocol.DongleConfig;
import com.fk2play.protocol.DongleListener;
import com.fk2play.protocol.DongleSession;
import com.fk2play.protocol.Msg;
import com.fk2play.protocol.Transport;
import com.fk2play.sim.SimTransport;
import com.fk2play.usb.UsbRecovery;
import com.fk2play.usb.UsbTransport;
import com.fk2play.video.VideoPipeline;

/**
 * Garde la session avec le dongle ouverte en arriere-plan (service au premier plan).
 *
 * Avant la 1.5, quitter l'ecran CarPlay fermait la session : le dongle, prive de battement
 * de coeur, redemarrait apres ~15-20 s et son rebranchement USB relancait FK2Play par-dessus
 * l'appli ouverte. Ici la session vit tant que le dongle est branche : musique, appels et
 * battement de coeur continuent pendant que l'on navigue dans le Honda Connect.
 */
public class CarPlayService extends Service implements DongleListener,
        VideoPipeline.KeyframeRequester, VideoPipeline.StatusSink {

    /** Ecran CarPlay (null quand il n'est pas affiche). */
    public interface Ui {
        void onServiceStatus(String message, boolean permanent, boolean force);
        void onVideoStarted();
        /** 2.3-test3 : FK2Play se met au repos (dongle disparu) : fermer l'ecran CarPlay. */
        void onRest();
    }

    static final String EXTRA_SIM_FILE = "sim_file";
    /** Lance par BootReceiver (demarrage complet du Honda Connect). */
    static final String EXTRA_BOOT = "boot";
    /** Le decodeur materiel a deja affiche des images sur cet autoradio (reglage fps Auto). */
    static final String PREF_HW_CONFIRMED = "hw_confirmed";
    private static String lastLoggedSettings;
    /** 3.0 : explication du choix des images/s (journal). */
    static volatile String fpsReason;
    private static final String ACTION_USB_PERMISSION = "com.fk2play.USB_PERMISSION";
    private static final long RETRY_MS = 3000;
    private static final int NOTIF_ID = 1;

    private static volatile CarPlayService instance;

    public static CarPlayService get() { return instance; }

    private final Handler handler = new Handler();
    private UsbManager usb;
    private VideoPipeline video;
    private AudioOutput audio;
    private HondaSteering steering;
    private volatile DongleSession session;
    private volatile MicInput mic;
    private volatile DongleConfig config;
    private volatile Ui ui;
    /** Message a garder a l'ecran apres un refus de l'ecran par le dongle (phase 13), sinon null. */
    private volatile String screenRejected;
    private volatile boolean videoActive;
    private volatile boolean inCall;
    private volatile boolean callOnCarBluetooth;
    /** L'ecran CarPlay etait affiche (ou l'etait il y a peu) au debut de l'appel : on y revient a la fin. */
    private volatile boolean returnAfterCall;
    /** Dernier moment ou l'ecran CarPlay etait affiche (uptime ms). */
    private volatile long lastUiShown;
    /** Le Honda peut afficher son ecran telephone juste avant que l'appel ne nous soit signale. */
    private static final long RECENT_UI_MS = 60000;
    /** Seconde tentative si le Honda reprend la main juste apres notre retour. */
    private static final long BRING_BACK_RETRY_MS = 1500;
    /** Decodage en arriere-plan conserve quelques secondes apres l'appel, le temps du retour. */
    private static final long BACKGROUND_DECODE_GRACE_MS = 4000;
    private volatile String baseStatus = Tr.s("Connexion au dongle...", "Connecting to the dongle...");
    private boolean permissionPending;
    private boolean connecting;
    private DongleSession lastSession;
    private String simFile;

    // ---- 2.3 : demarrage automatique, surveillance de CarPlay, son via USB
    /** Ecran CarPlay deja affiche depuis la creation du service. */
    private volatile boolean uiEverShown;
    private volatile boolean phoneConnected;
    private long bootLaunchDeadline;
    /** Relances de session par la surveillance depuis le dernier iPhone connecte. */
    private int watchdogRestarts;
    private int watchdogStep;
    private static final int MAX_WATCHDOG_RESTARTS = 2;
    private static final long BOOT_DONGLE_WAIT_MS = 60000;

    // ---- 2.3-test3 : mise en veille propre du Honda
    /**
     * Le dongle a ete vu depuis la creation du service : s'il disparait plus de REST_AFTER_MS
     * (moteur coupe : l'USB n'est plus alimente), FK2Play libere tout et s'arrete pour laisser le
     * Honda s'endormir. Le retour du dongle (USB_DEVICE_ATTACHED) ou le demarrage complet le relance.
     */
    private boolean dongleSeen;
    private long dongleLostSince;
    private static final long REST_AFTER_MS = 12000;
    private static final long ALIVE_MS = 5000;
    private long aliveUptime, aliveElapsed;
    private volatile long phoneConnectedAt;
    /** 3.1 : son cede a la radio Honda (jusqu'au retour sur l'ecran CarPlay). */
    private volatile boolean yielded;
    /** L'iPhone a ete mis en pause par FK2Play : on le relance au retour. */
    private volatile boolean pausedByUs;
    private static final long YIELD_CHECK_MS = 1500, HIDDEN_PAUSE_MS = 3000;
    /** 3.0-test (6e livraison) : etat interne du Honda, chaque changement est note au journal. */
    private HondaWatch hondaWatch;
    /** 3.1-beta2 : le service precedent avait ete arrete de force. */
    private boolean killedBefore;
    private final UsbRecovery recovery = new UsbRecovery();
    private volatile long sessionOpenedAt;
    private volatile DongleSession failedSession;

    @Override
    public void onCreate() {
        super.onCreate();
        killedBefore = CrashLog.wasKilled(this);
        instance = this;
        usb = (UsbManager) getSystemService(Context.USB_SERVICE);
        video = new VideoPipeline(this, this);
        audio = new AudioOutput();
        config = loadConfig(this);
        video.setAdaptive(config.adaptiveVideo);
        if (ScreenMemory.wasYielded(this)) {
            // FK2Play relance pendant que la radio joue : le son reste a la radio.
            yielded = true;
            pausedByUs = true;
            audio.setMuted(true);
        }
        BootLog.previousAlive(this);
        CrashLog.serviceStarted(this);
        BootLog.add(this, "Service CarPlay demarre", "CarPlay service started");
        handler.post(alive);
        steering = new HondaSteering(this);
        steering.bind();
        hondaWatch = new HondaWatch(this);
        hondaWatch.start();

        IntentFilter f = new IntentFilter(ACTION_USB_PERMISSION);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        registerReceiver(usbReceiver, f);
        IntentFilter sf = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        sf.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenReceiver, sf);
        goForeground();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        checkSleep();
        // 3.1-beta2 : relance automatique par Android apres un arret force pendant la radio.
        if (intent == null && ui == null && !uiEverShown && ScreenMemory.stayStopped(this, killedBefore)) {
            BootLog.add(this, "Relance par Android ignoree : CarPlay avait ete quitte (radio)",
                    "Restart by Android ignored: CarPlay had been left (radio)");
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (intent != null && intent.getStringExtra(EXTRA_SIM_FILE) != null) {
            simFile = intent.getStringExtra(EXTRA_SIM_FILE);
        }
        if (intent != null && intent.getBooleanExtra(EXTRA_BOOT, false) && !uiEverShown) {
            long delay = readSeconds("auto_start_delay", 8) * 1000L;
            bootLaunchDeadline = android.os.SystemClock.uptimeMillis() + delay + BOOT_DONGLE_WAIT_MS;
            handler.removeCallbacks(bootLaunch);
            handler.postDelayed(bootLaunch, delay);
        }
        connect();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        instance = null;
        CrashLog.serviceStopped(this);
        handler.removeCallbacks(bootLaunch);
        handler.removeCallbacks(watchdog);
        handler.removeCallbacks(audioToUsb);
        handler.removeCallbacks(alive);
        handler.removeCallbacks(rest);
        handler.removeCallbacks(yieldCheck);
        handler.removeCallbacks(resumePhone);
        if (hondaWatch != null) hondaWatch.stop();
        MediaKeys.release(this);
        steering.unbind();
        unregisterReceiver(usbReceiver);
        unregisterReceiver(screenReceiver);
        disconnect();
        video.release();
        audio.release();
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) { return null; }

    /** Service au premier plan : Android (et le Honda Connect) ne le tue pas en arriere-plan. */
    @SuppressWarnings("deprecation")
    private void goForeground() {
        Intent open = new Intent(this, CarPlayActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, 0);
        Notification n = new Notification.Builder(this)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("FK2Play")
                .setContentText(Tr.s("CarPlay actif - toucher pour revenir", "CarPlay active - tap to return"))
                .setContentIntent(pi)
                .setOngoing(true)
                .getNotification();
        startForeground(NOTIF_ID, n);
    }

    // ---------------------------------------------------------------- Ecran CarPlay

    public void attachUi(Ui u) {
        if (!uiEverShown) {
            uiEverShown = true;
            handler.removeCallbacks(bootLaunch);
            BootLog.add(this, "Ecran CarPlay affiche", "CarPlay screen shown");
        }
        ui = u;
        int ignored = ScreenMemory.attachIgnoredCount(this);
        if (ignored > 0) BootLog.add(this, "Retours du dongle ignores pendant la radio : " + ignored,
                "Dongle restarts ignored while away: " + ignored);
        ScreenMemory.shown(this);
        handler.removeCallbacks(yieldCheck);
        takeBackSound();
        VideoQuality.sessionStart();
        applyConfig(loadConfig(this));
        MediaKeys.claim(this);
        // Touches piste suivante / precedente du volant : service propre au Honda Connect.
        steering.setActive(true);
        connect();
    }

    public void detachUi(Ui u) {
        if (ui == u) {
            ui = null;
            endVideoSession();
            steering.setActive(false);
            lastUiShown = android.os.SystemClock.uptimeMillis();
            // Ecran eteint, mise au repos ou dongle deja absent : l'utilisateur n'a pas « quitte » CarPlay,
            // l'ouverture automatique au retour du dongle doit rester comme avant.
            boolean screenOn = ((android.os.PowerManager) getSystemService(POWER_SERVICE)).isScreenOn();
            if (resting || session == null || !screenOn) return;
            ScreenMemory.left(this);
            BootLog.add(this, "Ecran CarPlay quitte" + (MediaKeys.isFocusLost() ? " (son pris par une autre source)" : ""),
                    "CarPlay screen left" + (MediaKeys.isFocusLost() ? " (sound taken by another source)" : ""));
            scheduleYieldCheck();
        }
    }

    // ---------------------------------------------------------------- 3.1 : radio Honda

    /**
     * Le Honda (ou une autre appli) a pris ou rendu le focus audio. La radio choisie, FK2Play ne
     * doit plus reprendre le son en arriere-plan : cela coupait la radio (issues #5 et #6).
     */
    void onAudioFocus(int change) {
        String fr = change == android.media.AudioManager.AUDIOFOCUS_LOSS ? "pris par une autre source"
                : change == android.media.AudioManager.AUDIOFOCUS_GAIN ? "rendu a CarPlay" : "interruption courte (" + change + ")";
        String en = change == android.media.AudioManager.AUDIOFOCUS_LOSS ? "taken by another source"
                : change == android.media.AudioManager.AUDIOFOCUS_GAIN ? "given back to CarPlay" : "short interruption (" + change + ")";
        BootLog.add(this, "Son : " + fr + (ui != null ? ", ecran CarPlay affiche" : ", ecran CarPlay cache"),
                "Sound: " + en + (ui != null ? ", CarPlay screen shown" : ", CarPlay screen hidden"));
        if (change == android.media.AudioManager.AUDIOFOCUS_LOSS) scheduleYieldCheck();
    }

    /** Verifie un peu plus tard s'il faut ceder le son (le Honda change parfois d'ecran apres le son). */
    void scheduleYieldCheck() {
        handler.removeCallbacks(yieldCheck);
        if (ui != null || yielded) return;
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(this);
        if (MediaKeys.isFocusLost() && p.getBoolean("yield_radio", true)) handler.postDelayed(yieldCheck, YIELD_CHECK_MS);
        else if (p.getBoolean("pause_when_hidden", false)) handler.postDelayed(yieldCheck, HIDDEN_PAUSE_MS);
    }

    private final Runnable yieldCheck = new Runnable() {
        public void run() {
            // Appel en cours, retour a CarPlay ou reglages ouverts : ce n'est pas la radio.
            if (ui != null || yielded || inCall || session == null || SettingsActivity.visible) return;
            yielded = true;
            pausedByUs = audio.musicPlaying();
            ScreenMemory.yielded(CarPlayService.this);
            audio.setMuted(true);
            MediaKeys.release(CarPlayService.this);
            DongleSession s = session;
            if (pausedByUs && s != null) s.sendCommand(Msg.CMD_PAUSE);
            BootLog.add(CarPlayService.this, "Son laisse au Honda" + (pausedByUs ? ", iPhone en pause" : ""),
                    "Sound left to the Honda" + (pausedByUs ? ", iPhone paused" : ""));
        }
    };

    /** Retour sur l'ecran CarPlay : FK2Play reprend le son et relance la musique qu'il avait mise en pause. */
    private void takeBackSound() {
        if (!yielded) return;
        yielded = false;
        audio.setMuted(false);
        BootLog.add(this, "Son repris par CarPlay", "Sound back to CarPlay");
        if (pausedByUs) handler.postDelayed(resumePhone, 800);
        pausedByUs = false;
    }

    private final Runnable resumePhone = new Runnable() {
        public void run() {
            DongleSession s = session;
            if (s != null && phoneConnected && !inCall && ui != null) s.sendCommand(Msg.CMD_PLAY);
        }
    };

    public void setSurface(Surface s) { video.setSurface(s); }

    /** 3.0 : bilan de fluidite de la seance d'ecran CarPlay -> journal de demarrage. */
    private void endVideoSession() {
        String q = VideoQuality.sessionEnd();
        if (q != null) {
            q += Tr.s(" ; reduction du retard : ", "; delay reduction: ") + com.fk2play.video.OmxDecoder.activeDelayMode()
                    + (com.fk2play.video.OmxDecoder.delayModeFailed() ? Tr.s(" (essai abandonne)", " (trial given up)") : "");
            BootLog.add(this, q, q);
        }
        // 3.1 : coupures de la musique depuis le dernier bilan.
        String gaps = AudioOutput.takeGapSummary();
        if (gaps != null) BootLog.add(this, gaps, gaps);
    }

    public DongleSession session() { return session; }
    public HondaSteering steering() { return steering; }
    public boolean isVideoActive() { return videoActive; }
    public boolean isInCall() { return inCall; }
    public String baseStatus() { return baseStatus; }

    /**
     * Nouveaux reglages : ceux envoyes au dongle a l'ouverture imposent de rouvrir la session,
     * les autres (appels via la voiture...) s'appliquent tout de suite.
     */
    private synchronized void applyConfig(DongleConfig c) {
        DongleConfig old = config;
        config = c;
        video.setAdaptive(c.adaptiveVideo);
        if (session != null && !initKey(old).equals(initKey(c))) {
            android.util.Log.i("FK2Play", "Reglages modifies : reouverture de la session");
            disconnect();
            handler.postDelayed(retry, 500);
        }
    }

    private static String initKey(DongleConfig c) {
        return c.width + "x" + c.height + "@" + c.fps + "/" + c.nightMode + "/" + c.handDrive
                + "/" + c.wifi5g + "/" + c.micCommand() + "/" + c.audioOverUsb + "/" + c.mediaDelayMs;
    }

    // ---------------------------------------------------------------- Connexion USB

    private void connect() {
        synchronized (this) {
            if (session != null || connecting) return;
        }
        handler.removeCallbacks(retry);
        if (simFile != null) {
            startOpen(null);
            return;
        }
        UsbDevice dongle = findDongle();
        if (dongle == null) {
            screenRejected = null;
            if (dongleSeen) {
                long now = android.os.SystemClock.uptimeMillis();
                if (dongleLostSince == 0) {
                    // Premier constat : on libere deja le decodeur (materiel Tegra compris).
                    dongleLostSince = now;
                    video.dropDecoder();
                    BootLog.add(this, "Dongle absent (moteur coupe ?) : decodeur libere",
                            "Dongle gone (engine off?): decoder released");
                } else if (now - dongleLostSince >= REST_AFTER_MS) {
                    goToRest(Tr.s("dongle absent depuis ", "dongle gone for ") + (now - dongleLostSince) / 1000 + " s");
                    return;
                }
            }
            status(Tr.s("Branchez le dongle CarPlay sur le port USB...\n", "Plug the CarPlay dongle into the USB port...\n") + usbDiagnostic(), true, false);
            handler.postDelayed(retry, RETRY_MS);
            return;
        }
        dongleSeen = true;
        if (dongleLostSince != 0) {
            dongleLostSince = 0;
            BootLog.add(this, "Dongle de retour", "Dongle back");
        }
        if (!usb.hasPermission(dongle)) {
            if (!permissionPending) {
                permissionPending = true;
                status(Tr.s("Autorisez l'acces au dongle USB", "Allow access to the USB dongle"), true, false);
                PendingIntent pi = PendingIntent.getBroadcast(this, 0, new Intent(ACTION_USB_PERMISSION), 0);
                usb.requestPermission(dongle, pi);
            }
            return;
        }
        startOpen(dongle);
    }

    private void startOpen(final UsbDevice dev) {
        synchronized (this) { connecting = true; }
        new Thread(new Runnable() {
            public void run() { openSession(dev); }
        }, "connect").start();
    }

    private void openSession(UsbDevice dev) {
        DongleSession prev;
        synchronized (this) { prev = lastSession; }
        // Le dongle ne doit jamais etre ouvert deux fois : on attend la fin de l'ancienne session.
        if (prev != null) prev.awaitTermination(4000);
        Transport t = null;
        boolean opened = false;
        try {
            sessionOpenedAt = 0;
            if (dev == null) t = new SimTransport(simFile);
            else {
                UsbTransport u = new UsbTransport(usb, dev);
                t = u;
                if (recovery.shouldReset()) {
                    int r = u.reset();
                    u.close();
                    t = null;
                    BootLog.add(this, "Dongle reinitialise apres " + recovery.failures() + " erreurs USB (code " + r + ")",
                            "Dongle reset after " + recovery.failures() + " USB errors (code " + r + ")");
                    recovery.resetDone();
                    // Le dongle redemarre ou repond de nouveau : on le rouvre un peu plus tard.
                    handler.postDelayed(retry, RETRY_MS);
                    return;
                }
            }
            sessionOpenedAt = android.os.SystemClock.uptimeMillis();
            DongleSession s = new DongleSession(t, config, this);
            synchronized (this) {
                if (instance != this) { t.close(); return; }
                session = s;
                lastSession = s;
                mic = new MicInput(this, s);
                opened = true;
            }
            s.start();
        } catch (Exception e) {
            if (t != null && !opened) t.close();
            onError(e);
        } finally {
            synchronized (this) { connecting = false; }
        }
    }

    private synchronized void disconnect() {
        handler.removeCallbacks(retry);
        handler.removeCallbacks(watchdog);
        handler.removeCallbacks(audioToUsb);
        phoneConnected = false;
        phoneConnectedAt = 0;
        videoActive = false;
        inCall = false;
        callOnCarBluetooth = false;
        returnAfterCall = false;
        video.setBackgroundDecode(false);
        video.reset();
        if (mic != null) { mic.stop(); mic = null; }
        if (session != null) { session.stop(); session = null; }
        audio.stopAll();
    }

    /**
     * Fin d'appel : sans attendre que le Honda Connect quitte son ecran telephone (plusieurs
     * secondes), on remet tout de suite l'ecran CarPlay au premier plan. L'image a ete tenue
     * a jour pendant l'appel : elle s'affiche instantanement.
     */
    private final Runnable claimMediaKeys = new Runnable() {
        public void run() {
            // 3.1 : jamais en arriere-plan, sinon le Honda coupe la radio et revient sur FK2Play.
            if (ui != null || !PreferenceManager.getDefaultSharedPreferences(CarPlayService.this)
                    .getBoolean("yield_radio", true)) MediaKeys.claim(CarPlayService.this);
        }
    };

    private final Runnable bringBack = new Runnable() {
        public void run() {
            if (ui != null || session == null || inCall) return;
            android.util.Log.i("FK2Play", "Fin d'appel : retour a l'ecran CarPlay");
            startActivity(new Intent(CarPlayService.this, CarPlayActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        }
    };

    private final Runnable stopBackgroundDecode = new Runnable() {
        public void run() {
            if (!inCall) video.setBackgroundDecode(false);
        }
    };

    private final Runnable retry = new Runnable() {
        public void run() { connect(); }
    };

    /**
     * 2.3-test3 : mise au repos. Plus de recherche du dongle, plus de demandes d'image, ecran
     * CarPlay ferme (il n'empeche plus l'ecran de s'eteindre), decodeur libere, service arrete.
     */
    private boolean resting;
    private void goToRest(String why) {
        if (resting) return;
        resting = true;
        endVideoSession();
        BootLog.add(this, "FK2Play au repos (" + why + ") : tout est libere", "FK2Play resting (" + why + "): everything released");
        disconnect();
        video.dropDecoder();
        Ui u = ui;
        if (u != null) u.onRest();
        handler.removeCallbacks(bootLaunch);
        handler.removeCallbacks(alive);
        handler.postDelayed(rest, 500);
    }

    private final Runnable rest = new Runnable() {
        public void run() { stopSelf(); }
    };

    /** Signe de vie toutes les 30 s (dernier etat connu si le Honda s'endort ou coupe le courant). */
    private final Runnable alive = new Runnable() {
        public void run() {
            checkSleep();
            BootLog.alive(CarPlayService.this, Tr.s("ecran CarPlay ", "CarPlay screen ")
                    + (ui != null ? Tr.s("affiche", "shown") : Tr.s("cache", "hidden"))
                    + Tr.s(", dongle ", ", dongle ") + (session != null ? Tr.s("connecte", "connected") : Tr.s("absent", "absent"))
                    + ", iPhone " + (phoneConnected ? Tr.s("connecte", "connected") : Tr.s("absent", "absent"))
                    + (inCall ? Tr.s(", en appel", ", in a call") : "")
                    + Tr.s(", image ", ", video ") + (videoActive ? Tr.s("oui", "yes") : Tr.s("non", "no"))
                    + memory()
                    + (HondaWatch.lastChange() != null
                        ? Tr.s(" ; dernier changement Honda ", " ; last Honda change ") + HondaWatch.lastChange() : ""));
            handler.postDelayed(this, ALIVE_MS);
        }
    };

    /** Memoire vive libre : pour savoir si Android arrete FK2Play par manque de memoire. */
    private String memory() {
        android.app.ActivityManager.MemoryInfo m = new android.app.ActivityManager.MemoryInfo();
        ((android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(m);
        return Tr.s(", RAM libre ", ", free RAM ") + (m.availMem >> 20) + Tr.s(" Mo", " MB")
                + (m.lowMemory ? Tr.s(" (basse)", " (low)") : "");
    }

    /**
     * Le temps « eveille » (uptime) s'arrete pendant la veille du Honda, pas le temps reel
     * (elapsedRealtime) : un ecart entre les deux depuis le dernier controle = une veille.
     */
    private void checkSleep() {
        long up = android.os.SystemClock.uptimeMillis();
        long el = android.os.SystemClock.elapsedRealtime();
        if (aliveUptime != 0) {
            long slept = (el - aliveElapsed) - (up - aliveUptime);
            if (slept > 20000) {
                BootLog.add(this, "Reprise apres une veille de " + slept / 60000 + " min " + (slept / 1000) % 60 + " s",
                        "Resumed after sleeping " + slept / 60000 + " min " + (slept / 1000) % 60 + " s");
            }
        }
        aliveUptime = up;
        aliveElapsed = el;
    }

    /**
     * Demarrage complet du Honda : ouvre l'ecran CarPlay si le dongle est branche et que rien
     * ne l'a deja ouvert (LastMode). Attend le dongle jusqu'a 60 s ; sans dongle, on s'arrete.
     */
    private final Runnable bootLaunch = new Runnable() {
        public void run() {
            if (uiEverShown) return;
            if (findDongle() != null || simFile != null) {
                BootLog.add(CarPlayService.this, "Demarrage automatique : ouverture de l'ecran CarPlay",
                        "Auto start: opening the CarPlay screen");
                startActivity(new Intent(CarPlayService.this, CarPlayActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            } else if (android.os.SystemClock.uptimeMillis() < bootLaunchDeadline) {
                handler.postDelayed(this, 2000);
            } else {
                BootLog.add(CarPlayService.this, "Demarrage automatique : pas de dongle, arret",
                        "Auto start: no dongle, stopping");
                if (ui == null && session == null) stopSelf();
            }
        }
    };

    /**
     * Surveillance (reglage « Surveillance de CarPlay ») : dongle pret mais aucun iPhone apres
     * le delai -> on redemande la connexion sans fil ; toujours rien au delai suivant -> on
     * rouvre la session avec le dongle (2 fois au plus, puis seulement les redemandes).
     */
    private final Runnable watchdog = new Runnable() {
        public void run() {
            long ms = readSeconds("carplay_watchdog", 30) * 1000L;
            DongleSession s = session;
            if (ms <= 0 || s == null || phoneConnected) return;
            watchdogStep++;
            // Apres un refus (phase 13), il faut rebrancher le dongle : relancer la session effacerait la consigne.
            if (watchdogStep % 2 == 1 || watchdogRestarts >= MAX_WATCHDOG_RESTARTS || screenRejected != null) {
                BootLog.add(CarPlayService.this, "Surveillance : pas d'iPhone, nouvelle demande de connexion",
                        "Watchdog: no iPhone, asking it to connect again");
                s.sendCommand(Msg.CMD_WIFI_CONNECT);
                handler.postDelayed(this, ms);
            } else {
                watchdogRestarts++;
                BootLog.add(CarPlayService.this, "Surveillance : pas d'iPhone, relance du dongle (" + watchdogRestarts + ")",
                        "Watchdog: no iPhone, restarting the dongle session (" + watchdogRestarts + ")");
                status(Tr.s("iPhone absent : relance de la session...", "No iPhone: restarting the session..."), true, false);
                disconnect();
                handler.postDelayed(retry, 1000);
            }
        }
    };

    private void armWatchdog() {
        handler.removeCallbacks(watchdog);
        long ms = readSeconds("carplay_watchdog", 30) * 1000L;
        if (ms > 0 && !phoneConnected) handler.postDelayed(watchdog, ms);
    }

    /**
     * iPhone connecte : on redit au dongle d'envoyer le son par l'USB (et non par le
     * Bluetooth). L'iPhone choisit parfois sa sortie audio apres coup (HandsFreeLink deja
     * connecte au demarrage lent du Honda) : on le repete 1 s puis 5 s apres la connexion.
     */
    private int audioToUsbLeft;
    private final Runnable audioToUsb = new Runnable() {
        public void run() {
            DongleConfig c = config;
            DongleSession s = session;
            if (s == null || !phoneConnected || inCall || callOnCarBluetooth || !c.audioOverUsb) return;
            s.sendCommand(Msg.CMD_AUDIO_TRANSFER_OFF);
            if (--audioToUsbLeft > 0) handler.postDelayed(this, 4000);
        }
    };

    private int readSeconds(String key, int def) {
        try {
            return Integer.parseInt(PreferenceManager.getDefaultSharedPreferences(this)
                    .getString(key, String.valueOf(def)));
        } catch (RuntimeException e) {
            return def;
        }
    }

    private UsbDevice findDongle() {
        for (UsbDevice d : usb.getDeviceList().values()) {
            if (UsbTransport.isDongle(d)) return d;
        }
        return null;
    }

    /** Ce que voit Android sur le bus USB : sert a diagnostiquer le Honda Connect. */
    private String usbDiagnostic() {
        try {
            boolean host = getPackageManager().hasSystemFeature(PackageManager.FEATURE_USB_HOST);
            StringBuilder sb = new StringBuilder(Tr.s("[USB hote Android : ", "[Android USB host: ")).append(host ? Tr.s("oui", "yes") : Tr.s("NON", "NO"));
            int n = 0;
            for (UsbDevice d : usb.getDeviceList().values()) {
                if (n++ < 4) sb.append(n == 1 ? Tr.s(" | vus : ", " | seen: ") : ", ")
                        .append(String.format("%04x:%04x", d.getVendorId(), d.getProductId()));
            }
            if (n == 0) sb.append(Tr.s(" | aucun peripherique vu", " | no device seen"));
            return sb.append("]").toString();
        } catch (Exception e) {
            return "[USB : " + e + "]";
        }
    }

    /**
     * 2.3-test2 : mise en veille / reveil du Honda (logo Type R au redemarrage = reprise).
     * Pendant la veille, la surveillance ne relance plus le dongle : le Honda doit pouvoir
     * s'endormir sans que FK2Play occupe l'USB.
     */
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                BootLog.add(CarPlayService.this, "Ecran du Honda eteint (mise en veille)", "Honda screen off (going to sleep)");
                handler.removeCallbacks(watchdog);
            } else {
                BootLog.add(CarPlayService.this, "Ecran du Honda rallume (reprise)", "Honda screen on (resume)");
                armWatchdog();
            }
        }
    };

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (ACTION_USB_PERMISSION.equals(i.getAction())) {
                permissionPending = false;
                if (i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) connect();
                else status(Tr.s("Permission USB refusee", "USB permission denied"), true, false);
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(i.getAction())) {
                UsbDevice d = (UsbDevice) i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (UsbTransport.isDongle(d)) {
                    if (recovery.askReplug()) recovery.clear();
                    screenRejected = null;
                    disconnect();
                    if (ui == null) {
                        ScreenMemory.dongleGone(CarPlayService.this);
                        // Dongle retire pendant que FK2Play est en arriere-plan : on s'arrete.
                        // Le rebranchement relancera FK2Play automatiquement.
                        goToRest(Tr.s("dongle debranche, ecran CarPlay cache", "dongle unplugged, CarPlay screen hidden"));
                    } else {
                        status(Tr.s("Dongle debranche", "Dongle unplugged"), true, false);
                        handler.postDelayed(retry, RETRY_MS);
                    }
                }
            }
        }
    };

    // ---------------------------------------------------------------- Evenements dongle

    @Override
    public void onPhoneConnected(int phoneType, boolean wireless) {
        String s = phoneType == 3 ? Tr.s("CarPlay connecte", "CarPlay connected") + (wireless ? Tr.s(" (sans fil)", " (wireless)") : "")
                : Tr.s("Telephone connecte", "Phone connected");
        baseStatus = null;
        screenRejected = null;
        status(s, false, true);
        recovery.clear();
        phoneConnected = true;
        phoneConnectedAt = android.os.SystemClock.uptimeMillis();
        video.phoneConnected();
        watchdogRestarts = 0;
        watchdogStep = 0;
        BootLog.add(this, "iPhone connecte : " + s, "iPhone connected: " + s);
        handler.post(new Runnable() {
            public void run() {
                handler.removeCallbacks(watchdog);
                handler.removeCallbacks(audioToUsb);
                audioToUsbLeft = 2;
                handler.postDelayed(audioToUsb, 1000);
            }
        });
    }

    @Override
    public void onPhoneDisconnected() {
        audio.stopAll();
        videoActive = false;
        phoneConnected = false;
        endVideoSession();
        BootLog.add(this, "iPhone deconnecte", "iPhone disconnected");
        // Apres un refus (phase 13), l'explication reste a l'ecran au lieu de « iPhone deconnecte ».
        String rejected = screenRejected;
        status(rejected != null ? rejected
                : Tr.s("iPhone deconnecte - en attente...", "iPhone disconnected - waiting..."), true, false);
        handler.post(new Runnable() {
            public void run() { armWatchdog(); }
        });
    }

    @Override
    public void onScreenRejected(int width, int height, boolean areaRewritten) {
        String size = width + "x" + height;
        videoActive = false;
        BootLog.add(this, "Phase 13 : connexion refusee par le dongle (ecran " + size + ")"
                        + (areaRewritten ? ", remise a zero de sa zone d'ecran demandee" : ""),
                "Phase 13: connection refused by the dongle (screen " + size + ")"
                        + (areaRewritten ? ", asked it to reset its screen area" : ""));
        screenRejected = Tr.s("Connexion refusee par le dongle.\nCause probable : une ancienne zone d'ecran enregistree.\n"
                        + "FK2Play a demande sa remise a zero : debranchez le dongle,\nattendez 10 s, puis rebranchez-le.",
                "Connection refused by the dongle.\nLikely cause: an old screen area saved in it.\n"
                        + "FK2Play asked it to reset this area: unplug the dongle,\nwait 10 s, then plug it back in.");
        status(screenRejected, true, false);
    }

    @Override
    public void onVideo(int w, int h, byte[] data, int off, int len) {
        if (!videoActive) {
            videoActive = true;
            baseStatus = null;
            screenRejected = null;
            Ui u = ui;
            if (u != null) {
                // La perte de l'iPhone a clos la seance de mesure, et attachUi() ne repasse pas ici.
                VideoQuality.resume();
                u.onVideoStarted();
            }
        }
        // Sans ecran (FK2Play en arriere-plan), les images sont simplement ignorees.
        video.submit(w, h, data, off, len);
    }

    @Override
    public void onAudio(int audioType, int decodeType, byte[] data, int off, int len) {
        audio.write(audioType, decodeType, data, off, len);
    }

    @Override
    public void onAudioCommand(int cmd) {
        MicInput m = mic;
        DongleConfig c = config;
        switch (cmd) {
            case Msg.AUDIO_PHONECALL_START:
                BootLog.add(this, "Appel : debut" + (inCall ? " (deja en appel : double appel)" : "")
                        + (ui != null ? ", ecran CarPlay affiche" : ", ecran CarPlay cache"),
                        "Call: start" + (inCall ? " (already in a call: second call)" : "")
                        + (ui != null ? ", CarPlay screen shown" : ", CarPlay screen hidden"));
                if (!inCall) {
                    returnAfterCall = ui != null
                            || android.os.SystemClock.uptimeMillis() - lastUiShown < RECENT_UI_MS;
                    handler.removeCallbacks(stopBackgroundDecode);
                    // L'image CarPlay reste a jour pendant l'appel (peu de calcul : ecran d'appel).
                    if (returnAfterCall && c.returnAfterCall) video.setBackgroundDecode(true);
                }
                inCall = true;
                // Tue pendant cet appel (issue #13) : FK2Play doit pouvoir se relancer seul.
                if (returnAfterCall) ScreenMemory.call(this, true);
                if (c.callsViaCarBluetooth && c.audioOverUsb) {
                    // L'appel part sur le Bluetooth de la voiture (micro et touches d'origine).
                    DongleSession s = session;
                    if (s != null) s.sendCommand(Msg.CMD_AUDIO_TRANSFER_ON);
                    callOnCarBluetooth = true;
                } else if (c.useCarMic && m != null) {
                    m.start();
                }
                break;
            case Msg.AUDIO_PHONECALL_STOP:
                BootLog.add(this, "Appel : fin" + (inCall ? "" : " (aucun debut recu)"),
                        "Call: end" + (inCall ? "" : " (no start received)"));
                Stats.callEnded();
                inCall = false;
                ScreenMemory.call(this, false);
                if (m != null) m.stop();
                if (callOnCarBluetooth) {
                    callOnCarBluetooth = false;
                    DongleSession s = session;
                    if (s != null) s.sendCommand(Msg.CMD_AUDIO_TRANSFER_OFF);
                }
                if (returnAfterCall && c.returnAfterCall) {
                    handler.post(bringBack);
                    handler.postDelayed(bringBack, BRING_BACK_RETRY_MS);
                }
                returnAfterCall = false;
                handler.postDelayed(stopBackgroundDecode, BACKGROUND_DECODE_GRACE_MS);
                // 2.3-test2 : apres un appel (surtout un double appel ou un appel commence hors de la
                // voiture), l'iPhone peut garder le son sur le Bluetooth : on redemande l'USB 1 s et 5 s apres.
                handler.post(new Runnable() {
                    public void run() {
                        handler.removeCallbacks(audioToUsb);
                        audioToUsbLeft = 2;
                        handler.postDelayed(audioToUsb, 1000);
                    }
                });
                break;
            case Msg.AUDIO_MEDIA_START:
                // La radio Honda a pu reprendre la main : FK2Play redevient le lecteur actif
                // pour recevoir piste suivante / precedente du volant.
                handler.post(claimMediaKeys);
                if (yielded) {
                    // L'iPhone relance sa musique tout seul (reconnexion) pendant la radio.
                    DongleSession ys = session;
                    if (ys != null) ys.sendCommand(Msg.CMD_PAUSE);
                    pausedByUs = true;
                }
                break;
            case Msg.AUDIO_SIRI_START:
                if (c.useCarMic && m != null) m.start();
                break;
            case Msg.AUDIO_SIRI_STOP:
                if (m != null) m.stop();
                break;
            default:
                break;
        }
    }

    @Override
    public void onStatus(String message) {
        android.util.Log.i("FK2Play", message);
        if (message.startsWith(DongleSession.READY_PREFIX_FR) || message.startsWith(DongleSession.READY_PREFIX_EN)) {
            String rejected = screenRejected;
            status(rejected != null ? rejected : message, true, false);
            handler.post(claimMediaKeys);
            BootLog.add(this, "Dongle pret", "Dongle ready");
            // Une fois par lancement, puis seulement si les reglages ont change (journal limite a 30 lignes).
            final String settings = ActiveSettings.compact(this);
            if (!settings.equals(lastLoggedSettings)) {
                lastLoggedSettings = settings;
                BootLog.add(this, "Reglages : " + settings, "Settings: " + settings);
            }
            String why = fpsReason;
            if (why != null) BootLog.add(this, why, why);
            handler.post(new Runnable() {
                public void run() { armWatchdog(); }
            });
        }
        else status(message, false, false);
    }

    @Override
    public void onError(Exception e) {
        android.util.Log.w("FK2Play", "Erreur session", e);
        // Lecture, ecriture et battement de coeur signalent la meme panne : une seule est comptee.
        DongleSession cur = session;
        if (cur != null) {
            if (cur == failedSession) return;
            failedSession = cur;
        }
        long opened = sessionOpenedAt;
        final int n = recovery.failed(opened == 0 ? 0 : android.os.SystemClock.uptimeMillis() - opened);
        final long wait = recovery.retryMs();
        if (recovery.worthLogging()) BootLog.add(this, "Erreur dongle (" + n + " de suite) : " + e.getMessage(),
                "Dongle error (" + n + " in a row): " + e.getMessage());
        videoActive = false;
        inCall = false;
        status(recovery.askReplug()
                ? Tr.s("Le dongle ne repond plus (" + n + " essais).\nDebranchez-le, attendez 10 s, puis rebranchez-le.",
                        "The dongle has stopped responding (" + n + " tries).\nUnplug it, wait 10 s, then plug it back in.")
                : Tr.s("Erreur : ", "Error: ") + e.getMessage() + Tr.s(" - nouvelle tentative...", " - retrying..."), true, false);
        handler.post(new Runnable() {
            public void run() {
                disconnect();
                handler.postDelayed(retry, wait);
            }
        });
    }

    @Override
    public void requestKeyframe() {
        DongleSession s = session;
        if (s != null) s.sendCommand(Msg.CMD_REQUEST_KEYFRAME);
    }

    /** 2.3-test2 : relances de session pour ecran noir (2 au plus toutes les 5 min). */
    private int blackRestarts;
    private long blackRestartWindow;

    @Override
    public void onBlackScreen(final int step, final String detail) {
        String[] fr = {"", "nouvelle demande d'image", "decodeur logiciel recree", "relance de la session"};
        String[] en = {"", "asking for a new frame", "software decoder recreated", "restarting the session"};
        BootLog.add(this, "Ecran noir (" + detail + ") : " + fr[step], "Black screen (" + detail + "): " + en[step]);
        if (step < 3) return;
        handler.post(new Runnable() {
            public void run() {
                long now = android.os.SystemClock.uptimeMillis();
                if (now - blackRestartWindow > 300000) { blackRestartWindow = now; blackRestarts = 0; }
                if (inCall || ui == null || session == null || blackRestarts >= 2) {
                    BootLog.add(CarPlayService.this, "Ecran noir : pas de relance (appel en cours ou deja 2 relances)",
                            "Black screen: no restart (call in progress or already 2 restarts)");
                    return;
                }
                blackRestarts++;
                status(Tr.s("Image perdue : relance de la session...", "Video lost: restarting the session..."), true, false);
                disconnect();
                handler.postDelayed(retry, 1000);
            }
        });
    }

    /** 2.3-test3 : premiere image de la session a l'ecran (combien de temps apres l'iPhone). */
    @Override
    public void onFirstImage(String decoder) {
        long at = phoneConnectedAt;
        String delay = at == 0 ? "" : String.format(java.util.Locale.US, ", %.1f s",
                (android.os.SystemClock.uptimeMillis() - at) / 1000f);
        String after = at == 0 ? "" : delay;
        BootLog.add(this, "Premiere image affichee (" + decoder + (at == 0 ? "" : after + " apres l'iPhone") + ")",
                "First image shown (" + decoder + (at == 0 ? "" : after + " after the iPhone") + ")");
        String sps = com.fk2play.video.SpsFixer.lastInfo;
        if (sps != null) {
            String state = VideoPipeline.immediateDisplay ? "" : Tr.s(" (affichage immediat desactive)", " (immediate display disabled)");
            BootLog.add(this, sps + state, sps + state);
        }
    }

    @Override
    public void onDecoderStatus(String s) {
        android.util.Log.i("FK2Play", s);
        if (s.equals(VideoPipeline.DELAY_FAILED_FR) || s.equals(VideoPipeline.DELAY_FAILED_EN)) BootLog.add(this, s, s);
        Boolean hw = VideoPipeline.hardwareWorks;
        if (hw != null) {
            SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(this);
            if (p.getBoolean(PREF_HW_CONFIRMED, false) != hw) {
                p.edit().putBoolean(PREF_HW_CONFIRMED, hw).apply();
                BootLog.add(this, hw ? "Decodeur materiel confirme : 60 i/s a la prochaine connexion (reglage Auto)"
                                : "Decodeur materiel en echec : 30 i/s a la prochaine connexion (reglage Auto)",
                        hw ? "Hardware decoder confirmed: 60 fps from the next connection (Auto setting)"
                                : "Hardware decoder failed: 30 fps from the next connection (Auto setting)");
            }
        }
        if (s.startsWith(VideoPipeline.NO_DECODER_FR) || s.startsWith(VideoPipeline.NO_DECODER_EN)) status(s, true, false);
    }

    private void status(String s, boolean permanent, boolean force) {
        if (permanent) baseStatus = s;
        Ui u = ui;
        if (u != null) u.onServiceStatus(s, permanent, force);
    }

    static DongleConfig loadConfig(Context ctx) {
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(ctx);
        DongleConfig c = new DongleConfig();
        String res = p.getString("resolution", "800x480");
        String[] wh = res.split("x");
        try {
            c.width = Integer.parseInt(wh[0]);
            c.height = Integer.parseInt(wh[1]);
        } catch (Exception ignored) { }
        c.handDrive = p.getBoolean("right_hand_drive", false) ? 1 : 0;
        c.nightMode = p.getBoolean("night_mode", false);
        c.wifi5g = p.getBoolean("wifi_5g", true);
        // Micro de l'iPhone : FK2Play ne capture rien et n'envoie aucun son de micro au dongle.
        c.usePhoneMic = p.getBoolean("phone_mic", false);
        c.useCarMic = !c.usePhoneMic && p.getBoolean("car_mic", true);
        c.audioOverUsb = p.getBoolean("audio_usb", true);
        c.callsViaCarBluetooth = p.getBoolean("calls_car_bt", false);
        c.returnAfterCall = p.getBoolean("return_after_call", true);
        c.adaptiveVideo = p.getBoolean("adaptive_video", true);
        String dt = p.getString("display_thread", "auto");
        VideoPipeline.preferHardware = !"sw".equals(p.getString("video_decoder", "auto"));
        // 2.3 : « Auto » = 60 i/s quand le decodeur materiel du Tegra est disponible (defilement
        // et reponse au toucher plus fluides), sinon 30 (le decodage logiciel ne suit pas 60).
        String fps = p.getString("fps", "auto");
        if ("auto".equals(fps)) {
            boolean hwPref = VideoPipeline.preferHardware, hwOk = com.fk2play.video.OmxDecoder.isAvailable(),
                    hwSeen = p.getBoolean(PREF_HW_CONFIRMED, false);
            c.fps = hwPref && hwOk && hwSeen ? 60 : 30;
            // 3.0 : pourquoi Auto a choisi 30 ou 60 (lu dans le journal a « Dongle pret »).
            fpsReason = c.fps == 60 ? Tr.s("Auto -> 60 i/s (decodeur materiel confirme)", "Auto -> 60 fps (hardware decoder confirmed)")
                    : Tr.s("Auto -> 30 i/s : ", "Auto -> 30 fps: ") + (!hwPref ? Tr.s("materiel desactive dans les reglages", "hardware disabled in settings")
                    : !hwOk ? Tr.s("decodeur materiel indisponible", "hardware decoder unavailable")
                    : Tr.s("decodeur materiel pas encore confirme (60 i/s a la connexion suivante)", "hardware decoder not confirmed yet (60 fps from the next connection)"));
        } else {
            try { c.fps = Integer.parseInt(fps); } catch (NumberFormatException e) { c.fps = 30; }
            fpsReason = Tr.s("Images/s choisies a la main : ", "Frame rate set by hand: ") + c.fps;
        }
        Stats.requestedFps = c.fps;
        // 3.0 : la reserve du dongle (mediaDelay) reste a 300 ms : 150 ms faisait decrocher le
        // dongle en voiture, et le delai au toucher venait du decodeur, pas du dongle.
        c.mediaDelayMs = 300;
        try {
            com.fk2play.video.OmxDecoder.delayMode = Integer.parseInt(p.getString("tegra_delay", "0"));
        } catch (NumberFormatException e) {
            com.fk2play.video.OmxDecoder.delayMode = 0;
        }
        VideoPipeline.immediateDisplay = p.getBoolean("immediate_display", true);
        com.fk2play.audio.AudioOutput.duckDuringAlerts = p.getBoolean("alert_duck", true);
        try {
            com.fk2play.audio.AudioOutput.prebufferMs = Integer.parseInt(p.getString("audio_prebuffer", "150"));
        } catch (NumberFormatException e) {
            com.fk2play.audio.AudioOutput.prebufferMs = 150;
        }
        VideoPipeline.forceDisplayThread = "on".equals(dt) ? Boolean.TRUE : "off".equals(dt) ? Boolean.FALSE : null;
        try {
            com.fk2play.video.FfmpegDecoder.forcedFormat = Integer.parseInt(p.getString("video_format", "0"));
        } catch (NumberFormatException ignored) { }
        return c;
    }
}
