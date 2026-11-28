package org.mcfso.videos.fabric.net;

import java.util.List;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.server.level.ServerPlayer;

import org.mcfso.videos.client.ServerWalls;
import org.mcfso.videos.server.VideoWallServer;
import org.mcfso.videos.net.SyncPacket;
import org.mcfso.videos.net.WallSyncPayload;

/**
 * 通道注册与收发。走 MC 自己的 Netty 管线（原版 CustomPayload），
 * 额外再套一层 varint + 字符串表 + Deflate，所以单个包非常小。
 */
public final class VideosNetworking {
    private VideosNetworking() {
    }

    /** 两端都要注册（客户端要能解 S2C，服务端要能解 C2S） */
    public static void registerCommon() {
        PayloadTypeRegistry.clientboundPlay().register(WallSyncPayload.TYPE, WallSyncPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(WallSyncPayload.TYPE, WallSyncPayload.CODEC);
    }

    public static void registerClient() {
        ClientPlayNetworking.registerGlobalReceiver(WallSyncPayload.TYPE, (payload, context) ->
                context.client().execute(() -> ServerWalls.handle(payload.data())));
    }

    public static void registerServer() {
        ServerPlayNetworking.registerGlobalReceiver(WallSyncPayload.TYPE, (payload, context) ->
                context.server().execute(() -> VideoWallServer.onClientPacket(context.player(), payload.data())));
    }

    /** 客户端连上服务器后主动报一下自己的 revision，服务端据此决定发快照还是增量 */
    public static void requestSnapshot() {
        if (!ClientPlayNetworking.canSend(WallSyncPayload.TYPE)) {
            return;
        }
        List<byte[]> packets = SyncPacket.frame(SyncPacket.TYPE_HELLO, ServerWalls.revision(),
                System.currentTimeMillis(), new byte[0]);
        for (byte[] packet : packets) {
            ClientPlayNetworking.send(new WallSyncPayload(packet));
        }
    }

    /** 服务端发给某个玩家（Netty 写入线程安全，可以从压缩线程直接调） */
    public static void sendToPlayer(ServerPlayer player, byte[] data) {
        try {
            if (ServerPlayNetworking.canSend(player, WallSyncPayload.TYPE)) {
                ServerPlayNetworking.send(player, new WallSyncPayload(data));
            }
        } catch (Throwable ignored) {
            // 玩家刚好掉线
        }
    }
}
