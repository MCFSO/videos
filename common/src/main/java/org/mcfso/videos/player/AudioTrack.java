package org.mcfso.videos.player;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicReference;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.natives.FfmpegNative;

/**
 * 音频轨：独占一个原生句柄 + 一条 Java Sound 输出线，独立线程里解码并播放。
 *
 * <p>{@link SourceDataLine#write} 本身是阻塞的，所以这就是天然的实时节流器，
 * 不需要额外的 PCM 环形缓冲区。</p>
 */
public final class AudioTrack implements AutoCloseable {
    private static final int CHUNK = 16384;

    private final long handle;
    private final SourceDataLine line;
    private final Thread thread;
    private final ByteBuffer pcm = ByteBuffer.allocateDirect(CHUNK);
    private final byte[] bytes = new byte[CHUNK];
    private final AtomicReference<String> error = new AtomicReference<>();

    private volatile boolean running = true;
    private volatile boolean paused;
    private volatile boolean loop;
    private volatile long pendingSeekUs = -1L;
    private volatile float volume = 1.0f;
    private long written;

    private AudioTrack(long handle, SourceDataLine line) {
        this.handle = handle;
        this.line = line;
        this.thread = new Thread(this::run, "videos-audio");
        this.thread.setDaemon(true);
        this.thread.start();
    }

    /**
     * 打开音频轨；文件里没有音轨或音频设备不可用时返回 null（视频照常播放）。
     */
    public static AudioTrack open(String path, boolean loop) {
        long handle = FfmpegNative.open0(path, FfmpegNative.KIND_AUDIO, 0);
        if (handle == 0L) {
            ExampleMod.LOGGER.info("videos: 这个文件没有音频轨（{}）", FfmpegNative.lastError());
            return null;
        }
        AudioFormat format = new AudioFormat(FfmpegNative.AUDIO_SAMPLE_RATE, 16,
                FfmpegNative.AUDIO_CHANNELS, true, false);
        try {
            DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
            SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info);
            int buffer = CHUNK * 4;
            try {
                line.open(format, buffer);
            } catch (IllegalArgumentException badBuffer) {
                ExampleMod.LOGGER.info("videos: 音频线不支持 {} 字节缓冲，改用默认值", buffer);
                line.open(format);
            }
            line.start();
            AudioTrack track = new AudioTrack(handle, line);
            track.loop = loop;
            ExampleMod.LOGGER.info("videos: 音频已打开 {}Hz/{}ch, 缓冲 {} 字节, 输出设备={}",
                    FfmpegNative.AUDIO_SAMPLE_RATE, FfmpegNative.AUDIO_CHANNELS, line.getBufferSize(),
                    describeDevice(line));
            if (!loggedMixers) {
                loggedMixers = true;
                ExampleMod.LOGGER.info("videos: Java Sound 可用输出设备 -> {}", mixerNames());
            }
            return track;
        } catch (Throwable e) {
            ExampleMod.LOGGER.warn("videos: 音频输出打不开，只能静音播放: {}", e.toString());
            FfmpegNative.close0(handle);
            return null;
        }
    }

    private static boolean loggedMixers;

    /** 找出这条 SourceDataLine 挂在哪个混音器上（方便排查“游戏有声、视频没声”） */
    private static String describeDevice(SourceDataLine line) {
        AudioFormat format = line.getFormat();
        DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
        for (javax.sound.sampled.Mixer.Info mi : AudioSystem.getMixerInfo()) {
            try {
                if (AudioSystem.getMixer(mi).isLineSupported(info)) {
                    return mi.getName();
                }
            } catch (Exception ignored) {
                // 忽略打不开的混音器
            }
        }
        return "未知";
    }

    private static String mixerNames() {
        StringBuilder sb = new StringBuilder();
        for (javax.sound.sampled.Mixer.Info mi : AudioSystem.getMixerInfo()) {
            if (sb.length() > 0) {
                sb.append(" | ");
            }
            sb.append(mi.getName());
        }
        return sb.toString();
    }
    private void run() {
        try {
            while (running) {
                if (paused) {
                    Thread.sleep(10L);
                    continue;
                }
                long seekTo = pendingSeekUs;
                if (seekTo >= 0L) {
                    pendingSeekUs = -1L;
                    FfmpegNative.seek0(handle, seekTo);
                    continue;
                }
                int n = FfmpegNative.readAudio0(handle, pcm, CHUNK);
                if (n < 0) {
                    error.set(FfmpegNative.lastError());
                    break;
                }
                if (n == 0) {
                    if (loop) {
                        FfmpegNative.seek0(handle, 0L);
                        continue;
                    }
                    break;
                }
                pcm.clear();
                pcm.limit(n);
                pcm.get(bytes, 0, n);
                applyVolume(bytes, n);
                line.write(bytes, 0, n);
                if (written == 0) {
                    ExampleMod.LOGGER.info("videos: 首个 PCM 块已写出 {} 字节（音量 {}）", n, volume);
                }
                written += n;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            ExampleMod.LOGGER.warn("videos: 音频线程异常: {}", e.toString());
            error.set(e.toString());
        } finally {
            if (written == 0) {
                ExampleMod.LOGGER.warn("videos: 音频线程结束但一个字节都没写出去（error={}）", error.get());
            }
            try {
                line.stop();
                line.flush();
                line.close();
            } catch (Exception ignored) {
                // 关闭失败无需关注
            }
        }
    }

    private void applyVolume(byte[] data, int length) {
        float v = volume;
        if (v >= 0.999f) {
            return;
        }
        if (v < 0f) {
            v = 0f;
        }
        for (int i = 0; i + 1 < length; i += 2) {
            short s = (short) ((data[i] & 0xFF) | (data[i + 1] << 8));
            int scaled = (int) (s * v);
            if (scaled > Short.MAX_VALUE) {
                scaled = Short.MAX_VALUE;
            } else if (scaled < Short.MIN_VALUE) {
                scaled = Short.MIN_VALUE;
            }
            data[i] = (byte) scaled;
            data[i + 1] = (byte) (scaled >> 8);
        }
    }

    public void setPaused(boolean value) {
        this.paused = value;
    }

    public void setLoop(boolean value) {
        this.loop = value;
    }

    public void setVolume(float value) {
        this.volume = Math.max(0f, Math.min(1f, value));
    }

    public float volume() {
        return volume;
    }

    public void seek(long micros) {
        this.pendingSeekUs = Math.max(0L, micros);
    }

    public long writtenBytes() {
        return written;
    }

    public String error() {
        return error.get();
    }

    @Override
    public void close() {
        running = false;
        thread.interrupt();
        try {
            thread.join(400L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        FfmpegNative.close0(handle);
    }
}
