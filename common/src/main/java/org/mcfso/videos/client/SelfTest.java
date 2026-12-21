package org.mcfso.videos.client;

import java.nio.file.Path;
import java.util.Locale;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.api.VideoWallApi;
import org.mcfso.videos.client.gui.VideoPlayerScreen;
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
    private static final boolean GUI_TEST = System.getProperty("videos.selftest.gui") != null;
    /** 本地墙（客户端的 /videos create 路径）而不是服务器墙 */
    private static final boolean LOCAL_WALL = System.getProperty("videos.selftest.local") != null;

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
        if (GUI_TEST) {
            guiTest(mc);
        }
        switch (ticks) {
            case 60 -> buildWall(mc, 2, 2);
            case 100 -> {
                if (LOCAL_WALL) {
                    createLocalWall(mc, 5, 3);
                } else {
                    createWall(mc, 5, 3);
                }
            }
            case 160 -> {
                buildWall(mc, 3, 3);
                if (LOCAL_WALL) {
                    resizeLocalWall(mc, 7, 4);
                } else {
                    // 方块加好之后直接改尺寸（服务端权威定义，走增量同步）
                    resizeWall(mc, 7, 4);
                }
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

    /**
     * 播放器 GUI 自动走查（-Pguitest）：打开 → 截图 → F10 进入预览拖动 → 鼠标移到进度条 58% / 拖到 30% → 应用 → 截图。
     * 仅开发验证用，不影响正常玩法。
     */
    private static void guiTest(Minecraft mc) {
        switch (ticks) {
            case 300 -> {
                Screen previous = mc.gui.screen();
                if (previous instanceof VideoPlayerScreen) {
                    return;
                }
                // 走真实按键路径：V 的 KeyMapping 点击 → VideoGuiKeys.tick 打开界面
                KeyMapping.click(InputConstants.getKey("key.keyboard.v"));
                log("GUI: V key pressed");
            }
            case 305 -> {
                if (mc.gui.screen() instanceof VideoPlayerScreen screen) {
                    log("GUI opened at %dx%d", screen.width, screen.height);
                } else {
                    log("GUI FAILED to open by V key mapping");
                }
            }
            case 360 -> {
                if (mc.gui.screen() instanceof VideoPlayerScreen) {
                    Screenshot.grab(mc, false);
                    log("GUI screenshot (normal mode)");
                }
            }
            case 380 -> {
                if (mc.gui.screen() instanceof VideoPlayerScreen screen) {
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_F10, 0, 0));
                    movePointer(mc, screen, 0.58f);
                    log("GUI: F10 pressed, pointer over 58%%");
                }
            }
            case 410 -> {
                if (mc.gui.screen() instanceof VideoPlayerScreen) {
                    Screenshot.grab(mc, false);
                    log("GUI screenshot (scrub preview hover)");
                }
            }
            case 430 -> {
                if (mc.gui.screen() instanceof VideoPlayerScreen screen) {
                    float[] p = guiPoint(screen, 0.58f);
                    screen.mouseClicked(new MouseButtonEvent(p[0], p[1], new MouseButtonInfo(0, 0)), false);
                    log("GUI: mouse down on slider");
                }
            }
            case 435 -> {
                if (mc.gui.screen() instanceof VideoPlayerScreen screen) {
                    float[] p = guiPoint(screen, 0.30f);
                    screen.mouseDragged(new MouseButtonEvent(p[0], p[1], new MouseButtonInfo(0, 0)), 0, 0);
                    log("GUI: dragged to 30%%");
                }
            }
            case 450 -> {
                if (mc.gui.screen() instanceof VideoPlayerScreen) {
                    Screenshot.grab(mc, false);
                    log("GUI screenshot (while dragging preview)");
                }
            }
            case 465 -> {
                if (mc.gui.screen() instanceof VideoPlayerScreen screen) {
                    float[] p = guiPoint(screen, 0.30f);
                    screen.mouseReleased(new MouseButtonEvent(p[0], p[1], new MouseButtonInfo(0, 0)));
                    log("GUI: released -> seek applied");
                }
            }
            case 480 -> {
                if (mc.gui.screen() instanceof VideoPlayerScreen screen) {
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_F10, 0, 0));
                    log("GUI: F10 off");
                }
            }
            case 500 -> {
                if (mc.gui.screen() instanceof VideoPlayerScreen) {
                    Screenshot.grab(mc, false);
                    log("GUI screenshot (after seek, preview mode off)");
                }
            }
            case 520 -> {
                if (mc.gui.screen() instanceof VideoPlayerScreen screen) {
                    screen.onClose();
                    log("GUI closed by test");
                }
            }
            default -> {
                // 其它 tick 不动
            }
        }
    }

    private static float[] guiPoint(VideoPlayerScreen screen, float ratio) {
        float s = Math.min((screen.width - 16f) / 448f, (screen.height - 16f) / 322f);
        s = Math.max(0.35f, Math.min(s, 2.4f));
        float ox = (screen.width - 448f * s) / 2f;
        float oy = (screen.height - 322f * s) / 2f;
        float lx = 24f + 400f * ratio;
        float ly = 254f;
        return new float[]{ox + lx * s, oy + ly * s};
    }

    private static void movePointer(Minecraft mc, VideoPlayerScreen screen, float ratio) {
        float[] p = guiPoint(screen, ratio);
        screen.mouseMoved(p[0], p[1]);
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

    /** 本地墙（等价于客户端 /videos create），只在客户端注册表里，不经过服务端 */
    private static void createLocalWall(Minecraft mc, int width, int height) {
        if (wallAnchor == null) {
            return;
        }
        try {
            Path media = MediaResolver.resolve(WALL_MEDIA);
            WallSpec spec = new WallSpec(WALL_NAME, mc.level.dimension(), wallAnchor, wallFace,
                    width, height, media.toString(), true);
            WallRegistry.put(spec);
            aimAtCenter(mc, wallAnchor, wallFace, width, height);
            log("local create '%s' %dx%d -> %s", WALL_NAME, width, height, media.getFileName());
        } catch (Throwable t) {
            log("local create 失败: %s", t.toString());
        }
    }

    private static void resizeLocalWall(Minecraft mc, int width, int height) {
        WallSpec spec = WallRegistry.get(WALL_NAME);
        if (spec == null) {
            log("本地没有叫 %s 的墙", WALL_NAME);
            return;
        }
        WallRegistry.put(spec.withSize(width, height));
        aimAtCenter(mc, wallAnchor, wallFace, width, height);
        log("local resize '%s' -> %dx%d", WALL_NAME, width, height);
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
