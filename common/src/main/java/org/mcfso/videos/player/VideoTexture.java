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
 * 一块由解码帧驱动的 GPU 纹理。
 *
 * <p>26.3 的渲染后端是 renderpearl（GpuDevice / CommandEncoder），所以：
 * <ul>
 *   <li>界面层：直接拿 {@link #view()} + {@link #sampler()} 走
 *       {@code GuiGraphicsExtractor.blit(GpuTextureView, GpuSampler, …)}；</li>
 *   <li>世界层：{@code RenderType} 只能按 {@link Identifier} 取纹理，所以同时把
 *       自己注册进 {@code TextureManager}，方块那边用
 *       {@code RenderTypes.entityTranslucent(id())} 就能采样到它。</li>
 * </ul>
 */
public final class VideoTexture extends AbstractTexture {
    private final Identifier id;
    private final int width;
    private final int height;

    public VideoTexture(Identifier id, String label, int width, int height) {
        super();
        this.id = id;
        this.width = width;
        this.height = height;
        GpuDevice device = RenderSystem.getDevice();
        this.texture = device.createTexture(label,
                GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM, width, height, 1, 1);
        this.sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
        this.textureView = device.createTextureView(this.texture);
        register();
    }

    public Identifier id() {
        return id;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public GpuTextureView view() {
        return textureView;
    }

    public GpuSampler sampler() {
        return sampler;
    }

    /** 资源重载会重建 TextureManager 的内容，这里补一次注册 */
    public void ensureRegistered() {
        TextureAccess.ensure(id, this);
    }

    private void register() {
        TextureAccess.ensure(id, this);
    }

    /** 必须在渲染线程调用 */
    public void upload(NativeImage image) {
        if (texture == null) {
            return;
        }
        RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, image);
    }

    @Override
    public void close() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.getTextureManager().release(id);
        }
        super.close();
    }

    /** 把 TextureManager 的小工具单独放一层，方便容错 */
    private static final class TextureAccess {
        private TextureAccess() {
        }

        static void ensure(Identifier id, AbstractTexture texture) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft == null) {
                return;
            }
            if (minecraft.getTextureManager().getTexture(id) != texture) {
                minecraft.getTextureManager().register(id, texture);
            }
        }
    }
}
