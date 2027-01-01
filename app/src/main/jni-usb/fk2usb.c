/* 3.1-beta2 : reinitialisation du port USB du dongle (l'API Java d'Android 4.0 ne la propose pas).
 * Equivalent de device.reset() de node-carplay : le dongle repart de zero, comme rebranche. */
#include <errno.h>
#include <jni.h>
#include <sys/ioctl.h>
#include <linux/usbdevice_fs.h>

/* 0 = reinitialise, sinon -errno. */
JNIEXPORT jint JNICALL
Java_com_fk2play_usb_UsbReset_nativeReset(JNIEnv *env, jclass cls, jint fd) {
    (void) env; (void) cls;
    return ioctl(fd, USBDEVFS_RESET, 0) < 0 ? -errno : 0;
}
