package org.mcfso.videos.client.gui;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import org.mcfso.videos.client.VideoFormat;
import org.mcfso.videos.client.VideosConfig;
import org.mcfso.videos.client.command.VideoCommandOps;
import org.mcfso.videos.client.wall.WallEntry;
import org.mcfso.videos.client.wall.WallRegistry;
import org.mcfso.videos.client.wall.WallSpec;
import org.mcfso.videos.player.VideoPlayer;

/**
 * 屏幕空间的「看着谁就显示谁」状态条，以及世界空间进度条的共享状态。
 *
 * <p>概念对应 MusesPlayer 的 ScreenHud + SeekBar：</p>
 * <ul>
 *   <li>准星对着某个视频墙时，左上角出现一张 Material 3 小卡：标题、时间、细进度条、提示；</li>
 *   <li>同时墙的底边画一条世界空间进度条（{@link org.mcfso.videos.client.wall.WallRenderer}），
 *       不需要打开任何界面；</li>
 *   <li>V 打开底部控制条时 controlKey 指向正在控制的墙（仍画在那面墙上），
 *       F10 预览拖动时 scrubPreview=true，进度条变成 tertiary 强调色并跟着预览位置走。</li>
 * </ul>
 */
public final class VideoHud {
    public static final Identifier LAYER_ID = Identifier.fromNamespaceAndPath("videos", "player_hud");
    private static final double LOOK_RANGE = 32.0;

    /** 当前准星对着的已激活视频墙（仅在没有打开任何 Screen 时有效） */
    private static volatile String lookingKey;
    /** 底部控制条正在控制的墙 */
    private static volatile String controlKey;
    /** 是否处于 F10 预览拖动模式 */
    private static volatile boolean scrubPreview;

    private VideoHud() {
    }

    public static String lookingKey() {
        return lookingKey;
    }

    public static String controlKey() {
        return controlKey;
    }

    public static void setControlKey(String key) {
        controlKey = key;
    }

    public static void setScrubPreview(boolean value) {
        scrubPreview = value;
    }

    public static boolean scrubPreview() {
        return scrubPreview;
    }

    /** 客户端 tick 调用：更新准星指向的墙 */
    public static void tick(Minecraft minecraft) {
        if (minecraft.gui.screen() != null || minecraft.player == null || minecraft.level == null) {
            lookingKey = null;
            return;
        }
        lookingKey = findLookingWall(minecraft);
    }

