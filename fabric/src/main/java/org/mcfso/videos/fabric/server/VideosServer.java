package org.mcfso.videos.fabric.server;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

import org.mcfso.videos.api.VideoWallApi;
import org.mcfso.videos.fabric.net.VideosNetworking;

/**
 * 服务端入口：装载墙定义、注册命令、接上同步器。
 *
 * <p>客户端和服务端都会走 {@code ExampleModFabric#onInitialize}，
 * 所以单人存档里的“集成服务器”也走同一条同步链路。</p>
 */
public final class VideosServer {
    private VideosServer() {
    }

    public static void init() {
        VideosNetworking.registerCommon();
        VideosNetworking.registerServer();

        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            ServerWallStore store = ServerWallStore.get();
            store.load(server);
            store.addListener(WallSyncService::onWallsChanged);
            VideoWallApi.setBackend(new ApiBackend());
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> ServerWallStore.get().save());

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            WallSyncService.onJoin(handler.getPlayer());
            WallSyncService.onWallsChanged();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                WallSyncService.onLeave(handler.getPlayer()));

        ServerTickEvents.END_SERVER_TICK.register(WallSyncService::tick);

        CommandRegistrationCallback.EVENT.register((dispatcher, ctx, selection) ->
                ServerWallCommands.register(dispatcher, ctx));
    }

    /** 把 {@link ServerWallStore} 包成对外 API */
    private static final class ApiBackend implements VideoWallApi.Backend {
        @Override
        public org.mcfso.videos.net.RemoteWall upsert(org.mcfso.videos.net.RemoteWall wall) {
            return ServerWallStore.get().upsert(wall);
        }

        @Override
        public boolean remove(int id) {
            return ServerWallStore.get().remove(id);
        }

        @Override
        public void clear() {
            ServerWallStore.get().clear();
        }

        @Override
        public java.util.List<org.mcfso.videos.net.RemoteWall> walls() {
            return ServerWallStore.get().walls();
        }

        @Override
        public long revision() {
            return ServerWallStore.get().revision();
        }
    }
}
