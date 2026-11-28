package org.mcfso.videos.natives;

import java.nio.ByteBuffer;

/**
 * 精简版 FFmpeg 的 JNI 声明。
 *
 * <p>约定：一个句柄只由一条线程使用。视频句柄负责解出 RGBA 帧，
 * 音频句柄负责解出 S16/48kHz/立体声 PCM。</p>
 */
public final class FfmpegNative {
    private FfmpegNative() {
    }

    public static final int KIND_VIDEO = 1;
    public static final int KIND_AUDIO = 2;

    /** 音频统一输出参数 */
    public static final int AUDIO_SAMPLE_RATE = 48000;
    public static final int AUDIO_CHANNELS = 2;
    public static final int AUDIO_BYTES_PER_SAMPLE = 2;

    public static native String version0();

    public static native String lastError0();

    public static native long open0(String path, int kind, int maxWidth);

    /** 返回 [宽, 高, 时长微秒, fps*1000, hasVideo, hasAudio, 采样率, 声道数] */
    public static native long[] info0(long handle);

    /** 返回 1=有帧 0=结束 -1=错误；out 里回填 [ptsMicros, width, height] */
    public static native int nextFrame0(long handle, ByteBuffer rgba, int stride, long[] out);

    /** 返回写入字节数，0=结束，-1=错误 */
    public static native int readAudio0(long handle, ByteBuffer pcm, int maxBytes);

    public static native void seek0(long handle, long ptsMicros);

    public static native void close0(long handle);

    public static String version() {
        return NativeLib.isLoaded() ? version0() : "native not loaded";
    }

    public static String lastError() {
        return NativeLib.isLoaded() ? lastError0() : "native not loaded";
    }
}
