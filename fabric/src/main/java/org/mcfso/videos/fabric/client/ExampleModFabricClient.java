package org.mcfso.videos.fabric.client;

import net.fabricmc.api.ClientModInitializer;

public final class ExampleModFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        VideosFabricClient.init();
    }
}
