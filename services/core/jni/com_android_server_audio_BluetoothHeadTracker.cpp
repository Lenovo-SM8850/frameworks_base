/*
 * SPDX-License-Identifier: Apache-2.0
 */

#define LOG_TAG "BluetoothHeadTracker"

#include <android-base/unique_fd.h>
#include <fcntl.h>
#include <linux/input.h>
#include <linux/uhid.h>
#include <nativehelper/JNIHelp.h>
#include <poll.h>
#include <pthread.h>
#include <sys/eventfd.h>
#include <unistd.h>

#include <atomic>
#include <cerrno>
#include <chrono>
#include <cstdint>
#include <cstring>
#include <memory>

namespace android {
namespace {

// Android Head Tracker HID v1.0, with a Bluetooth identity address in feature
// report 2.
// clang-format off
constexpr uint8_t kDescriptor[] = {
        0x05, 0x20, 0x09, 0xe1, 0xa1, 0x01,
        // Read-only description and persistent ID.
        0x85, 0x02,
        0x0a, 0x08, 0x03, 0x15, 0x00, 0x25, 0xff, 0x75, 0x08, 0x95, 23, 0xb1, 0x03,
        0x0a, 0x02, 0x03, 0x95, 16, 0xb1, 0x03,
        // Reporting state, power state and 20–100 ms interval.
        0x85, 0x01,
        0x0a, 0x16, 0x03, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x01,
        0xa1, 0x02, 0x0a, 0x40, 0x08, 0x0a, 0x41, 0x08, 0xb1, 0x00, 0xc0,
        0x0a, 0x19, 0x03,
        0xa1, 0x02, 0x0a, 0x55, 0x08, 0x0a, 0x51, 0x08, 0xb1, 0x00, 0xc0,
        0x0a, 0x0e, 0x03, 0x15, 0x00, 0x25, 0x3f, 0x35, 20, 0x45, 100,
        0x75, 0x06, 0x95, 0x01, 0x66, 0x01, 0x10, 0x55, 0x0d, 0xb1, 0x02,
        // Signed axis-angle and angular velocity in radians and radians per second.
        0x0a, 0x44, 0x05, 0x16, 0x01, 0x80, 0x26, 0xff, 0x7f,
        0x37, 0x5f, 0x4f, 0x46, 0xed, 0x47, 0xa1, 0xb0, 0xb9, 0x12,
        0x65, 0x00, 0x55, 0x08, 0x75, 0x10, 0x95, 0x03, 0x81, 0x02,
        0x0a, 0x45, 0x05, 0x35, 0xe0, 0x45, 0x20, 0x55, 0x00, 0x81, 0x02,
        // Reference frame discontinuity counter.
        0x0a, 0x46, 0x05, 0x15, 0x00, 0x26, 0xff, 0x00, 0x35, 0x00, 0x45, 0x00,
        0x75, 0x08, 0x95, 0x01, 0x81, 0x02, 0xc0,
};
// clang-format on
constexpr char kDescription[] = "#AndroidHeadTracker#1.0";
constexpr size_t kAddressSize = 6;
constexpr size_t kPoseSize = 13;
constexpr uint8_t kReportingAndPowered = 0x03;

bool writeEvent(int fd, const uhid_event& event) {
    return TEMP_FAILURE_RETRY(write(fd, &event, sizeof(event))) ==
            static_cast<ssize_t>(sizeof(event));
}

class Tracker {
public:
    explicit Tracker(const uint8_t* address)
          : mFd(open("/dev/uhid", O_RDWR | O_NONBLOCK | O_CLOEXEC)),
            mWake(eventfd(0, EFD_CLOEXEC | EFD_NONBLOCK)) {
        static_assert(sizeof(kDescription) == 24);
        mIdentity[0] = 2;
        memcpy(mIdentity + 1, kDescription, sizeof(kDescription) - 1);
        mIdentity[32] = 'B';
        mIdentity[33] = 'T';
        memcpy(mIdentity + 34, address, kAddressSize);
    }

    bool start() {
        if (mFd.get() < 0 || mWake.get() < 0) return false;
        uhid_event event{};
        event.type = UHID_CREATE2;
        constexpr char kName[] = "Bluetooth Head Tracker";
        memcpy(event.u.create2.name, kName, sizeof(kName));
        memcpy(event.u.create2.rd_data, kDescriptor, sizeof(kDescriptor));
        event.u.create2.rd_size = sizeof(kDescriptor);
        event.u.create2.bus = BUS_VIRTUAL;
        if (!writeEvent(mFd.get(), event)) return false;
        mHasThread = pthread_create(
                             &mThread, nullptr,
                             [](void* tracker) -> void* {
                                 static_cast<Tracker*>(tracker)->run();
                                 return nullptr;
                             },
                             this) == 0;
        return mHasThread;
    }

    ~Tracker() {
        if (!mHasThread) return;
        TEMP_FAILURE_RETRY(eventfd_write(mWake.get(), 1));
        pthread_join(mThread, nullptr);
        // Closing the control fd also removes the kernel HID device.
    }

    int getStatus() const {
        if (!mRunning.load()) return -1;
        return (mConfig.load() & kReportingAndPowered) == kReportingAndPowered ? 1 : 0;
    }

