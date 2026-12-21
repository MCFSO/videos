package org.mcfso.videos.player;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;

import com.mojang.blaze3d.platform.NativeImage;

import org.mcfso.videos.natives.FfmpegNative;
import org.mcfso.videos.natives.NativeLib;

/**
 * 一个正在播放的视频。
 *
 * <p>线程模型：</p>
 * <ul>
 *   <li>解码线程：独占原生视频句柄，按播放时钟节流解码，把 RGBA 帧写进空闲帧槽。</li>
 *   <li>渲染线程：{@link #uploadTo(VideoTexture)} 取走最新的就绪帧并上传 GPU。</li>
 *   <li>音频线程：见 {@link AudioTrack}，独占另一个原生句柄。</li>
 * </ul>
 * <p>帧槽的所有权用 {@code free / ready / displaying} 三个状态描述，
 * 由同一把锁保护，任何时刻解码线程只写自己持有的槽，渲染线程只读自己取走的槽。</p>
 */
public final class VideoPlayer implements AutoCloseable {
    private static final int SLOT_COUNT = 4;
    /** 提前量：帧到点前 8ms 就放行，抵消渲染延迟 */
    private static final long PRESENT_LEAD_MICROS = 8_000L;

    private static final class FrameSlot {
        final NativeImage image;
        final ByteBuffer buffer;
        volatile long ptsMicros;

        FrameSlot(int width, int height) {
            this.image = new NativeImage(width, height, false);
            this.buffer = this.image.getPixelBytes();
        }
    }

    private final String source;
    private final long handle;
    private final int width;
    private final int height;
    private final int srcWidth;
    private final int srcHeight;
    private final long durationMicros;
    private final double fps;
    private final boolean hasAudio;
    private final AudioTrack audio;
    private final FrameSlot[] slots;

    private final Object lock = new Object();
    private final ArrayDeque<FrameSlot> free = new ArrayDeque<>();
    private FrameSlot ready;
    private FrameSlot displaying;

    private final Thread decoder;
    private volatile boolean running = true;
    private volatile boolean paused;
    private volatile boolean loop;
    private volatile boolean finished;
    private volatile long pendingSeekUs = -1L;
    private volatile long clockBaseMicros;
    private volatile long clockStartNanos = System.nanoTime();
    private volatile String error;
    private volatile long displayedPtsMicros;
    /** 暂停状态下 seek 之后是否要解一帧出来（预览/暂停跳转用） */
    private volatile boolean stepWhilePaused;

    private VideoPlayer(String source, long handle, int width, int height, int srcWidth, int srcHeight,
                        long durationMicros, double fps, boolean hasAudio, AudioTrack audio, boolean loop) {
        this.source = source;
        this.handle = handle;
        this.width = width;
        this.height = height;
        this.srcWidth = srcWidth;
        this.srcHeight = srcHeight;
        this.durationMicros = durationMicros;
        this.fps = fps;
        this.hasAudio = hasAudio;
        this.audio = audio;
        this.loop = loop;
        this.slots = new FrameSlot[SLOT_COUNT];
        for (int i = 0; i < SLOT_COUNT; i++) {
            this.slots[i] = new FrameSlot(width, height);
            this.free.addLast(this.slots[i]);
        }
        this.decoder = new Thread(this::decodeLoop, "videos-decode");
        this.decoder.setDaemon(true);
        this.decoder.start();
    }

    public static VideoPlayer open(String path, int maxWidth, boolean loop, boolean withAudio) throws IOException {
        if (!NativeLib.load()) {
            throw new IOException("原生库未就绪: " + NativeLib.status());
        }
        long handle = FfmpegNative.open0(path, FfmpegNative.KIND_VIDEO, Math.max(2, maxWidth));
        if (handle == 0L) {
            throw new IOException("打开视频失败: " + FfmpegNative.lastError());
        }
        long[] info = FfmpegNative.info0(handle);
        int w = (int) info[0];
        int h = (int) info[1];
        if (w <= 0 || h <= 0) {
            FfmpegNative.close0(handle);
            throw new IOException("视频尺寸异常: " + w + "x" + h);
        }
        int sw = (int) info[2];
        int sh = (int) info[3];
        boolean hasAudioStream = info[7] != 0L;
        AudioTrack audio = withAudio && hasAudioStream ? AudioTrack.open(path, loop) : null;
        try {
            return new VideoPlayer(path, handle, w, h, sw, sh, info[4], info[5] / 1000.0,
                    hasAudioStream, audio, loop);
        } catch (OutOfMemoryError oom) {
            FfmpegNative.close0(handle);
            if (audio != null) {
                audio.close();
            }
            throw new IOException("显存/内存不足以开辟 " + w + "x" + h + " 的帧缓存", oom);
        }
    }

