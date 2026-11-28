package org.mcfso.videos.neoforge;

import java.util.List;

import net.neoforged.neoforge.network.PacketDistributor;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;

import org.mcfso.videos.client.ServerWalls;
import org.mcfso.videos.net.SyncPacket;
import org.mcfso.videos.net.WallSyncPayload;

/** NeoForge 侧的发包封装 */
public final class NeoNetworking {
    private NeoNetworking() {
    }

    /** 服务端发给某个玩家（Netty 写入线程安全） */
    public static void sendToPlayer(ServerPlayer player, byte[] data) {
        try {
            PacketDistributor.sendToPlayer(player, new WallSyncPayload(data));
        } catch (Throwable ignored) {
            // 玩家刚好掉线
        }
    }

    /** 客户端连上后报一下自己的 revision（走原版连接，和加载器无关） */
    public static void requestSnapshot() {
        Minecraft minecraft = Minecraft.getInstance();
        var connection = minecraft.getConnection();
        if (connection == null) {
            return;
        }
        List<byte[]> packets = SyncPacket.frame(SyncPacket.TYPE_HELLO, ServerWalls.revision(),
                System.currentTimeMillis(), new byte[0]);
        for (byte[] packet : packets) {
            connection.send(new ServerboundCustomPayloadPacket(new WallSyncPayload(packet)));
        }
    }
}
