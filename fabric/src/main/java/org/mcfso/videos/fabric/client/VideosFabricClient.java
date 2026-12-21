package org.mcfso.videos.fabric.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import org.mcfso.videos.client.SelfTest;
import org.mcfso.videos.client.gui.VideoGuiKeys;
import org.mcfso.videos.client.gui.VideoHud;
import org.mcfso.videos.client.ServerWalls;
import org.mcfso.videos.fabric.net.VideosNetworking;
import org.mcfso.videos.client.VideosConfig;
import org.mcfso.videos.client.wall.WallRegistry;
import org.mcfso.videos.natives.NativeLib;

/**
 * Fabric 侧接线：客户端命令 + 视频墙的 tick/清理。
 *
 * <p>世界内的几何体由 mixin（{@code LevelRendererSubmitMixin}）在关卡提交阶段
 * 直接塞进渲染管线，不注册任何方块、也没有全屏 HUD 层。</p>
 */
public final class VideosFabricClient {
    private VideosFabricClient() {
    }

    public static void init() {
        if (!NativeLib.load()) {
            org.mcfso.videos.ExampleMod.LOGGER.warn("videos: 原生 FFmpeg 库未就绪 -> {}", NativeLib.status());
        } else {
            org.mcfso.videos.ExampleMod.LOGGER.info("videos: {}", NativeLib.status());
        }

        // 服务器墙同步：接收器 + 进服请求快照
        VideosNetworking.registerClient();
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            ServerWalls.reset();
            VideosNetworking.requestSnapshot();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ServerWalls.reset());

        // 换世界 / 退出时释放所有视频墙解码器
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> WallRegistry.closeAll());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> WallRegistry.closeAll());

        VideosConfig config = VideosConfig.get();
        org.mcfso.videos.ExampleMod.LOGGER.info("videos: 配置已加载 (maxWidth={}, volumeScale={})",
                config.maxWidth, config.volumeScale);

        ClientCommandRegistrationCallback.EVENT.register(VideosCommand::register);

        // 播放器 GUI：V 打开、F10 预览拖动（都可在按键设置里改）
        KeyMappingHelper.registerKeyMapping(VideoGuiKeys.OPEN_PLAYER);
        KeyMappingHelper.registerKeyMapping(VideoGuiKeys.SCRUB_PREVIEW);

        // 看墙时的 HUD 状态条（MusesPlayer ScreenHud 概念）
        HudElementRegistry.addLast(VideoHud.LAYER_ID, VideoHud::render);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            WallRegistry.tick();
            SelfTest.tick();
            VideoGuiKeys.tick(client);
        });
    }
}
