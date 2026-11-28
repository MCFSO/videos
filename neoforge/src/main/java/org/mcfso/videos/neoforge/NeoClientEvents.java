package org.mcfso.videos.neoforge;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.neoforge.client.NeoVideoCommand;

/**
 * 客户端事件（只在物理客户端注册）。
 *
 * <p>用 {@code value = Dist.CLIENT} 让 NeoForge 自己在服务端跳过这个类，
 * 所以这里可以放心引用客户端专属类型。</p>
 */
@EventBusSubscriber(modid = ExampleMod.MOD_ID, value = Dist.CLIENT)
public final class NeoClientEvents {
    private NeoClientEvents() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        NeoClientPayloads.tick();
    }

    @SubscribeEvent
    public static void onClientCommands(RegisterClientCommandsEvent event) {
        NeoVideoCommand.register(event.getDispatcher());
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
