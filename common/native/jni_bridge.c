/*
 * JNI 桥接层：把 player.c 的解码接口暴露给 org.mcfso.videos.natives.FfmpegNative。
 * 句柄由 Java 侧保证单线程访问，这里不做额外加锁。
 */
#include <jni.h>
#include <stdint.h>
#include <string.h>

#include "player.h"

static VideoPlayer *handle_to_player(jlong handle) {
    return (VideoPlayer *)(intptr_t)handle;
}

JNIEXPORT jstring JNICALL Java_org_mcfso_videos_natives_FfmpegNative_version0
  (JNIEnv *env, jclass cls) {
    (void)cls;
    return (*env)->NewStringUTF(env, vp_version());
}

JNIEXPORT jstring JNICALL Java_org_mcfso_videos_natives_FfmpegNative_lastError0
  (JNIEnv *env, jclass cls) {
    (void)cls;
    const char *msg = vp_last_error();
    return (*env)->NewStringUTF(env, msg ? msg : "");
}

JNIEXPORT jlong JNICALL Java_org_mcfso_videos_natives_FfmpegNative_open0
  (JNIEnv *env, jclass cls, jstring path, jint kind, jint maxWidth) {
    (void)cls;
    if (!path) return 0;
    const char *cpath = (*env)->GetStringUTFChars(env, path, NULL);
    if (!cpath) return 0;
    VideoPlayer *p = vp_open(cpath, (int)kind, (int)maxWidth);
    (*env)->ReleaseStringUTFChars(env, path, cpath);
    return (jlong)(intptr_t)p;
}

JNIEXPORT jlongArray JNICALL Java_org_mcfso_videos_natives_FfmpegNative_info0
  (JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    VideoPlayer *p = handle_to_player(handle);
    jlong values[10];
    memset(values, 0, sizeof(values));
    VideoInfo info;
    if (p && vp_info(p, &info) == 0) {
        values[0] = info.width;
        values[1] = info.height;
        values[2] = info.src_width;
        values[3] = info.src_height;
        values[4] = info.duration_us;
        values[5] = (jlong)(info.fps * 1000.0 + 0.5);   /* fps * 1000，避免浮点跨语言 */
        values[6] = info.has_video;
        values[7] = info.has_audio;
        values[8] = info.sample_rate;
        values[9] = info.channels;
    }
    jlongArray arr = (*env)->NewLongArray(env, 10);
    if (!arr) return NULL;
    (*env)->SetLongArrayRegion(env, arr, 0, 10, values);
    return arr;
}

JNIEXPORT jint JNICALL Java_org_mcfso_videos_natives_FfmpegNative_nextFrame0
  (JNIEnv *env, jclass cls, jlong handle, jobject rgba, jint stride, jlongArray out) {
    (void)cls;
    VideoPlayer *p = handle_to_player(handle);
    if (!p || !rgba) return -1;
    uint8_t *dst = (uint8_t *)(*env)->GetDirectBufferAddress(env, rgba);
    if (!dst) return -1;
    int64_t pts = 0;
    int w = 0, h = 0;
    int ret = vp_next_frame(p, dst, (int)stride, &pts, &w, &h);
    if (out) {
        jlong vals[3];
        vals[0] = (jlong)pts;
        vals[1] = (jlong)w;
        vals[2] = (jlong)h;
        (*env)->SetLongArrayRegion(env, out, 0, 3, vals);
    }
    return (jint)ret;
}

JNIEXPORT jint JNICALL Java_org_mcfso_videos_natives_FfmpegNative_readAudio0
  (JNIEnv *env, jclass cls, jlong handle, jobject pcm, jint maxBytes) {
    (void)cls;
    VideoPlayer *p = handle_to_player(handle);
    if (!p || !pcm) return -1;
    uint8_t *dst = (uint8_t *)(*env)->GetDirectBufferAddress(env, pcm);
    if (!dst) return -1;
    return (jint)vp_read_audio(p, dst, (int)maxBytes);
}

JNIEXPORT void JNICALL Java_org_mcfso_videos_natives_FfmpegNative_seek0
  (JNIEnv *env, jclass cls, jlong handle, jlong ptsUs) {
    (void)env; (void)cls;
    VideoPlayer *p = handle_to_player(handle);
    if (p) vp_seek(p, (int64_t)ptsUs);
}

JNIEXPORT void JNICALL Java_org_mcfso_videos_natives_FfmpegNative_close0
  (JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    VideoPlayer *p = handle_to_player(handle);
    if (p) vp_close(p);
}