    /** 用原版准星拾取（最多 32 格）：命中的方块面正好是某面墙的贴图面就算看着它 */
    public static String findLookingWall(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null) {
            return null;
        }
        HitResult hit = minecraft.player.pick(LOOK_RANGE, 1.0f, false);
        if (!(hit instanceof BlockHitResult blockHit)) {
            return null;
        }
        BlockPos pos = blockHit.getBlockPos();
        Direction direction = blockHit.getDirection();
        WallSpec best = null;
        double bestDistance = Double.MAX_VALUE;
        Vec3 eye = minecraft.player.getEyePosition();
        for (WallSpec spec : WallRegistry.allSpecs()) {
            if (!spec.enabled() || !spec.dimension().equals(minecraft.level.dimension()) || spec.face() != direction) {
                continue;
            }
            if (WallRegistry.liveEntry(spec.name()) == null) {
                continue;
            }
            BlockPos min = spec.min();
            BlockPos max = spec.max();
            if (pos.getX() < min.getX() || pos.getX() > max.getX()
                    || pos.getY() < min.getY() || pos.getY() > max.getY()
                    || pos.getZ() < min.getZ() || pos.getZ() > max.getZ()) {
                continue;
            }
            double distance = center(spec).distanceTo(eye);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = spec;
            }
        }
        return best == null ? null : best.name();
    }

    private static Vec3 center(WallSpec spec) {
        BlockPos min = spec.min();
        BlockPos max = spec.max();
        return new Vec3((min.getX() + max.getX() + 1) / 2.0, (min.getY() + max.getY() + 1) / 2.0,
                (min.getZ() + max.getZ() + 1) / 2.0);
    }

    /** HUD 图层：看着视频墙时的左上角状态条 */
    public static void render(GuiGraphicsExtractor g, DeltaTracker deltaTracker) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gui.screen() != null || minecraft.player == null) {
            return;
        }
        String regionText = RegionPicker.hudText();
        if (regionText != null) {
            Font font = minecraft.font;
            String shown = UiDraw.fit(font, regionText, Math.max(120, g.guiWidth() - 40), 1f);
            int textWidth = font.width(shown);
            int x = (g.guiWidth() - textWidth) / 2 - 14;
            int y = 10;
            int w = textWidth + 28;
            UiDraw.shadow(g, x, y, w, 24, 10);
            UiDraw.roundRect(g, x, y, w, 24, M3.SHAPE_MEDIUM, M3.alpha(M3.PRIMARY_CONTAINER, 0.96f));
            UiDraw.roundOutline(g, x, y, w, 24, M3.SHAPE_MEDIUM, 1, M3.alpha(M3.PRIMARY, 0.5f));
            UiDraw.circle(g, x + 9, y + 12, 3, M3.PRIMARY);
            UiDraw.text(g, font, shown, x + 17, y + 8, M3.ON_PRIMARY_CONTAINER, 1f);
        }
        if (!VideosConfig.get().screenHud) {
            return;
        }
        String key = lookingKey;
        if (key == null) {
            return;
        }
        WallEntry entry = WallRegistry.liveEntry(key);
        if (entry == null) {
            return;
        }
        VideoPlayer player = entry.player();
        WallSpec spec = entry.spec();
        Font font = minecraft.font;

        String title = VideoCommandOps.fileName(spec.source());
        if (title == null || title.isEmpty()) {
            title = spec.source();
        }
        long duration = player.durationMicros();
        long position = Math.max(0L, Math.min(player.positionMicros(), duration > 0 ? duration : Long.MAX_VALUE));
        String clock = VideoFormat.time(position) + " / " + VideoFormat.time(duration);

        int maxWidth = Math.min(Math.max(120, g.guiWidth() - 16), 320);
        int padding = 12;
        int clockWidth = font.width(clock);
        String shown = UiDraw.fit(font, title, maxWidth - padding * 2 - clockWidth - 8, 1.05f);
        int contentWidth = UiDraw.textWidth(font, shown, 1.05f) + 10 + clockWidth;
        int width = Math.min(maxWidth, Math.max(180, contentWidth + padding * 2));
        int height = 44;
        int x = 8;
        int y = 8;

        int background = M3.alpha(M3.SURFACE_CONTAINER_HIGH, 0.94f);
        UiDraw.shadow(g, x, y, width, height, M3.SHAPE_LARGE);
        UiDraw.roundRect(g, x, y, width, height, M3.SHAPE_LARGE, background);
        UiDraw.roundOutline(g, x, y, width, height, M3.SHAPE_LARGE, 1, M3.alpha(M3.OUTLINE_VARIANT, 0.7f));

        UiDraw.text(g, font, shown, x + padding, y + 8, M3.ON_SURFACE, 1.05f);
        UiDraw.text(g, font, clock, x + width - padding - clockWidth, y + 8, M3.ON_SURFACE_VARIANT, 1f);

        int trackX = x + padding;
        int trackW = width - padding * 2;
        int trackY = y + 26;
        float ratio = duration > 0 ? Math.max(0f, Math.min(1f, (float) ((double) position / duration))) : 0f;
        UiDraw.roundRect(g, trackX, trackY, trackW, 3, 1, M3.SECONDARY_CONTAINER);
        if (ratio > 0f) {
            UiDraw.roundRect(g, trackX, trackY, Math.max(3, Math.round(trackW * ratio)), 3, 1,
                    player.isPaused() ? M3.OUTLINE : M3.PRIMARY);
        }
        String hint = player.isPaused() ? "已暂停 · V 播放器 · F10 小控制条" : "播放中 · V 播放器 · F10 小控制条";
        String shownHint = UiDraw.fit(font, hint, width - padding * 2, 0.92f);
        UiDraw.text(g, font, shownHint, x + padding, y + 32, M3.ON_SURFACE_VARIANT, 0.92f);
    }
}
