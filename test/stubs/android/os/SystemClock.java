package android.os;

/** Horloge simulee pour les tests en Java pur (jamais compilee dans l'APK). */
public final class SystemClock {
    public static long now = 1000;
    public static long uptimeMillis() { return now; }
}
