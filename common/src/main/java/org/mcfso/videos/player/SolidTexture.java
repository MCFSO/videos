package org.mcfso.videos.player;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;

/**
 * 1×1 纯白纹理：给世界空间的进度条（{@code entityCutout} 的顶点颜色乘以白色）当底图。
 * 只在渲染线程懒创建并注册进 TextureManager，资源重载后自动重建。
 */
public final class SolidTexture extends AbstractTexture {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("videos", "world_ui_white");
    private static SolidTexture instance;

    private SolidTexture() {
        super();
        GpuDevice device = RenderSystem.getDevice();
        this.texture = device.createTexture("videos:world_ui_white",
                GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
        this.sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST);
        this.textureView = device.createTextureView(this.texture);
        NativeImage white = new NativeImage(1, 1, false);
        try {
            white.setPixel(0, 0, 0xFFFFFFFF);
            device.createCommandEncoder().writeToTexture(this.texture, white);
        } finally {
            white.close();
        }
    }

    /** 渲染线程调用：返回当前已注册的实例 */
    public static SolidTexture white() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return null;
        }
        if (instance == null || minecraft.getTextureManager().getTexture(ID) != instance) {
            SolidTexture next = new SolidTexture();
            minecraft.getTextureManager().register(ID, next);
            instance = next;
        }
        return instance;
    }

    public GpuTextureView view() {
        return textureView;
    }

    public GpuSampler sampler() {
        return sampler;
    }
}
