package org.mcfso.videos.neoforge;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.client.gui.VideoHud;

/** 注册「看着视频墙时的 HUD 状态条」图层（对应 Fabric 的 HudElementRegistry） */
@EventBusSubscriber(modid = ExampleMod.MOD_ID)
public final class NeoHudLayers {
    private NeoHudLayers() {
    }

    @SubscribeEvent
    public static void onRegister(RegisterGuiLayersEvent event) {
        event.registerAboveAll(VideoHud.LAYER_ID, VideoHud::render);
    }
}
