package org.mcfso.videos.neoforge;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.server.ServerWallCommands;
import org.mcfso.videos.server.VideoWallServer;

/** NeoForge 的服务端 + 客户端事件接线 */
public final class NeoServerEvents {
    private NeoServerEvents() {
    }

    /** 服务端事件（游戏总线） */
    @EventBusSubscriber(modid = ExampleMod.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
    public static final class Server {
        private Server() {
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
        public static void onJoin(PlayerEvent.PlayerLoggedInEvent event) {
            if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
                VideoWallServer.onJoin(player);
            }
        }

        @SubscribeEvent
        public static void onLeave(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
                VideoWallServer.onLeave(player);
            }
        }

        @SubscribeEvent
        public static void onCommands(RegisterCommandsEvent event) {
            ServerWallCommands.register(event.getDispatcher(), event.getBuildContext());
        }
    }

    /** 客户端事件（游戏总线，仅客户端） */
    @EventBusSubscriber(modid = ExampleMod.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
    public static final class Client {
        private Client() {
        }

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            NeoClientPayloads.tick();
        }

        @SubscribeEvent
        public static void onClientCommands(RegisterClientCommandsEvent event) {
            org.mcfso.videos.neoforge.client.NeoVideoCommand.register(event.getDispatcher());
        }

        @SubscribeEvent
        public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
            NeoClientPayloads.onJoin();
        }

        @SubscribeEvent
        public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
            NeoClientPayloads.reset();
        }
    }
}
