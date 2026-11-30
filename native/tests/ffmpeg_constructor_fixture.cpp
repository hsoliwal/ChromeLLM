// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
// Controlled real-JNI ownership fixture. Does not use or emulate FFmpeg decoding.
#include <jni.h>
#include <cstdint>
#include <new>

namespace {
struct Handle { int width; int height; double fps; };
Handle* live = nullptr;
jobject primary = nullptr;
jobject cleanup = nullptr;
int failure_stage = 0;
int width = 32;
int height = 24;
double fps = 5;
bool close_before_destroy = false;
bool zero_handle = false;
bool null_version = false;
int creates = 0;
int close_attempts = 0;
int destroys = 0;
jint calls[32] = {};
jsize call_count = 0;

void record(jint event) { if (call_count < 32) calls[call_count++] = event; }
bool fail(JNIEnv* env, int stage) {
    if (failure_stage != stage) return false;
    if (primary != nullptr) env->Throw(static_cast<jthrowable>(primary));
    return true;
}
void reject(JNIEnv* env, const char* message) {
    jclass type = env->FindClass("java/lang/AssertionError");
    if (type != nullptr) { env->ThrowNew(type, message); env->DeleteLocalRef(type); }
}
bool valid(JNIEnv* env, jlong value) {
    if (live != nullptr && reinterpret_cast<std::intptr_t>(live) == value) return true;
    reject(env, "fixture received an invalid native handle");
    return false;
}
jintArray array(JNIEnv* env, const jint* values, jsize size) {
    jintArray out = env->NewIntArray(size);
    if (out != nullptr) env->SetIntArrayRegion(out, 0, size, values);
    return out;
}
}

extern "C" JNIEXPORT void JNICALL
Java_io_synexia_chromellm_video_nativebridge_JniFfmpegConstructorTest_00024Probe_configure(
        JNIEnv* env, jclass, jint stage, jthrowable failure, jthrowable close_failure,
        jboolean before_destroy, jint w, jint h, jdouble rate, jboolean zero, jboolean null_name) {
    if (live != nullptr) { reject(env, "release prior fixture handle before configuring"); return; }
    if (primary != nullptr) env->DeleteGlobalRef(primary);
    if (cleanup != nullptr) env->DeleteGlobalRef(cleanup);
    primary = nullptr;
    cleanup = nullptr;
    if (failure != nullptr) {
        primary = env->NewGlobalRef(failure);
        if (primary == nullptr) return;
    }
    if (close_failure != nullptr) {
        cleanup = env->NewGlobalRef(close_failure);
        if (cleanup == nullptr) return;
    }
    failure_stage = stage; width = w; height = h; fps = rate;
    close_before_destroy = before_destroy; zero_handle = zero; null_version = null_name;
    creates = 0; close_attempts = 0; destroys = 0; call_count = 0;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_io_synexia_chromellm_video_nativebridge_JniFfmpegConstructorTest_00024Probe_counts(JNIEnv* env, jclass) {
    const jint values[] = {creates, close_attempts, destroys, live == nullptr ? 0 : 1};
    return array(env, values, 4);
}

extern "C" JNIEXPORT jintArray JNICALL
Java_io_synexia_chromellm_video_nativebridge_JniFfmpegConstructorTest_00024Probe_events(JNIEnv* env, jclass) {
    return array(env, calls, call_count);
}

extern "C" JNIEXPORT void JNICALL
Java_io_synexia_chromellm_video_nativebridge_JniFfmpegConstructorTest_00024Probe_releaseResidual(JNIEnv*, jclass) {
    delete live;
    live = nullptr;
}

extern "C" JNIEXPORT jlong JNICALL
Java_io_synexia_chromellm_video_nativebridge_NativeFfmpegDecoder_open(JNIEnv* env, jclass, jstring) {
    record(1);
    if (fail(env, 1) || zero_handle) return 0;
    if (live != nullptr) { reject(env, "fixture open has an existing live handle"); return 0; }
    live = new (std::nothrow) Handle{width, height, fps};
    if (live == nullptr) { reject(env, "fixture native allocation failed"); return 0; }
    creates++;
    return static_cast<jlong>(reinterpret_cast<std::intptr_t>(live));
}

extern "C" JNIEXPORT jint JNICALL
Java_io_synexia_chromellm_video_nativebridge_NativeFfmpegDecoder_width(JNIEnv* env, jclass, jlong value) {
    record(2);
    if (!valid(env, value) || fail(env, 2)) return 0;
    return live->width;
}

extern "C" JNIEXPORT jint JNICALL
Java_io_synexia_chromellm_video_nativebridge_NativeFfmpegDecoder_height(JNIEnv* env, jclass, jlong value) {
    record(3);
    if (!valid(env, value) || fail(env, 3)) return 0;
    return live->height;
}

extern "C" JNIEXPORT jdouble JNICALL
Java_io_synexia_chromellm_video_nativebridge_NativeFfmpegDecoder_framesPerSecond(JNIEnv* env, jclass, jlong value) {
    record(4);
    if (!valid(env, value) || fail(env, 4)) return 0;
    return live->fps;
}

extern "C" JNIEXPORT jstring JNICALL
Java_io_synexia_chromellm_video_nativebridge_NativeFfmpegDecoder_version(JNIEnv* env, jclass) {
    record(5);
    if (fail(env, 5) || null_version) return nullptr;
    return env->NewStringUTF("fixture");
}

extern "C" JNIEXPORT jint JNICALL
Java_io_synexia_chromellm_video_nativebridge_NativeFfmpegDecoder_nextRgba(JNIEnv* env, jclass, jlong value, jbyteArray) {
    record(7);
    if (!valid(env, value)) return -1;
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_io_synexia_chromellm_video_nativebridge_NativeFfmpegDecoder_seekMillis(JNIEnv* env, jclass, jlong value, jlong) {
    record(8);
    return valid(env, value) ? 0 : -1;
}

extern "C" JNIEXPORT void JNICALL
Java_io_synexia_chromellm_video_nativebridge_NativeFfmpegDecoder_close(JNIEnv* env, jclass, jlong value) {
    record(6);
    close_attempts++;
    if (!valid(env, value)) return;
    if (close_before_destroy && cleanup != nullptr) {
        env->Throw(static_cast<jthrowable>(cleanup));
        return;
    }
    delete live;
    live = nullptr;
    destroys++;
    if (cleanup != nullptr) env->Throw(static_cast<jthrowable>(cleanup));
}
