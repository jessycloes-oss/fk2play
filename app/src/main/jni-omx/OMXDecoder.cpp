// Decodeur H.264 materiel (voir OMXDecoder.h pour l'origine du code).
#include "OMXDecoder.h"
#include "fk2log.h"
#include <media/stagefright/MediaBuffer.h>
#include <media/stagefright/MediaErrors.h>
#include <media/stagefright/MetaData.h>
#include <media/stagefright/OMXCodec.h>
#include <string.h>
#include <time.h>

/** Meme horloge que SystemClock.uptimeMillis() cote Java (CLOCK_MONOTONIC), en microsecondes. */
static int64_t monotonicUs() {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t) ts.tv_sec * 1000000LL + ts.tv_nsec / 1000;
}

using namespace android;

OMXDecoder::OMXDecoder() : connected_(false), rendered_(0) {
    strcpy(componentName_, "?");
}

status_t OMXDecoder::init() {
    status_t err = client_.connect();
    Log_i("OMXClient connect : %d", err);
    if (err != OK) return err;
    connected_ = true;

    // Le Honda a peut-etre deja affiche l'ecran en mode logiciel (FFmpeg) : on libere la
    // connexion « CPU » de la fenetre pour que le decodeur puisse y deposer ses images.
    native_window_api_disconnect(nativeWindow_.get(), NATIVE_WINDOW_API_CPU);

    uint32_t flags = hardwareOnly_ ? OMXCodec::kHardwareCodecsOnly : 0;
    // 3.1 (piste de jvifdz, issue #13) : dans Android 4.0.4, chaque tampon d'entree rendu par le
    // decodeur fait attendre l'image SUIVANTE de l'iPhone, sur le thread qui livre aussi les images
    // decodees. Avec N tampons d'entree, une image n'est livree qu'apres l'arrivee des N suivantes.
    // Avec un seul tampon en circulation, il ne reste qu'une image d'attente.
    if (oneInput_) flags |= OMXCodec::kOnlySubmitOneInputBufferAtOneTime;
    decoder_ = OMXCodec::Create(client_.interface(), source_->getFormat(), false,
                                source_, NULL, flags, nativeWindow_);
    if (decoder_ == NULL) {
        Log_w("Aucun decodeur H.264 materiel");
        return UNKNOWN_ERROR;
    }
    err = decoder_->start();
    Log_i("Decodeur materiel demarre : %d", err);
    if (err == OK) {
        const char *name = NULL;
        sp<MetaData> fmt = decoder_->getFormat();
        if (fmt != NULL && fmt->findCString(kKeyDecoderComponent, &name) && name != NULL) {
            strncpy(componentName_, name, sizeof(componentName_) - 1);
            componentName_[sizeof(componentName_) - 1] = 0;
        }
        Log_i("Composant : %s", componentName_);
    } else {
        decoder_.clear();
    }
    return err;
}

status_t OMXDecoder::read() {
    if (decoder_ == NULL) return NO_INIT;
    MediaBuffer *videoBuffer = NULL;
    MediaSource::ReadOptions options;
    options.setLateBy(0);
    status_t ret = decoder_->read(&videoBuffer, &options);

    if (reads_ < 8) {
        reads_++;
        Log_i("read #%u : %d, buffer=%p, taille=%u, graphicBuffer=%d", reads_, ret, videoBuffer,
              videoBuffer ? (unsigned) videoBuffer->range_length() : 0u,
              videoBuffer && videoBuffer->graphicBuffer() != NULL ? 1 : 0);
    }
    if (ret == OK && videoBuffer != NULL && videoBuffer->range_length() > 0
            && videoBuffer->graphicBuffer() != NULL) {
        sp<MetaData> metaData = videoBuffer->meta_data();
        native_window_set_buffers_timestamp(nativeWindow_.get(), NATIVE_WINDOW_TIMESTAMP_AUTO);
        int qerr = nativeWindow_->queueBuffer(nativeWindow_.get(),
                                              videoBuffer->graphicBuffer().get());
        if (qerr == 0) {
            metaData->setInt32(kKeyRendered, 1);
            rendered_++;
            // 3.0 : retard entre l'arrivee de l'image (horodatee par Java) et son affichage.
            int64_t t = 0;
            if (metaData->findInt64(kKeyTime, &t) && t > 0) {
                int64_t lat = (monotonicUs() - t) / 1000;
                if (lat >= 0 && lat < 5000) {
                    latSumMs_ += (unsigned) lat;
                    latCount_++;
                    if ((unsigned) lat > latMaxMs_) latMaxMs_ = (unsigned) lat;
                }
            }
        } else if (queueErrors_++ < 5) {
            Log_w("queueBuffer : erreur %d", qerr);
        }
    }
    else if (!hardwareOnly_ && ret == OK && videoBuffer != NULL && videoBuffer->range_length() > 0) {
        // Tests dans l'emulateur : le decodeur logiciel OMX d'Android ne rend pas a l'ecran ;
        // l'image decodee est comptee pour verifier le reste de la chaine.
        rendered_++;
        int64_t t = 0;
        if (videoBuffer->meta_data()->findInt64(kKeyTime, &t) && t > 0) {
            int64_t lat = (monotonicUs() - t) / 1000;
            if (lat >= 0 && lat < 5000) {
                latSumMs_ += (unsigned) lat;
                latCount_++;
                if ((unsigned) lat > latMaxMs_) latMaxMs_ = (unsigned) lat;
            }
        }
    }
    if (videoBuffer != NULL) videoBuffer->release();
    return ret;
}

void OMXDecoder::stop() {
    if (decoder_ != NULL) {
        status_t ret = decoder_->stop();
        Log_i("Decodeur materiel arrete : %d", ret);
    }
    decoder_.clear();
    if (connected_) {
        client_.disconnect();
        connected_ = false;
    }
}

OMXDecoder::~OMXDecoder() {
    stop();
}
