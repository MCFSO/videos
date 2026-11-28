package org.mcfso.videos.neoforge;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import net.minecraft.server.level.ServerPlayer;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.net.WallSyncPayload;
import org.mcfso.videos.server.VideoWallServer;

/**
 * 同步包注册与两个方向的接收。
 *
 * <p>{@code RegisterPayloadHandlersEvent} 是 mod 总线事件，NeoForge 会按事件类型自动挑总线，
 * 所以这里不用（也没有）{@code bus = ...} 参数。</p>
 */
@EventBusSubscriber(modid = ExampleMod.MOD_ID)
public final class NeoPayloads {
    private NeoPayloads() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(WallSyncPayload.TYPE, WallSyncPayload.CODEC, NeoPayloads::onClientBound);
        registrar.playToServer(WallSyncPayload.TYPE, WallSyncPayload.CODEC, NeoPayloads::onServerBound);
    }

    /** 服务端 → 客户端：交给客户端缓存/渲染（这个回调只会在客户端触发） */
    private static void onClientBound(WallSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> NeoClientPayloads.handle(payload.data()));
    }

    /** 客户端 → 服务端：HELLO / ACK */
    private static void onServerBound(WallSyncPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        context.enqueueWork(() -> VideoWallServer.onClientPacket(player, payload.data()));
    }
}
