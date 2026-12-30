// Decodeur H.264 materiel (OMXCodec, libstagefright Android 4.0.4) avec rendu direct a l'ecran.
// Adapte du module omxvideocodec d'OpenDroidAuto (MaKi983 / MaKi83), avec son accord.
#pragma once

#include <utils/Errors.h>
#include <media/stagefright/OMXClient.h>
#include <media/stagefright/MediaSource.h>
#include <system/window.h>
#include "OMXSource.h"

using namespace android;

class OMXDecoder {
public:
    OMXDecoder();
    ~OMXDecoder();

    void setNativeWindow(const sp<ANativeWindow> &nativeWindow) { nativeWindow_ = nativeWindow; }
    void setSource(const sp<OMXSource> &source) { source_ = source; }
    /** false uniquement pour les tests dans l'emulateur (decodeur logiciel OMX d'Android). */
    void setHardwareOnly(bool on) { hardwareOnly_ = on; }
    /** 3.1 : une seule image confiee au decodeur a la fois (voir init()). */
    void setOneInput(bool on) { oneInput_ = on; }
    /** Cree et demarre le decodeur materiel ; != OK s'il n'y en a pas. */
    status_t init();
    /** Une image decodee -> affichee. Bloquant. */
    status_t read();
    void stop();

    const char *componentName() const { return componentName_; }
    unsigned rendered() const { return rendered_; }
    /** 3.0 : retard arrivee de l'image (Java) -> affichage, en ms, depuis la creation. */
    unsigned latencySumMs() const { return latSumMs_; }
    unsigned latencyCount() const { return latCount_; }
    unsigned latencyMaxMs() const { return latMaxMs_; }

private:
    OMXClient client_;
    bool connected_;
    sp<MediaSource> decoder_;
    sp<ANativeWindow> nativeWindow_;
    sp<OMXSource> source_;
    char componentName_[64];
    bool hardwareOnly_ = true;
    bool oneInput_ = false;
    unsigned reads_ = 0;
    unsigned queueErrors_ = 0;
    volatile unsigned rendered_;
    volatile unsigned latSumMs_ = 0, latCount_ = 0, latMaxMs_ = 0;
};
