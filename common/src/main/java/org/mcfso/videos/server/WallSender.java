package org.mcfso.videos.server;

import net.minecraft.server.level.ServerPlayer;

/**
 * 发一条同步包给某个玩家。两个加载器各给一份实现：
 * Fabric 用 {@code ServerPlayNetworking.send}，NeoForge 用 {@code PacketDistributor.sendToPlayer}。
 */
@FunctionalInterface
public interface WallSender {
    void send(ServerPlayer player, byte[] data);
}
