// FK2Play — source H.264 du decodeur materiel (voir OMXSource.h pour l'origine du code).
#include "OMXSource.h"
#include "H264NalParser.h"
#include "fk2log.h"

#include <media/stagefright/MediaDefs.h>
#include <media/stagefright/openmax/OMX_IVCommon.h>
#include <media/stagefright/openmax/OMX_Video.h>
#include <cinttypes>
#include <cstring>
#include <sstream>

using namespace android;

namespace {

// 3.0 : 16 au lieu de 8. A 60 i/s, 8 images ne faisaient que 133 ms : la file etait videe (puis
// attente d'une image cle = saccade) des le moindre pic. La limite de retard reste 250 ms.
constexpr std::size_t kMaxQueuedBuffers = 16;
constexpr int64_t kMaxQueuedDurationUs = 250000;
constexpr std::size_t kMaxSyncWaitBuffers = 16;
constexpr auto kMaxSyncWait = std::chrono::milliseconds(250);
// 3.1 : sans nouvelle image depuis ce delai, on pousse celle qui attend dans le decodeur.
constexpr auto kPushDelay = std::chrono::milliseconds(25);
constexpr int kMaxPushes = 3;
// Delimiteur d'unite d'acces (NAL 9) : valide en H.264, ne contient aucune image.
const uint8_t kAccessUnitDelimiter[] = {0, 0, 0, 1, 0x09, 0xF0};

} // namespace

// Adapte du module omxvideocodec d'OpenDroidAuto (MaKi983 / MaKi83), avec son accord.
// https://www.programmersought.com/article/87712558400/
// https://vec.io/posts/use-android-hardware-decoder-with-omxcodec-in-ndk
// https://stackoverflow.com/questions/9832503/android-include-native-stagefright-features-in-my-own-project
OMXSource::OMXSource(int width, int height, int fps):
        format_(nullptr), quitFlag_(false), waitingForSync_(false), droppedBuffers_(0),
        droppedTotal_(0), syncWaitDroppedBuffers_(0)
{

    int32_t bufferSize = (width * height * 3) / 2;
    Log_v("BufferSize: %d", bufferSize);

    format_ = new MetaData();
    format_->setInt32(kKeyWidth, width);
    format_->setInt32(kKeyHeight, height);
    format_->setInt32(kKeyStride, width);
    format_->setInt32(kKeySliceHeight, height);
    format_->setInt32(kKeyFrameRate, fps);
//    format_->setInt32(kKeyIFramesInterval, 1);
    format_->setCString(kKeyMIMEType, MEDIA_MIMETYPE_VIDEO_AVC);
    format_->setInt32(kKeyVideoLevel, OMX_VIDEO_AVCLevel31);
    format_->setInt32(kKeyVideoProfile, OMX_VIDEO_AVCProfileBaseline);
    format_->setInt32(kKeyMaxInputSize, bufferSize);
    format_->setInt32(kKeyColorFormat, OMX_COLOR_FormatYUV420Planar);
}

OMXSource::~OMXSource() {
    Log_d("destructor");
}

void OMXSource::queueBuffer(MediaBuffer* buffer){
    Log_v("add buffer to queue");
    std::unique_lock<std::mutex> l(mutex_);

    if (quitFlag_) {
        buffer->release();
        return;
    }

    const auto* bufferData = static_cast<const uint8_t*>(buffer->data());
    const auto* data = bufferData == nullptr ? nullptr : bufferData + buffer->range_offset();
    const h264::NalInfo nalInfo = h264::inspectNalUnits(data, buffer->range_length());
    int64_t timestampUs = 0;
    int64_t oldestTimestampUs = 0;
    buffer->meta_data()->findInt64(kKeyTime, &timestampUs);

    bool durationExceeded = false;
    if (!pbuffers_.empty() && timestampUs > 0 &&
        pbuffers_.front()->meta_data()->findInt64(kKeyTime, &oldestTimestampUs) &&
        oldestTimestampUs > 0 && timestampUs > oldestTimestampUs) {
        durationExceeded = timestampUs - oldestTimestampUs > kMaxQueuedDurationUs;
    }

    if (!waitingForSync_ &&
        (pbuffers_.size() >= kMaxQueuedBuffers || durationExceeded)) {
        droppedBuffers_ += pbuffers_.size();
        droppedTotal_ += pbuffers_.size();
        clearQueuedBuffers();
        waitingForSync_ = true;
        keyframeWanted_ = true;
        syncWaitDroppedBuffers_ = 0;
        syncWaitStarted_ = std::chrono::steady_clock::now();
        {
            Log_w("video decoder backlog exceeded %lld us; briefly waiting for an IDR frame",
                  static_cast<long long>(kMaxQueuedDurationUs));
        }
    }

    if (waitingForSync_ && !nalInfo.hasCodecConfig && !nalInfo.hasIdr) {
        const bool waitExpired = syncWaitDroppedBuffers_ >= kMaxSyncWaitBuffers ||
            std::chrono::steady_clock::now() - syncWaitStarted_ >= kMaxSyncWait;
        if (!waitExpired) {
            ++droppedBuffers_;
            ++droppedTotal_;
            ++syncWaitDroppedBuffers_;
            buffer->release();
            return;
        }

        // Some transitions do not emit an IDR promptly. The decoder still owns its
        // previous reference frames, so resume feeding instead of freezing forever.
        waitingForSync_ = false;
        syncWaitDroppedBuffers_ = 0;
        {
            Log_w("video decoder IDR wait expired after dropping %d buffers; resuming stream",
                  static_cast<int>(droppedBuffers_));
        }
        droppedBuffers_ = 0;
        buffer->meta_data()->setInt32(kKeyIsSyncFrame, 1);
    } else {
        buffer->meta_data()->setInt32(kKeyIsSyncFrame, nalInfo.hasIdr ? 1 : 0);
    }

    pbuffers_.push(buffer);

    if (nalInfo.hasIdr && waitingForSync_) {
        waitingForSync_ = false;
        syncWaitDroppedBuffers_ = 0;
        Log_w("video decoder resynchronized after dropping %d buffers",
                  static_cast<int>(droppedBuffers_));
        droppedBuffers_ = 0;
    }

    Log_v("queueBuffer new size %d", pbuffers_.size());
    cond_.notify_one();
}

