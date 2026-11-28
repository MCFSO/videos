import org.mcfso.videos.player.AudioTrack;

/**
 * 不启动游戏，验证「JNI 解码 → Java Sound 输出」这条音频链路：
 * 打开音轨、播放 3 秒、打印是否真的写进了声卡。
 *
 * 用法：java -cp <fabric runtime classpath> AudioSmokeTest <dll> <媒体文件>
 */
public final class AudioSmokeTest {
    public static void main(String[] args) throws Exception {
        System.load(args[0]);
        javax.sound.sampled.AudioFormat format =
                new javax.sound.sampled.AudioFormat(48000, 16, 2, true, false);
        var info = new javax.sound.sampled.DataLine.Info(javax.sound.sampled.SourceDataLine.class, format);
        System.out.println("mixer lines: " + java.util.Arrays.toString(javax.sound.sampled.AudioSystem.getMixerInfo()));

        AudioTrack track = AudioTrack.open(args[1], false);
        System.out.println("AudioTrack = " + track);
        if (track == null) {
            System.out.println("FAIL: 音轨打不开");
            return;
        }
        Thread.sleep(3000L);
        System.out.println("error = " + track.error());
        track.close();
        System.out.println("done");
    }
}
