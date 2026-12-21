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

import org.mcfso.videos.client.VideosConfig;
import org.mcfso.videos.client.gui.M3;
import org.mcfso.videos.client.gui.VideoHud;
import org.mcfso.videos.player.SolidTexture;
import org.mcfso.videos.player.VideoPlayer;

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
        submitProgressBars(poseStack, collector, walls);
    }

    /**
     * 世界空间进度条（MusesPlayer 的 world bar 概念）：贴在墙的底边、沿视频底缘铺开，
     * 直接画在方块面上，不打开 GUI 也看得见。
     * 准星对着的墙、或 V 打开的控制条正在控制的那面墙会显示。
     */
    private static void submitProgressBars(PoseStack poseStack, SubmitNodeCollector collector, List<WallEntry> walls) {
        if (!VideosConfig.get().worldSeekBar) {
            return;
        }
        String control = VideoHud.controlKey();
        String looking = VideoHud.lookingKey();
        boolean any = false;
        for (WallEntry entry : walls) {
            String key = entry.spec().name();
            if ((key.equals(control) || key.equals(looking)) && entry.present() > 0
                    && entry.player().durationMicros() > 0L) {
                any = true;
                break;
            }
        }
        if (!any) {
            return;
        }
        if (SolidTexture.white() == null) {
            return;
        }
        RenderType barType = RenderTypes.entityCutout(SolidTexture.ID);
        boolean scrub = VideoHud.scrubPreview();
        for (WallEntry entry : walls) {
            WallSpec spec = entry.spec();
            String key = spec.name();
            if ((!key.equals(control) && !key.equals(looking)) || entry.present() <= 0) {
                continue;
            }
            VideoPlayer player = entry.player();
            long duration = player.durationMicros();
            if (duration <= 0L) {
                continue;
            }
            float ratio = Math.max(0f, Math.min(1f, (float) ((double) player.positionMicros() / duration)));
            collector.submitCustomGeometry(poseStack, barType, (pose, buffer) ->
                    emitProgressBar(pose, buffer, spec, ratio, scrub));
        }
    }

    /** 进度条几何：底边轨道 + 进度填充 + 竖把手（都是贴合墙面的四边形） */
    private static void emitProgressBar(PoseStack.Pose pose, VertexConsumer buffer, WallSpec spec,
                                        float ratio, boolean scrub) {
        float[] base = bottomLeft(spec);
        float nx = spec.face().getStepX();
        float ny = spec.face().getStepY();
        float nz = spec.face().getStepZ();
        float rx = spec.right().getX();
        float ry = spec.right().getY();
        float rz = spec.right().getZ();
        float ux = spec.up().getX();
        float uy = spec.up().getY();
        float uz = spec.up().getZ();

        double outset = 0.008;
        double margin = 0.14;
        double bottomInset = 0.11;
        double length = Math.max(0.2, spec.width() - margin * 2);
        double thickness = Math.max(0.055, Math.min(0.10, spec.height() * 0.016));

        float sx = (float) (base[0] + nx * outset + rx * margin + ux * bottomInset);
        float sy = (float) (base[1] + ny * outset + ry * margin + uy * bottomInset);
        float sz = (float) (base[2] + nz * outset + rz * margin + uz * bottomInset);

        int trackColor = M3.SECONDARY_CONTAINER;
        int fillColor = scrub ? M3.TERTIARY : M3.PRIMARY;
        int knobColor = scrub ? M3.ON_TERTIARY_CONTAINER : M3.ON_PRIMARY_CONTAINER;

        barQuad(pose, buffer, sx, sy, sz, rx, ry, rz, ux, uy, uz,
                length, thickness, nx, ny, nz, trackColor);
        if (ratio > 0f) {
            barQuad(pose, buffer, sx, sy, sz, rx, ry, rz, ux, uy, uz,
                    length * ratio, thickness, nx, ny, nz, fillColor);
        }
        double knobHalf = 0.05;
        double extra = thickness * 0.5;
        float kx = (float) (sx + rx * (length * ratio - knobHalf) - ux * extra);
        float ky = (float) (sy + ry * (length * ratio - knobHalf) - uy * extra);
        float kz = (float) (sz + rz * (length * ratio - knobHalf) - uz * extra);
        barQuad(pose, buffer, kx, ky, kz, rx, ry, rz, ux, uy, uz,
                knobHalf * 2, thickness + extra * 2, nx, ny, nz, knobColor);
    }

    /** 在 right×up 平面上画一个四边形（BL→BR→TR→TL，从墙外看是正面） */
    private static void barQuad(PoseStack.Pose pose, VertexConsumer buffer,
                                float ox, float oy, float oz,
                                float rx, float ry, float rz,
                                float ux, float uy, float uz,
                                double length, double thickness,
                                float nx, float ny, float nz, int color) {
        float brx = (float) (ox + rx * length);
        float bry = (float) (oy + ry * length);
        float brz = (float) (oz + rz * length);
        float trx = (float) (brx + ux * thickness);
        float tryy = (float) (bry + uy * thickness);
        float trz = (float) (brz + uz * thickness);
        float tlx = (float) (ox + ux * thickness);
        float tly = (float) (oy + uy * thickness);
        float tlz = (float) (oz + uz * thickness);
        barVertex(pose, buffer, ox, oy, oz, nx, ny, nz, color);
        barVertex(pose, buffer, brx, bry, brz, nx, ny, nz, color);
        barVertex(pose, buffer, trx, tryy, trz, nx, ny, nz, color);
        barVertex(pose, buffer, tlx, tly, tlz, nx, ny, nz, color);
    }

    private static void barVertex(PoseStack.Pose pose, VertexConsumer buffer, float x, float y, float z,
                                  float nx, float ny, float nz, int color) {
        buffer.addVertex(pose, x, y, z)
                .setColor(color)
                .setUv(0f, 0f)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightCoordsUtil.FULL_BRIGHT)
                .setNormal(pose, nx, ny, nz);
    }

    /** 墙体底边最左端（u=0, v=1 的角，和格子四边形的 P1 一致） */
    private static float[] bottomLeft(WallSpec spec) {
        BlockPos a = spec.anchor();
        float x = a.getX(), y = a.getY(), z = a.getZ();
        return switch (spec.face()) {
            case SOUTH -> new float[]{x, y, z + 1};
            case NORTH -> new float[]{x + 1, y, z};
            case EAST -> new float[]{x + 1, y, z + 1};
            case WEST -> new float[]{x, y, z};
            case UP -> new float[]{x, y + 1, z + 1};
            case DOWN -> new float[]{x, y, z};
        };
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
