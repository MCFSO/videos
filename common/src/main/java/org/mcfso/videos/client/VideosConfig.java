package org.mcfso.videos.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.minecraft.client.Minecraft;

import org.mcfso.videos.ExampleMod;

/**
 * 客户端配置：{@code <游戏目录>/config/videos-client.json}。
 *
 * <p>只剩视频墙相关的两项：解码宽度上限与音量系数。</p>
 */
public final class VideosConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static VideosConfig instance;

    /** 视频墙解码宽度上限（越大越清晰，也越吃 CPU/内存） */
    public int maxWidth = 960;
    /** 距离衰减后的音量再乘这个系数，0~1 */
    public float volumeScale = 1.0f;
    /** 看着视频墙时，在左上角显示迷你状态条（标题 / 时间 / 进度） */
    public boolean screenHud = true;
    /** 看着视频墙时，在墙面底部画世界空间进度条；F10 预览拖动就拖它 */
    public boolean worldSeekBar = true;

    private transient Path file;

    public static VideosConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    public static Path configPath() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("videos-client.json");
    }

    private static VideosConfig load() {
        Path path = configPath();
        VideosConfig config = new VideosConfig();
        config.file = path;
        if (Files.isRegularFile(path)) {
            try {
                VideosConfig parsed = GSON.fromJson(Files.readString(path), VideosConfig.class);
                if (parsed != null) {
                    parsed.file = path;
                    config = parsed;
                }
            } catch (IOException | RuntimeException e) {
                ExampleMod.LOGGER.warn("videos: 读取配置失败，使用默认值: {}", e.toString());
            }
        } else {
            config.save();
        }
        config.maxWidth = Math.max(64, Math.min(4096, config.maxWidth));
        config.volumeScale = Math.max(0f, Math.min(1f, config.volumeScale));
        return config;
    }

    public void save() {
        try {
            Path path = file != null ? file : configPath();
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(this));
        } catch (IOException e) {
            ExampleMod.LOGGER.warn("videos: 写入配置失败: {}", e.toString());
        }
    }
}