    private void decodeLoop() {
        long[] out = new long[3];
        try {
            while (running) {
                long seekTo = pendingSeekUs;
                if (seekTo >= 0L) {
                    pendingSeekUs = -1L;
                    FfmpegNative.seek0(handle, seekTo);
                    synchronized (lock) {
                        if (ready != null) {
                            free.addLast(ready);
                            ready = null;
                        }
                    }
                    finished = false;
                    continue;
                }
                if (paused) {
                    if (stepWhilePaused) {
                        // 暂停状态下也要能出一帧：拖进度条预览 / 暂停时跳转，解一帧就停
                        stepWhilePaused = false;
                        FrameSlot slot = acquire();
                        if (slot == null) {
                            continue;
                        }
                        int result = FfmpegNative.nextFrame0(handle, slot.buffer, width * 4, out);
                        if (result < 0) {
                            error = FfmpegNative.lastError();
                            release(slot);
                            break;
                        }
                        if (result == 0) {
                            release(slot);
                            finished = true;
                            continue;
                        }
                        slot.ptsMicros = out[0];
                        publish(slot);
                    }
                    Thread.sleep(8L);
                    continue;
                }
                FrameSlot slot = acquire();
                if (slot == null) {
                    continue;
                }
                int result = FfmpegNative.nextFrame0(handle, slot.buffer, width * 4, out);
                if (result < 0) {
                    error = FfmpegNative.lastError();
                    release(slot);
                    break;
                }
                if (result == 0) {
                    release(slot);
                    if (loop) {
                        pendingSeekUs = 0L;
                        resetClock(0L);
                        continue;
                    }
                    finished = true;
                    break;
                }
                slot.ptsMicros = out[0];
                publish(slot);
                pace(out[0]);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            error = t.toString();
        }
    }

    private FrameSlot acquire() throws InterruptedException {
        synchronized (lock) {
            while (running && free.isEmpty()) {
                lock.wait(50L);
            }
            if (!running) {
                return null;
            }
            return free.pollFirst();
        }
    }

    private void release(FrameSlot slot) {
        synchronized (lock) {
            free.addLast(slot);
            lock.notifyAll();
        }
    }

    private void publish(FrameSlot slot) {
        synchronized (lock) {
            if (ready != null) {
                free.addLast(ready);
            }
            ready = slot;
            lock.notifyAll();
        }
    }

    private void pace(long ptsMicros) throws InterruptedException {
        long target = ptsMicros - PRESENT_LEAD_MICROS;
        while (true) {
            if (!running || paused || pendingSeekUs >= 0L) {
                return;
            }
            long delta = target - positionMicros();
            if (delta <= 0L) {
                return;
            }
            if (delta > 500_000L) {
                delta = 500_000L;
            }
            Thread.sleep(Math.max(1L, Math.min(delta / 1000L, 8L)));
        }
    }

    private void resetClock(long micros) {
        clockBaseMicros = micros;
        clockStartNanos = System.nanoTime();
    }

    /** 当前播放位置（微秒） */
    public long positionMicros() {
        if (paused) {
            return clockBaseMicros;
        }
        long position = clockBaseMicros + (System.nanoTime() - clockStartNanos) / 1000L;
        if (finished && durationMicros > 0L && position > durationMicros) {
            return durationMicros;
        }
        return position;
    }

    /**
     * 渲染线程每帧调用：取走最新解码帧并上传到纹理。返回是否有新帧。
     */
    public boolean uploadTo(VideoTexture texture) {
        NativeImage image;
        synchronized (lock) {
            if (ready == null) {
                return false;
            }
            FrameSlot slot = ready;
            ready = null;
            if (displaying != null) {
                free.addLast(displaying);
            }
            displaying = slot;
            image = slot.image;
            displayedPtsMicros = slot.ptsMicros;
            lock.notifyAll();
        }
        texture.upload(image);
        return true;
    }

    public void setPaused(boolean value) {
        if (value == paused) {
            return;
        }
        org.mcfso.videos.ExampleMod.LOGGER.info("videos: 播放状态 -> {}", value ? "暂停" : "继续");
        if (value) {
            long now = positionMicros();
            paused = true;
            clockBaseMicros = now;
            clockStartNanos = System.nanoTime();
        } else {
            clockBaseMicros = Math.max(0L, clockBaseMicros);
            clockStartNanos = System.nanoTime();
            paused = false;
        }
        stepWhilePaused = false;
        if (audio != null) {
            audio.setPaused(value);
        }
    }

    public void togglePaused() {
        setPaused(!paused);
    }

    public void seek(long micros) {
        long target = Math.max(0L, durationMicros > 0 ? Math.min(micros, durationMicros - 1L) : micros);
        clockBaseMicros = target;
        clockStartNanos = System.nanoTime();
        finished = false;
        pendingSeekUs = target;
        stepWhilePaused = paused;
        if (audio != null) {
            audio.seek(target);
        }
    }

    /**
     * 预览用跳转：强制保持暂停，只把目标时间的那一帧解出来放到 ready 里。
     * 拖动进度条时反复调用，解码线程会合并到最新的 target。
     */
    public void previewSeek(long micros) {
        if (!paused) {
            setPaused(true);
        }
        seek(micros);
        stepWhilePaused = true;
    }

    public boolean stepPending() {
        return stepWhilePaused;
    }

    public void seekRelative(long deltaMicros) {
        seek(positionMicros() + deltaMicros);
    }

    public void setLoop(boolean value) {
        this.loop = value;
        if (audio != null) {
            audio.setLoop(value);
        }
    }

    public boolean loop() {
        return loop;
    }

    public void setVolume(float value) {
        if (audio != null) {
            audio.setVolume(value);
        }
    }

    public float volume() {
        return audio != null ? audio.volume() : 0f;
    }

    public String source() {
        return source;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int srcWidth() {
        return srcWidth;
    }

    public int srcHeight() {
        return srcHeight;
    }

    public long durationMicros() {
        return durationMicros;
    }

    public double fps() {
        return fps;
    }

    public AudioTrack audioTrack() {
        return audio;
    }

    public boolean hasAudio() {
        return hasAudio && audio != null;
    }

    public boolean isPaused() {
        return paused;
    }

    public boolean isFinished() {
        return finished;
    }

    public long displayedPtsMicros() {
        return displayedPtsMicros;
    }

    public String error() {
        String e = error;
        if (e == null && audio != null) {
            e = audio.error();
        }
        return e;
    }

    @Override
    public void close() {
        running = false;
        paused = false;
        decoder.interrupt();
        try {
            decoder.join(800L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (audio != null) {
            audio.close();
        }
        FfmpegNative.close0(handle);
        for (FrameSlot slot : slots) {
            if (slot != null) {
                slot.image.close();
            }
        }
    }
}
