package org.mcfso.videos.natives;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

import net.minecraft.client.Minecraft;

/**
 * 原生库加载器：把 jar 里的 {@code videos_ffmpeg.dll} 释放到存档目录外层的
 * {@code videos-natives/<版本>/} 下再 System.load，方便热替换与排查。
 */
public final class NativeLib {
    private static final String LIB_NAME = "videos_ffmpeg";
    /** 改了 native 代码就改这个版本号，保证旧 dll 被覆盖 */
    private static final String BUILD_TAG = "26.3-1";

    private static volatile boolean loaded;
    private static volatile String status = "未加载";
    private static volatile Throwable failure;

    private NativeLib() {
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static String status() {
        return status;
    }

    public static Throwable failure() {
        return failure;
    }

    /** 幂等加载 */
    public static synchronized boolean load() {
        if (loaded) {
            return true;
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        if (!os.contains("win") || !arch.contains("64")) {
            status = "当前平台的精简 FFmpeg 原生库未内置于此构建 (" + os + "/" + arch + ")";
            return false;
        }
        String resource = "/natives/windows-x64/" + LIB_NAME + ".dll";
        try {
            Path dir = Minecraft.getInstance().gameDirectory.toPath()
                    .resolve("videos-natives").resolve(BUILD_TAG);
            Files.createDirectories(dir);
            Path target = dir.resolve(LIB_NAME + ".dll");
            extract(resource, target);
            System.load(target.toAbsolutePath().toString());
            loaded = true;
            status = FfmpegNative.version0();
        } catch (Throwable t) {
            failure = t;
            status = "加载失败: " + t;
        }
        return loaded;
    }

    private static void extract(String resource, Path target) throws IOException {
        try (InputStream in = NativeLib.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("jar 内缺少资源 " + resource);
            }
            byte[] data = in.readAllBytes();
            boolean same = Files.isRegularFile(target) && Files.size(target) == data.length;
            if (!same) {
                Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
                try (OutputStream out = Files.newOutputStream(tmp)) {
                    out.write(data);
                }
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            // 校验长度，避免半截文件
            if (Files.size(target) != data.length) {
                throw new IOException("原生库写出长度不一致");
            }
        }
    }
}
