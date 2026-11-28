import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

import org.mcfso.videos.natives.FfmpegNative;

/**
 * 最小 JNI 冒烟测试：不启动 Minecraft，验证 Java -> native 的参数编组
 * （String、direct ByteBuffer、long[] 回填）与解码结果。
 *
 * 用法: java NativeSmokeTest <dll路径> <媒体文件> <输出ppm>
 */
public final class NativeSmokeTest {
    public static void main(String[] args) throws Exception {
        System.load(args[0]);
        System.out.println("native: " + FfmpegNative.version0());

        long handle = FfmpegNative.open0(args[1], FfmpegNative.KIND_VIDEO, 1280);
        if (handle == 0L) {
            throw new IllegalStateException("open failed: " + FfmpegNative.lastError0());
        }
        long[] info = FfmpegNative.info0(handle);
        int w = (int) info[0];
        int h = (int) info[1];
        System.out.printf("video %dx%d (src %dx%d) dur=%dus fps=%.2f hasAudio=%d%n",
                w, h, info[2], info[3], info[4], info[5] / 1000.0, info[7]);

        ByteBuffer rgba = ByteBuffer.allocateDirect(w * h * 4);
        long[] out = new long[3];
        int decoded = 0;
        long lastPts = 0;
        for (int i = 0; i < 30; i++) {
            int r = FfmpegNative.nextFrame0(handle, rgba, w * 4, out);
            if (r <= 0) {
                System.out.println("frame " + i + " -> " + r + " (" + FfmpegNative.lastError0() + ")");
                break;
            }
            decoded++;
            lastPts = out[0];
            if (out[1] != w || out[2] != h) {
                throw new IllegalStateException("unexpected frame size " + out[1] + "x" + out[2]);
            }
        }
        System.out.printf("decoded %d frames, lastPts=%dus%n", decoded, lastPts);

        // 把最后一帧写成 PPM，确认 RGBA 通道顺序正确
        rgba.position(0);
        byte[] raw = new byte[w * h * 4];
        rgba.get(raw);
        StringBuilder header = new StringBuilder("P6\n" + w + " " + h + "\n255\n");
        byte[] head = header.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] ppm = new byte[head.length + w * h * 3];
        System.arraycopy(head, 0, ppm, 0, head.length);
        for (int i = 0, j = head.length; i < w * h; i++, j += 3) {
            ppm[j] = raw[i * 4];
            ppm[j + 1] = raw[i * 4 + 1];
            ppm[j + 2] = raw[i * 4 + 2];
        }
        Files.write(Path.of(args[2]), ppm);

        FfmpegNative.seek0(handle, 2_000_000L);
        int afterSeek = FfmpegNative.nextFrame0(handle, rgba, w * 4, out);
        System.out.println("after seek(2s): status=" + afterSeek + " pts=" + out[0]);

        FfmpegNative.close0(handle);

        long audio = FfmpegNative.open0(args[1], FfmpegNative.KIND_AUDIO, 0);
        if (audio == 0L) {
            System.out.println("audio: none (" + FfmpegNative.lastError0() + ")");
        } else {
            ByteBuffer pcm = ByteBuffer.allocateDirect(16384);
            long total = 0;
            for (int i = 0; i < 20; i++) {
                int n = FfmpegNative.readAudio0(audio, pcm, 16384);
                if (n <= 0) {
                    break;
                }
                total += n;
            }
            System.out.println("audio bytes: " + total);
            FfmpegNative.close0(audio);
        }
        System.out.println("OK");
    }
}
