package org.mcfso.videos.fabric.server;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

import org.mcfso.videos.fabric.net.VideosNetworking;
import org.mcfso.videos.server.ServerWallCommands;
import org.mcfso.videos.server.VideoWallServer;

/**
 * Fabric 侧的服务端接线：把 Fabric 事件接到共用逻辑 {@link VideoWallServer} 上。
 */
public final class VideosServer {
    private VideosServer() {
    }

    public static void init() {
        // 负载类型必须在任何 sender/receiver 注册之前登记好
        VideosNetworking.registerCommon();
        VideosNetworking.registerServer();

        ServerLifecycleEvents.SERVER_STARTING.register(server ->
                VideoWallServer.start(server, VideosNetworking::sendToPlayer));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> VideoWallServer.stop());

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                VideoWallServer.onJoin(handler.getPlayer()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                VideoWallServer.onLeave(handler.getPlayer()));

        ServerTickEvents.END_SERVER_TICK.register(VideoWallServer::tick);

        CommandRegistrationCallback.EVENT.register((dispatcher, ctx, selection) ->
                ServerWallCommands.register(dispatcher, ctx));
    }
}
