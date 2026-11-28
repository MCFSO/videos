package org.mcfso.videos.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;

import org.mcfso.videos.client.wall.WallRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在 26.3 的关卡几何体提交阶段末尾插一刀，把“视频墙”的四边形塞进同一批
 * {@code SubmitNodeCollector}。
 *
 * <p>{@code LevelRenderer#submitFeatures} 是每帧把实体/方块实体/粒子等写进
 * {@code SubmitNodeStorage} 的地方，参数里正好有渲染状态和收集器。</p>
 */
@Mixin(LevelRenderer.class)
public class LevelRendererSubmitMixin {
    @Inject(method = "submitFeatures", at = @At("TAIL"))
    private void videos$submitWalls(LevelRenderState levelRenderState, SubmitNodeCollector collector,
                                    boolean renderOutline, CallbackInfo ci) {
        WallRenderer.submit(levelRenderState, collector);
    }
}
