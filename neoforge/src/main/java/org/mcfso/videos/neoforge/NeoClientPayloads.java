package org.mcfso.videos.neoforge;

import org.mcfso.videos.client.SelfTest;
import org.mcfso.videos.client.gui.VideoGuiKeys;
import org.mcfso.videos.client.ServerWalls;
import org.mcfso.videos.client.VideosConfig;
import org.mcfso.videos.client.wall.WallRegistry;
import org.mcfso.videos.natives.NativeLib;

import net.minecraft.client.Minecraft;

/**
 * 客户端专用逻辑（只在 {@code Dist.CLIENT} 下加载，服务端不会碰这个类）。
 */
public final class NeoClientPayloads {
    private static boolean initialised;

    private NeoClientPayloads() {
    }

    /** 客户端 tick：加载原生库、驱动视频墙 */
    public static void tick() {
        if (!initialised) {
            initialised = true;
            if (!NativeLib.load()) {
                org.mcfso.videos.ExampleMod.LOGGER.warn("videos: 原生 FFmpeg 库未就绪 -> {}", NativeLib.status());
            } else {
                org.mcfso.videos.ExampleMod.LOGGER.info("videos: {}", NativeLib.status());
            }
            VideosConfig config = VideosConfig.get();
            org.mcfso.videos.ExampleMod.LOGGER.info("videos: 配置已加载 (maxWidth={}, volumeScale={})",
                    config.maxWidth, config.volumeScale);
        }
        WallRegistry.tick();
        SelfTest.tick();
        VideoGuiKeys.tick(Minecraft.getInstance());
    }

    /** 收到服务端同步包 */
    public static void handle(byte[] data) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.isSameThread()) {
            ServerWalls.handle(data);
        } else {
            minecraft.execute(() -> ServerWalls.handle(data));
        }
    }

    public static void onJoin() {
        ServerWalls.reset();
        NeoNetworking.requestSnapshot();
    }

    public static void reset() {
        ServerWalls.reset();
        WallRegistry.closeAll();
    }
}
