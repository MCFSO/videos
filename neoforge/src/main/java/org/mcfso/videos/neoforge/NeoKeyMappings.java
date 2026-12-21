package org.mcfso.videos.neoforge;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.client.gui.VideoGuiKeys;

/** 注册播放器 GUI 的两个按键（V 打开、F10 预览拖动） */
@EventBusSubscriber(modid = ExampleMod.MOD_ID)
public final class NeoKeyMappings {
    private NeoKeyMappings() {
    }

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        event.register(VideoGuiKeys.OPEN_PLAYER);
        event.register(VideoGuiKeys.SCRUB_PREVIEW);
    }
}
