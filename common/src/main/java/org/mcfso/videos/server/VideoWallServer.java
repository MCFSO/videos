package org.mcfso.videos.server;

import java.util.List;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.api.VideoWallApi;
import org.mcfso.videos.net.RemoteWall;

/**
 * 服务端逻辑的加载器无关门面：装载定义、接上同步器、挂上对外 API。
 *
 * <p>Fabric 和 NeoForge 各自在自己的事件里调这几个方法即可，
 * 具体逻辑全在 {@link ServerWallStore} / {@link WallSyncService} / {@link ServerWallCommands}。</p>
 */
public final class VideoWallServer {
    private VideoWallServer() {
    }

    /** 服务端启动：读定义、接同步器、注入发送实现、挂 API */
    public static void start(MinecraftServer server, WallSender sender) {
        WallSyncService.setSender(sender);
        ServerWallStore store = ServerWallStore.get();
        store.load(server);
        store.addListener(WallSyncService::onWallsChanged);
        VideoWallApi.setBackend(new ApiBackend());
        ExampleMod.LOGGER.info("videos: 服务端同步就绪（{} 面墙, rev={}）",
                store.walls().size(), store.revision());
    }

    /** 服务端停止：落盘 */
    public static void stop() {
        ServerWallStore.get().save();
    }

    /** 每个服务端 tick */
    public static void tick(MinecraftServer server) {
        WallSyncService.tick(server);
    }

    public static void onJoin(ServerPlayer player) {
        WallSyncService.onJoin(player);
        WallSyncService.onWallsChanged();
    }

    public static void onLeave(ServerPlayer player) {
        WallSyncService.onLeave(player);
    }

    /** 客户端（HELLO/ACK）送来的包 */
    public static void onClientPacket(ServerPlayer player, byte[] data) {
        WallSyncService.handleClientPacket(player, data);
    }

    private static final class ApiBackend implements VideoWallApi.Backend {
        @Override
        public RemoteWall upsert(RemoteWall wall) {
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
        public List<RemoteWall> walls() {
            return ServerWallStore.get().walls();
        }

        @Override
        public long revision() {
            return ServerWallStore.get().revision();
        }
    }
}
