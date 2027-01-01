package com.fk2play.usb;

/**
 * 3.1-beta2 : reinitialise le dongle quand la lecture USB echoue plusieurs fois de suite
 * (issues #5 et #13 : il fallait le debrancher). Sans la bibliotheque, simplement ignore.
 */
final class UsbReset {
    private static boolean loaded;

    static {
        try {
            System.loadLibrary("fk2usb");
            loaded = true;
        } catch (Throwable t) {
            android.util.Log.w("FK2Play", "Reinitialisation USB indisponible : " + t);
        }
    }

    private UsbReset() {}

    /** @return 0 si reussi, -errno en cas d'echec, 1 si la bibliotheque manque. */
    static int reset(int fd) {
        return loaded ? nativeReset(fd) : 1;
    }

    private static native int nativeReset(int fd);
}
