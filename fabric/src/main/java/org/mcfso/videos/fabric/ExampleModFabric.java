package org.mcfso.videos.fabric;

import net.fabricmc.api.ModInitializer;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.fabric.server.VideosServer;

public final class ExampleModFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        ExampleMod.init();
        // 两端都会跑：单人存档里的“集成服务器”也走同一条同步链路
        VideosServer.init();
    }
}
