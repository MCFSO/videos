package org.mcfso.videos.client.wall;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 把视频墙提交给 26.3 的“抽取 → 提交”渲染管线。
 *
 * <p>调用点在 {@code LevelRenderer#submitFeatures} 末尾（见 {@code LevelRendererSubmitMixin}）。
 * 画面是**逐格**贴上去的：只有真的有完整方块的格子才生成四边形，
 * 所以挖掉方块画面就缺一块，补上方块自动补回来。</p>
 */
public final class WallRenderer {
    /** 往墙面外推 2mm，避开方块自身表面 */
    private static final float OFFSET = 0.002f;
    private static final double MAX_RENDER_DISTANCE = 160.0;

    private static final boolean DEBUG = System.getProperty("videos.wall.debug") != null;
    private static long lastDebugLog;

    private WallRenderer() {
    }

    public static void submit(LevelRenderState state, SubmitNodeCollector collector) {
        List<WallEntry> walls = WallRegistry.active();
        if (walls.isEmpty() || state.cameraRenderState == null) {
            return;
        }
        Vec3 camera = state.cameraRenderState.pos;
        Frustum frustum = state.cameraRenderState.cullFrustum;

        PoseStack poseStack = new PoseStack();
        poseStack.translate(-camera.x, -camera.y, -camera.z);

        long now = System.currentTimeMillis();
        boolean debug = DEBUG && now - lastDebugLog > 2000L;
        if (debug) {
            lastDebugLog = now;
        }
        int drawn = 0;
        int culled = 0;
        int cells = 0;
        Identifier debugId = null;
        for (WallEntry entry : walls) {
            WallSpec spec = entry.spec();
            if (entry.present() <= 0) {
                culled++;
                continue;
            }
            AABB bounds = bounds(spec);
            if (bounds.getCenter().distanceTo(camera) > MAX_RENDER_DISTANCE) {
                culled++;
                continue;
            }
            if (frustum != null && !frustum.isVisible(bounds)) {
                culled++;
                continue;
            }
            drawn++;
            entry.upload();
            debugId = entry.texture().id();

            RenderType renderType = renderType(entry.texture().id());
            float[] quad = new float[4 * 5];
            int emitted = entry.present();
            cells += emitted;
            collector.submitCustomGeometry(poseStack, renderType, (pose, buffer) -> {
                emitCells(entry, pose, buffer, quad);
            });
        }
        if (debug) {
            org.mcfso.videos.ExampleMod.LOGGER.info(
                    "videos[wall] drawn={} culled={} cells={} cam={} id={} type={}",
                    drawn, culled, cells, camera, debugId, typeName());
        }
    }

    /** 遍历掩码，把有方块的格子画出来 */
    private static void emitCells(WallEntry entry, PoseStack.Pose pose, VertexConsumer buffer, float[] quad) {
        WallSpec spec = entry.spec();
        boolean[] mask = entry.mask();
        int width = spec.width();
        int height = spec.height();
        float nx = spec.face().getStepX();
        float ny = spec.face().getStepY();
        float nz = spec.face().getStepZ();
        for (int j = 0; j < height; j++) {
            for (int i = 0; i < width; i++) {
                if (!mask[j * width + i]) {
                    continue;
                }
                float u0 = i / (float) width;
                float u1 = (i + 1) / (float) width;
                // 画面 v=0 在上方，而 j 是从墙底往上数的
                float v0 = 1.0f - (j + 1) / (float) height;
                float v1 = 1.0f - j / (float) height;
                BlockPos pos = WallRegistry.cellPos(spec, i, j);
                fillCellQuad(quad, spec, pos, u0, u1, v0, v1);
                for (int k = 0; k < 4; k++) {
                    int base = k * 5;
                    buffer.addVertex(pose, quad[base], quad[base + 1], quad[base + 2])
                            .setColor(0xFFFFFFFF)
                            .setUv(quad[base + 3], quad[base + 4])
                            .setOverlay(OverlayTexture.NO_OVERLAY)
                            .setLight(LightCoordsUtil.FULL_BRIGHT)
                            .setNormal(pose, nx, ny, nz);
                }
            }
        }
    }

    /**
     * 单个方块面的 4 个顶点（世界坐标 + uv），
     * 顺序是“从墙外看逆时针”，和 u/v 的左上→右下一致。
     */
    private static void fillCellQuad(float[] out, WallSpec spec, BlockPos pos,
                                     float u0, float u1, float v0, float v1) {
        float x0 = pos.getX();
        float x1 = x0 + 1.0f;
        float y0 = pos.getY();
        float y1 = y0 + 1.0f;
        float z0 = pos.getZ();
        float z1 = z0 + 1.0f;
        switch (spec.face()) {
            case SOUTH -> {
                float z = (float) spec.planeCoordinate() + OFFSET;
                put(out, 0, x0, y1, z, u0, v0);
                put(out, 1, x0, y0, z, u0, v1);
                put(out, 2, x1, y0, z, u1, v1);
                put(out, 3, x1, y1, z, u1, v0);
            }
            case NORTH -> {
                float z = (float) spec.planeCoordinate() - OFFSET;
                put(out, 0, x1, y1, z, u0, v0);
                put(out, 1, x1, y0, z, u0, v1);
                put(out, 2, x0, y0, z, u1, v1);
                put(out, 3, x0, y1, z, u1, v0);
            }
            case EAST -> {
                float x = (float) spec.planeCoordinate() + OFFSET;
                put(out, 0, x, y1, z1, u0, v0);
                put(out, 1, x, y0, z1, u0, v1);
                put(out, 2, x, y0, z0, u1, v1);
                put(out, 3, x, y1, z0, u1, v0);
            }
            case WEST -> {
                float x = (float) spec.planeCoordinate() - OFFSET;
                put(out, 0, x, y1, z0, u0, v0);
                put(out, 1, x, y0, z0, u0, v1);
                put(out, 2, x, y0, z1, u1, v1);
                put(out, 3, x, y1, z1, u1, v0);
            }
            case UP -> {
                float y = (float) spec.planeCoordinate() + OFFSET;
                put(out, 0, x0, y, z0, u0, v0);
                put(out, 1, x0, y, z1, u0, v1);
                put(out, 2, x1, y, z1, u1, v1);
                put(out, 3, x1, y, z0, u1, v0);
            }
            case DOWN -> {
                float y = (float) spec.planeCoordinate() - OFFSET;
                put(out, 0, x0, y, z1, u0, v0);
                put(out, 1, x0, y, z0, u0, v1);
                put(out, 2, x1, y, z0, u1, v1);
                put(out, 3, x1, y, z1, u1, v0);
            }
        }
    }

    private static void put(float[] out, int index, float x, float y, float z, float u, float v) {
        int base = index * 5;
        out[base] = x;
        out[base + 1] = y;
        out[base + 2] = z;
        out[base + 3] = u;
        out[base + 4] = v;
    }

    private static String typeName() {
        return System.getProperty("videos.wall.type", "cutout");
    }

    private static RenderType renderType(Identifier id) {
        return switch (typeName()) {
            case "translucent" -> RenderTypes.entityTranslucent(id);
            case "solid" -> RenderTypes.entitySolid(id);
            default -> RenderTypes.entityCutout(id);
        };
    }

    private static AABB bounds(WallSpec spec) {
        BlockPos min = spec.min();
        BlockPos max = spec.max();
        return new AABB(min.getX() - 0.05, min.getY() - 0.05, min.getZ() - 0.05,
                max.getX() + 1.05, max.getY() + 1.05, max.getZ() + 1.05);
    }
}
