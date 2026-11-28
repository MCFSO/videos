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
 * 原生库加载器：按当前平台从 jar 里挑对应的裁剪版 FFmpeg，
 * 释放到 {@code <游戏目录>/videos-natives/<BUILD_TAG>/} 再 System.load。
 *
 * <p>jar 里的布局（CI 的 matrix 各个平台各编一份）：</p>
 * <pre>
 * natives/windows-x64/videos_ffmpeg.dll
 * natives/linux-x64/libvideos_ffmpeg.so
 * natives/linux-arm64/libvideos_ffmpeg.so
 * natives/macos-x64/libvideos_ffmpeg.dylib
 * natives/macos-arm64/libvideos_ffmpeg.dylib
 * </pre>
 */
public final class NativeLib {
    private static final String LIB_NAME = "videos_ffmpeg";
    /** 改了 native 代码就改这个版本号，保证旧库被覆盖 */
    private static final String BUILD_TAG = "26.3-1";

    /** 当前平台，例如 {@code windows-x64}、{@code macos-arm64} */
    private static final String PLATFORM = detectPlatform();
    private static final String EXTENSION = detectExtension(PLATFORM);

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

    public static String platform() {
        return PLATFORM;
    }

    /** 幂等加载 */
    public static synchronized boolean load() {
        if (loaded) {
            return true;
        }
        if (PLATFORM == null || EXTENSION == null) {
            String os = System.getProperty("os.name", "?");
            String arch = System.getProperty("os.arch", "?");
            status = "当前平台没有内置的精简 FFmpeg 原生库 (" + os + "/" + arch + ")";
            return false;
        }
        String fileName = (PLATFORM.startsWith("windows") ? LIB_NAME : "lib" + LIB_NAME) + EXTENSION;
        String resource = "/natives/" + PLATFORM + "/" + fileName;
        try {
            Path dir = Minecraft.getInstance().gameDirectory.toPath()
                    .resolve("videos-natives").resolve(BUILD_TAG);
            Files.createDirectories(dir);
            Path target = dir.resolve(fileName);
            extract(resource, target);
            System.load(target.toAbsolutePath().toString());
            loaded = true;
            status = FfmpegNative.version0();
        } catch (Throwable t) {
            failure = t;
            status = "加载失败 (" + PLATFORM + "): " + t;
        }
        return loaded;
    }

    private static String detectPlatform() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String name;
        if (os.contains("win")) {
            name = "windows";
        } else if (os.contains("mac") || os.contains("darwin")) {
            name = "macos";
        } else if (os.contains("linux")) {
            name = "linux";
        } else {
            return null;
        }
        String bits = switch (arch) {
            case "x86_64", "amd64", "x64" -> "x64";
            case "aarch64", "arm64" -> "arm64";
            default -> null;
        };
        return bits == null ? null : name + "-" + bits;
    }

    private static String detectExtension(String platform) {
        if (platform == null) {
            return null;
        }
        if (platform.startsWith("windows")) {
            return ".dll";
        }
        return platform.startsWith("macos") ? ".dylib" : ".so";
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
            if (Files.size(target) != data.length) {
                throw new IOException("原生库写出长度不一致");
            }
        }
    }
}
