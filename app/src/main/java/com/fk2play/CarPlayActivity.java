package com.fk2play;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.Handler;
import android.preference.PreferenceManager;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import com.fk2play.protocol.DongleSession;
import com.fk2play.protocol.Msg;

/**
 * Ecran principal : affiche CarPlay en plein ecran et relaie le tactile et les touches.
 * La session avec le dongle vit dans {@link CarPlayService} : quitter cet ecran (reglages,
 * radio, navigation Honda...) ne coupe plus CarPlay.
 */
public class CarPlayActivity extends Activity implements SurfaceHolder.Callback, CarPlayService.Ui {

    private final Handler ui = new Handler();
    private SurfaceView surfaceView;
    private TextView status;
    /** Des images CarPlay arrivent : aucun message ne doit couvrir l'ecran. */
    private volatile boolean videoActive;
    /** Reglage de diagnostic : afficher le code des touches inconnues. */
    /** Message permanent a reafficher apres un message passager (null = ecran libre). */
    private String baseStatus;
    private CarPlayService service;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_carplay);
        // Le fond noir de la mise en page suffit : pas de seconde couche a dessiner.
        getWindow().setBackgroundDrawable(null);

        surfaceView = (SurfaceView) findViewById(R.id.surface);
        status = (TextView) findViewById(R.id.status);
        surfaceView.getHolder().addCallback(this);
        surfaceView.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) { return handleTouch(v, e); }
        });
        // Appui long sur le texte d'etat -> reglages
        status.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                startActivity(new Intent(CarPlayActivity.this, SettingsActivity.class));
                return true;
            }
        });

        Intent svc = new Intent(this, CarPlayService.class);
        // Simulation sans dongle : uniquement dans un APK de test (debuggable), jamais en version normale.
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            String simFile = getIntent().getStringExtra(CarPlayService.EXTRA_SIM_FILE);
            if (simFile != null) svc.putExtra(CarPlayService.EXTRA_SIM_FILE, simFile);
            // Test emulateur : decodeur OMX logiciel d'Android accepte a la place du materiel.
            if (getIntent().getBooleanExtra("omx_any", false)) com.fk2play.video.OmxDecoder.allowSoftwareOmxForTests = true;
        }
        startService(svc);
    }

    @Override
    protected void onResume() {
        super.onResume();
        surfaceView.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LOW_PROFILE);
        startService(new Intent(this, CarPlayService.class));
        ui.post(attach);
    }

    /** Le service est cree par startService juste avant : on s'y accroche des qu'il existe. */
    private final Runnable attach = new Runnable() {
        public void run() {
            CarPlayService s = CarPlayService.get();
            if (s == null) { ui.postDelayed(this, 100); return; }
            service = s;
            videoActive = s.isVideoActive();
            baseStatus = videoActive ? null : s.baseStatus();
            if (baseStatus != null) {
                status.setText(baseStatus);
                status.setVisibility(View.VISIBLE);
            } else {
                status.setVisibility(View.INVISIBLE);
            }
            s.attachUi(CarPlayActivity.this);
            if (surface != null) s.setSurface(surface);
        }
    };

    @Override
    protected void onPause() {
        ui.removeCallbacks(attach);
        // On ne coupe plus la session : seul l'affichage s'arrete, CarPlay continue en arriere-plan.
        if (service != null) {
            service.detachUi(this);
            service.setSurface(null);
            service = null;
        }
        super.onPause();
    }

    /** 2.3 : retour du focus (fenetre du Honda fermee) -> se reannoncer au service volant. */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        CarPlayService s = service;
        if (hasFocus && s != null && s.steering() != null) s.steering().refresh();
    }

    // ---------------------------------------------------------------- Ecran / tactile

    private android.view.Surface surface;

    @Override
    public void surfaceCreated(SurfaceHolder h) { }

    @Override
    public void surfaceChanged(SurfaceHolder h, int format, int w, int hh) {
        surface = h.getSurface();
        if (service != null) service.setSurface(surface);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder h) {
        surface = null;
        if (service != null) service.setSurface(null);
    }

    private boolean handleTouch(View v, MotionEvent e) {
        CarPlayService svc = service;
        DongleSession s = svc != null ? svc.session() : null;
        if (s == null) return false;
        int action;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: action = Msg.TOUCH_DOWN; break;
            case MotionEvent.ACTION_MOVE: action = Msg.TOUCH_MOVE; break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: action = Msg.TOUCH_UP; break;
            default: return true;
        }
        // 2.3 : un glissement a la meme position que le precedent n'apporte rien a l'iPhone :
        // on ne l'envoie pas (moins de trafic USB devant les gestes utiles).
        if (action == Msg.TOUCH_DOWN) {
            allPoints = PreferenceManager.getDefaultSharedPreferences(this).getBoolean("touch_all_points", false);
        }
        if (action == Msg.TOUCH_MOVE && e.getHistorySize() > 0) {
            Stats.touchHistory(e.getHistorySize());
            if (allPoints) sendHistory(s, v, e);
        }
        float x = e.getX() / v.getWidth(), y = e.getY() / v.getHeight();
        int ix = (int) (x * 10000f), iy = (int) (y * 10000f);
        boolean same = action == Msg.TOUCH_MOVE && ix == lastTouchX && iy == lastTouchY;
        Stats.touchEvent(action, same);
        if (action == Msg.TOUCH_DOWN) VideoQuality.touchDown();
        if (same) return true;
        lastTouchX = ix;
        lastTouchY = iy;
        long t0 = System.nanoTime();
        if (allPoints) s.sendTouchPoint(action, x, y, e.getEventTime() - lastPointAt);
        else s.sendTouch(action, x, y);
        lastPointAt = e.getEventTime();
        Stats.touchSent(System.nanoTime() - t0);
        return true;
    }

    private int lastTouchX = -1, lastTouchY = -1;
    /** Reglage « tous les points d'un glissement », relu a chaque appui. */
    private boolean allPoints;
    /** Heure Android du dernier point envoye. */
    private long lastPointAt;

    /** Android groupe les points d'un geste quand l'appli est occupee : on envoie aussi les points intermediaires. */
    private void sendHistory(DongleSession s, View v, MotionEvent e) {
        for (int i = 0; i < e.getHistorySize(); i++) {
            float x = e.getHistoricalX(i) / v.getWidth(), y = e.getHistoricalY(i) / v.getHeight();
            int ix = (int) (x * 10000f), iy = (int) (y * 10000f);
            if (ix == lastTouchX && iy == lastTouchY) continue;
            lastTouchX = ix;
            lastTouchY = iy;
            long at = e.getHistoricalEventTime(i);
            s.sendTouchPoint(Msg.TOUCH_MOVE, x, y, at - lastPointAt);
            lastPointAt = at;
        }
    }

    /** Touches multimedia (volant / facade) -> commandes CarPlay. */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        }
        CarPlayService svc = CarPlayService.get();
        DongleSession s = svc != null ? svc.session() : null;
        boolean inCall = svc != null && svc.isInCall();
        // Honda Connect : la touche « raccrocher » du volant arrive comme RETOUR (code 4).
        // Pendant un appel, elle raccroche au lieu de quitter FK2Play.
        if (keyCode == KeyEvent.KEYCODE_BACK && s != null && inCall) {
            s.sendCommand(Msg.CMD_REJECT_PHONE);
            return true;
        }
        // Reglage « RETOUR dans CarPlay » : ecran precedent de l'appli CarPlay au lieu de quitter
        // FK2Play. Seulement quand l'image CarPlay est affichee : sur un message d'attente ou
        // d'erreur, RETOUR quitte FK2Play comme avant. HOME sort toujours.
        if (keyCode == KeyEvent.KEYCODE_BACK && s != null && videoActive && MediaKeys.backInCarPlay(this)) {
            if (event.getRepeatCount() == 0) MediaKeys.back(this, s);
            return true;
        }
        // Volume au volant (codes Honda) : un cran par appui, repetition permise si maintenu.
        if (MediaKeys.isHondaVolume(keyCode)) {
            CarPlayService cs = CarPlayService.get();
            HondaSteering st = cs != null ? cs.steering() : null;
            // Touche que l'on vient de rendre au Honda : traitement normal du systeme.
            if (st != null && st.volumeToSystem()) return super.onKeyDown(keyCode, event);
            if (event.getRepeatCount() == 0) MediaKeys.volume(this, keyCode);
            return true;
        }
        // Bouton source du volant : le Honda choisit la source, pas CarPlay.
        if (MediaKeys.isHondaSource(keyCode) && svc != null && svc.steering() != null) {
            if (svc.steering().volumeToSystem()) return super.onKeyDown(keyCode, event);
            if (event.getRepeatCount() == 0) MediaKeys.source(this, keyCode, svc.steering());
            return true;
        }
        // Une seule commande par appui (la repetition d'une touche maintenue est ignoree).
        if (MediaKeys.commandFor(keyCode, inCall) != 0) {
            if (event.getRepeatCount() == 0) MediaKeys.handle(this, keyCode, "ecran");
            return true;
        }
        if (event.getRepeatCount() == 0) MediaKeys.handle(this, keyCode, "ecran");
        return super.onKeyDown(keyCode, event);
    }

    /**
     * 3.1-beta2 : RETOUR met CarPlay en arriere-plan, comme HOME, au lieu de fermer l'ecran
     * (issues #5 et #13 : erreurs USB en rouvrant FK2Play apres RETOUR).
     */
    @Override
    public void onBackPressed() {
        if (!moveTaskToBack(true)) super.onBackPressed();
    }

    // ---------------------------------------------------------------- Messages du service

    @Override
    public void onServiceStatus(String s, boolean permanent, boolean force) {
        if (permanent) setStatus(s);
        else showInfo(s, force);
    }

    /** 2.3-test3 : dongle disparu (moteur coupe ?) : on ferme l'ecran pour laisser le Honda s'endormir. */
    @Override
    public void onRest() {
        ui.post(new Runnable() {
            public void run() {
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                finish();
            }
        });
    }

    @Override
    public void onVideoStarted() {
        // Premiere image CarPlay : on libere l'ecran de tout message.
        videoActive = true;
        ui.post(new Runnable() {
            public void run() {
                baseStatus = null;
                ui.removeCallbacks(restoreStatus);
                status.setVisibility(View.INVISIBLE);
            }
        });
    }

    // ---------------------------------------------------------------- Utilitaires

    /** Message permanent (attente, erreur, diagnostic) : reste affiche jusqu'au suivant. */
    private void setStatus(final String s) {
        ui.post(new Runnable() {
            public void run() {
                videoActive = false;
                baseStatus = s;
                ui.removeCallbacks(restoreStatus);
                status.setText(s);
                status.setVisibility(View.VISIBLE);
            }
        });
    }

    /**
     * Message passager : affiche 3 s puis retour au message permanent (ou rien).
     * Ignore pendant que CarPlay s'affiche, sauf si force (ex. « CarPlay connecte »).
     */
    private void showInfo(final String s, final boolean force) {
        ui.post(new Runnable() {
            public void run() {
                if (videoActive && !force) return;
                status.setText(s);
                status.setVisibility(View.VISIBLE);
                ui.removeCallbacks(restoreStatus);
                ui.postDelayed(restoreStatus, 3000);
            }
        });
    }

    private final Runnable restoreStatus = new Runnable() {
        public void run() {
            if (baseStatus != null && !videoActive) {
                status.setText(baseStatus);
                status.setVisibility(View.VISIBLE);
            } else {
                status.setVisibility(View.INVISIBLE);
            }
        }
    };
}