    void sendPose(const uint8_t* pose) {
        const uint8_t config = mConfig.load();
        if ((config & kReportingAndPowered) != kReportingAndPowered) return;

        // The Java session serializes pose writes. Allow for ordinary Bluetooth
        // arrival jitter.
        auto now = std::chrono::steady_clock::now();
        const auto interval = std::chrono::milliseconds(20 + (config >> 2) * 80 / 63);
        if (now - mLastPose + std::chrono::milliseconds(2) < interval) return;
        uhid_event event{};
        event.type = UHID_INPUT2;
        event.u.input2.size = 1 + kPoseSize;
        event.u.input2.data[0] = 1;
        memcpy(event.u.input2.data + 1, pose, kPoseSize);
        if (writeEvent(mFd.get(), event)) mLastPose = now;
    }

private:
    void run() {
        pollfd fds[] = {{mFd.get(), POLLIN, 0}, {mWake.get(), POLLIN, 0}};
        while (TEMP_FAILURE_RETRY(poll(fds, 2, -1)) > 0 && fds[1].revents == 0) {
            if ((fds[0].revents & (POLLERR | POLLHUP | POLLNVAL)) != 0) break;
            uhid_event event{};
            const ssize_t size = TEMP_FAILURE_RETRY(read(mFd.get(), &event, sizeof(event)));
            if (size < 0 && errno == EAGAIN) continue;
            if (size < static_cast<ssize_t>(sizeof(event.type))) break;
            if (!handleEvent(event)) break;
        }
        mRunning = false;
        mConfig = 0;
    }

    bool handleEvent(const uhid_event& event) {
        uhid_event reply{};
        switch (event.type) {
            case UHID_GET_REPORT: {
                const auto& request = event.u.get_report;
                reply.type = UHID_GET_REPORT_REPLY;
                reply.u.get_report_reply.id = request.id;
                if (request.rtype == UHID_FEATURE_REPORT && request.rnum == 2) {
                    reply.u.get_report_reply.size = sizeof(mIdentity);
                    memcpy(reply.u.get_report_reply.data, mIdentity, sizeof(mIdentity));
                } else if (request.rtype == UHID_FEATURE_REPORT && request.rnum == 1) {
                    reply.u.get_report_reply.size = 2;
                    reply.u.get_report_reply.data[0] = 1;
                    reply.u.get_report_reply.data[1] = mConfig.load();
                } else {
                    reply.u.get_report_reply.err = EINVAL;
                }
                return writeEvent(mFd.get(), reply);
            }
            case UHID_SET_REPORT: {
                const auto& request = event.u.set_report;
                reply.type = UHID_SET_REPORT_REPLY;
                reply.u.set_report_reply.id = request.id;
                if (request.rtype == UHID_FEATURE_REPORT && request.rnum == 1 &&
                    request.size == 2 && request.data[0] == 1) {
                    mConfig = request.data[1];
                } else {
                    reply.u.set_report_reply.err = EINVAL;
                }
                return writeEvent(mFd.get(), reply);
            }
            case UHID_STOP:
                mConfig = 0;
                return true;
            default:
                return true;
        }
    }

    base::unique_fd mFd;
    base::unique_fd mWake;
    uint8_t mIdentity[40] = {};
    std::atomic<uint8_t> mConfig{0};
    std::atomic<bool> mRunning{true};
    std::chrono::steady_clock::time_point mLastPose;
    pthread_t mThread{};
    bool mHasThread = false;
};

jlong nativeOpen(JNIEnv* env, jclass, jbyteArray address) {
    if (env->GetArrayLength(address) != static_cast<jsize>(kAddressSize)) return 0;
    uint8_t bytes[kAddressSize];
    env->GetByteArrayRegion(address, 0, sizeof(bytes), reinterpret_cast<jbyte*>(bytes));
    auto tracker = std::make_unique<Tracker>(bytes);
    return tracker->start() ? reinterpret_cast<jlong>(tracker.release()) : 0;
}

jint nativeGetStatus(JNIEnv*, jclass, jlong tracker) {
    return reinterpret_cast<Tracker*>(tracker)->getStatus();
}

void nativeSendPose(JNIEnv* env, jclass, jlong tracker, jbyteArray pose) {
    if (env->GetArrayLength(pose) != static_cast<jsize>(kPoseSize)) return;
    uint8_t bytes[kPoseSize];
    env->GetByteArrayRegion(pose, 0, sizeof(bytes), reinterpret_cast<jbyte*>(bytes));
    reinterpret_cast<Tracker*>(tracker)->sendPose(bytes);
}

void nativeClose(JNIEnv*, jclass, jlong tracker) {
    delete reinterpret_cast<Tracker*>(tracker);
}

const JNINativeMethod kMethods[] = {
        {"nativeOpen", "([B)J", reinterpret_cast<void*>(nativeOpen)},
        {"nativeGetStatus", "(J)I", reinterpret_cast<void*>(nativeGetStatus)},
        {"nativeSendPose", "(J[B)V", reinterpret_cast<void*>(nativeSendPose)},
        {"nativeClose", "(J)V", reinterpret_cast<void*>(nativeClose)},
};

} // namespace

int register_android_server_audio_BluetoothHeadTracker(JNIEnv* env) {
    return jniRegisterNativeMethods(env, "com/android/server/audio/BluetoothHeadTracker", kMethods,
                                    sizeof(kMethods) / sizeof(kMethods[0]));
}

} // namespace android
