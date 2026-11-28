package org.mcfso.videos.client;

import java.nio.file.Path;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.api.VideoWallApi;
import org.mcfso.videos.client.wall.WallRegistry;
import org.mcfso.videos.net.RemoteWall;
import org.mcfso.videos.client.wall.WallSpec;

/**
 * 开发用自检：{@code -Dvideos.selftest.screen=<媒体>} 时，在玩家面前垒一面普通方块墙，
 * 用和 {@code /videos create} 同一套模型把视频贴上去，再用 {@code size} 改大，最后自动截图。
 */
public final class SelfTest {
    private static final String WALL_MEDIA = System.getProperty("videos.selftest.screen");
    private static final boolean ENABLED = WALL_MEDIA != null;

    private static int ticks;
    private static BlockPos wallAnchor;
    private static Direction wallFace;
    private static final String WALL_NAME = "selftest";
    private static boolean shot;

    private SelfTest() {
    }

    public static void tick() {
        if (!ENABLED) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        ticks++;
        switch (ticks) {
            case 60 -> buildWall(mc, 2, 2);
            case 100 -> createWall(mc, 5, 3);
            case 160 -> {
                // 方块加好之后直接改尺寸（服务端权威定义，走增量同步）
                buildWall(mc, 3, 3);
                resizeWall(mc, 7, 4);
            }
            case 260 -> {
                log("live walls=%d specs=%d remote=%d rev=%d", WallRegistry.liveCount(),
                        WallRegistry.specs().size(), ServerWalls.count(), ServerWalls.revision());
                if (!shot) {
                    shot = true;
                    Screenshot.grab(mc, false);
                    log("已自动截图到 screenshots/");
                }
            }
            default -> {
                // 其它 tick 不做处理
            }
        }
    }

    /** 在玩家面前垒一面普通方块墙（服务端执行，客户端才能收到真实方块） */
    private static void buildWall(Minecraft mc, int halfWidth, int height) {
        IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) {
            log("单人服务器未就绪，跳过视频墙自检");
            return;
        }
        Direction facing = mc.player.getDirection();
        Direction side = facing.getClockWise();
        BlockPos base = mc.player.blockPosition().relative(facing, 7);
        wallAnchor = base.offset(side.getStepX() * -halfWidth, 0, side.getStepZ() * -halfWidth);
        wallFace = facing.getOpposite();
        server.execute(() -> {
            var level = server.overworld();
            for (int step = 1; step <= 5; step++) {
                for (int dy = 0; dy <= 2; dy++) {
                    BlockPos clear = mc.player.blockPosition().relative(facing, step).above(dy);
                    if (!level.getBlockState(clear).isAir()) {
                        level.setBlockAndUpdate(clear, Blocks.AIR.defaultBlockState());
                    }
                }
            }
            for (int dx = 0; dx <= halfWidth * 2; dx++) {
                for (int dy = 0; dy <= height; dy++) {
                    BlockPos pos = wallAnchor.offset(side.getStepX() * dx, dy, side.getStepZ() * dx);
                    level.setBlockAndUpdate(pos, Blocks.STONE_BRICKS.defaultBlockState());
                }
            }
        });
        log("built wall from anchor %s size %dx%d face=%s", wallAnchor.toShortString(),
                halfWidth * 2 + 1, height + 1, wallFace);
    }

    /** 走服务端权威定义（等价于 /videosrv create），会触发网络同步 */
    private static void createWall(Minecraft mc, int width, int height) {
        IntegratedServer server = mc.getSingleplayerServer();
        if (wallAnchor == null || server == null) {
            return;
        }
        try {
            Path media = MediaResolver.resolve(WALL_MEDIA);
            String dimension = mc.level.dimension().identifier().toString();
            BlockPos anchor = wallAnchor;
            Direction face = wallFace;
            server.execute(() -> {
                if (!VideoWallApi.isAvailable()) {
                    log("服务端 API 还没就绪（SERVER_STARTING 之前？）");
                    return;
                }
                RemoteWall wall = VideoWallApi.upsert(WALL_NAME, dimension, anchor, face,
                        width, height, media.toString());
                log("server upsert #%d '%s' %dx%d rev=%d", wall.id(), WALL_NAME, width, height,
                        VideoWallApi.revision());
            });
            aimAtCenter(mc, anchor, face, width, height);
        } catch (Throwable t) {
            log("create 失败: %s", t.toString());
        }
    }

    /** 服务端改尺寸：触发一次 DELTA 同步 */
    private static void resizeWall(Minecraft mc, int width, int height) {
        IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) {
            return;
        }
        server.execute(() -> {
            RemoteWall wall = VideoWallApi.walls().stream()
                    .filter(w -> w.name().equals(WALL_NAME))
                    .findFirst().orElse(null);
            if (wall == null) {
                log("服务端没有叫 %s 的墙", WALL_NAME);
                return;
            }
            VideoWallApi.update(wall.withSize(width, height));
            log("server resize '%s' -> %dx%d rev=%d", WALL_NAME, width, height, VideoWallApi.revision());
        });
        aimAtCenter(mc, wallAnchor, wallFace, width, height);
    }

    private static String describe(WallSpec spec) {
        return spec == null ? "-" : spec.name() + " " + spec.width() + "x" + spec.height()
                + " anchor=" + spec.anchor().toShortString() + " face=" + spec.face();
    }

    private static void aimAtCenter(Minecraft mc, BlockPos anchor, Direction face, int width, int height) {
        WallSpec spec = new WallSpec(WALL_NAME, mc.level.dimension(), anchor, face, width, height, "", true);
        Vec3 center = new Vec3(
                (spec.min().getX() + spec.max().getX() + 1) / 2.0,
                (spec.min().getY() + spec.max().getY() + 1) / 2.0,
                (spec.min().getZ() + spec.max().getZ() + 1) / 2.0);
        Vec3 eye = mc.player.getEyePosition();
        Vec3 delta = center.subtract(eye);
        double horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float yaw = (float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0 + 12.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(delta.y, horizontal)) - 6.0);
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
        mc.player.setYHeadRot(yaw);
        log("aim yaw=%.1f pitch=%.1f", yaw, pitch);
    }

    private static void log(String pattern, Object... args) {
        ExampleMod.LOGGER.info("videos[selftest] " + String.format(Locale.ROOT, pattern, args));
    }
}