sp<MetaData>  OMXSource::getFormat(){
    return format_;
}

MediaBuffer* OMXSource::nextBuffer(){
    Log_v("nextBuffer");
    std::unique_lock<std::mutex> l(mutex_);

    while (!quitFlag_) {
        if (pbuffers_.empty() && pushLast_ && pushesLeft_ > 0) {
            // Ce thread est aussi celui qui livre les images decodees : tant qu'il attend ici, la
            // derniere image reste bloquee (ecran fige jusqu'au prochain mouvement). On lui donne
            // une unite vide pour qu'il reparte livrer l'image.
            if (cond_.wait_for(l, kPushDelay) == std::cv_status::timeout
                    && pbuffers_.empty() && !quitFlag_) {
                pushesLeft_--;
                MediaBuffer *aud = new MediaBuffer(sizeof(kAccessUnitDelimiter));
                memcpy(aud->data(), kAccessUnitDelimiter, sizeof(kAccessUnitDelimiter));
                aud->set_range(0, sizeof(kAccessUnitDelimiter));
                aud->meta_data()->clear();
                aud->meta_data()->setInt64(kKeyTime, lastTimestampUs_);
                aud->meta_data()->setInt32(kKeyIsSyncFrame, 0);
                return aud;
            }
            continue;
        }
        if (pbuffers_.empty()){
            cond_.wait_until(l, std::chrono::steady_clock::now() + std::chrono::milliseconds(1000));
            continue;
        }

        Log_v("buffer size %d", pbuffers_.size());
        MediaBuffer *buffer = pbuffers_.front();
        pbuffers_.pop();
        Log_v("found buffer %d", pbuffers_.size());
        pushesLeft_ = kMaxPushes;
        buffer->meta_data()->findInt64(kKeyTime, &lastTimestampUs_);
        return buffer;
    }

    return nullptr;
}

status_t OMXSource::read(MediaBuffer **buffer, const MediaSource::ReadOptions *options) {
    Log_v("read");

    MediaBuffer* mBuffer = nextBuffer();
    if (!mBuffer){
        return ERROR_END_OF_STREAM;
    }

    mBuffer->setObserver(this);
    mBuffer->add_ref();
    (*buffer) = mBuffer;

    return OK;

}

void OMXSource::signalBufferReturned(MediaBuffer *buffer) {
    Log_v("signalBufferReturned: %p", buffer);
    buffer->setObserver(nullptr);
    buffer->release();
}

status_t OMXSource::start(MetaData *params){
    Log_i("start");
    return OK;
}

status_t OMXSource::stop() {
    Log_d("stopping");
    std::unique_lock<std::mutex> l(mutex_);

    if (!quitFlag_) {
        Log_i("stop");
        quitFlag_ = true;
        Log_v("quit flag to true");
        Log_d("delete pbuffer: %d", pbuffers_.size());
        clearQueuedBuffers();
        cond_.notify_one();
    }
    Log_d("stopped");
    return OK;
}

void OMXSource::clearQueuedBuffers() {
    while (!pbuffers_.empty()) {
        MediaBuffer* buffer = pbuffers_.front();
        pbuffers_.pop();
        buffer->release();
    }
}
