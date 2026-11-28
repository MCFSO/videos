package org.mcfso.videos.neoforge;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import net.minecraft.server.level.ServerPlayer;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.net.WallSyncPayload;
import org.mcfso.videos.server.VideoWallServer;

/** 同步包的注册与两个方向的接收（NeoForge 版） */
@EventBusSubscriber(modid = ExampleMod.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class NeoPayloads {
    private NeoPayloads() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(WallSyncPayload.TYPE, WallSyncPayload.CODEC, NeoPayloads::onClientBound);
        registrar.playToServer(WallSyncPayload.TYPE, WallSyncPayload.CODEC, NeoPayloads::onServerBound);
    }

    /** 服务端 → 客户端：交给客户端缓存/渲染（只在客户端跑） */
    private static void onClientBound(WallSyncPayload payload, IPayloadContext context) {
        if (!FMLEnvironment.dist.isClient()) {
            return;
        }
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
