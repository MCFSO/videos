package org.mcfso.videos.neoforge;

import net.neoforged.fml.common.Mod;

import org.mcfso.videos.ExampleMod;

/**
 * NeoForge 入口。
 *
 * <p>客户端/服务端的具体接线在 {@link NeoPayloads}、{@link NeoServerEvents}、
 * {@link NeoClientEvents} 里，逻辑本体都在 {@code common}。</p>
 */
@Mod(ExampleMod.MOD_ID)
public final class VideosNeoForge {
    public VideosNeoForge() {
        ExampleMod.init();
    }
}
