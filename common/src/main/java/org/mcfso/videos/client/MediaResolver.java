package org.mcfso.videos.client;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;

import net.minecraft.client.Minecraft;

/**
 * 把命令/配置里的字符串解析成真实的本地文件：
 * 支持绝对路径、相对 {@code <游戏目录>/videos/} 的路径，以及 http(s) 直链（缓存到 videos/cache）。
 */
public final class MediaResolver {
    private MediaResolver() {
    }

    public static Path videosDir() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("videos");
    }

    public static Path resolve(String arg) throws IOException {
        String value = arg.trim();
        if (value.isEmpty()) {
            throw new IOException("路径为空");
        }
        if (value.startsWith("http://") || value.startsWith("https://")) {
            return download(value);
        }
        Path path = Path.of(value);
        if (!path.isAbsolute()) {
            path = videosDir().resolve(value);
        }
        path = path.normalize();
        if (!Files.isRegularFile(path)) {
            throw new IOException("文件不存在: " + path);
        }
        return path;
    }

    private static Path download(String url) throws IOException {
        try {
            Path cache = videosDir().resolve("cache");
            Files.createDirectories(cache);
            String ext = extension(url);
            String hash = sha1(url).substring(0, 16);
            Path target = cache.resolve(hash + ext);
            if (Files.isRegularFile(target) && Files.size(target) > 1024) {
                return target;
            }
            Path tmp = target.resolveSibling(target.getFileName() + ".part");
            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(20))
                    .build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(10))
                    .header("User-Agent", "videos-mod/1.0")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() / 100 != 2) {
                throw new IOException("下载失败, HTTP " + response.statusCode());
            }
            try (InputStream in = response.body()) {
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            return target;
        } catch (IOException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("下载被中断", e);
        } catch (Exception e) {
            throw new IOException("下载失败: " + e, e);
        }
    }

    private static String extension(String url) {
        String clean = url.split("\\?")[0].toLowerCase(Locale.ROOT);
        int dot = clean.lastIndexOf('.');
        if (dot > 0 && clean.length() - dot <= 6) {
            String ext = clean.substring(dot);
            if (ext.matches("\\.[a-z0-9]{1,5}")) {
                return ext;
            }
        }
        return ".mp4";
    }

    private static String sha1(String text) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        byte[] hash = digest.digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }
}
