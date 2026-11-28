package org.mcfso.videos.neoforge;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import net.minecraft.server.level.ServerPlayer;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.server.ServerWallCommands;
import org.mcfso.videos.server.VideoWallServer;

/** 服务端事件（游戏总线）：两端都会加载，事件只在逻辑服务端触发 */
@EventBusSubscriber(modid = ExampleMod.MOD_ID)
public final class NeoServerEvents {
    private NeoServerEvents() {
    }

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        VideoWallServer.start(event.getServer(), NeoNetworking::sendToPlayer);
    }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent event) {
        VideoWallServer.stop();
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        VideoWallServer.tick(event.getServer());
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            VideoWallServer.onJoin(player);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            VideoWallServer.onLeave(player);
        }
    }

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        ServerWallCommands.register(event.getDispatcher(), event.getBuildContext());
    }
}
