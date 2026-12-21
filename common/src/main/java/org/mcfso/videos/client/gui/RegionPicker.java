package org.mcfso.videos.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import org.mcfso.videos.client.wall.WallRegistry;
import org.mcfso.videos.client.wall.WallSpec;

/**
 * 「点几下选择播放区域」：关掉界面，在原地用准星点方块的两个对角。
 * 左键点第一个角，再左键点同一面、同一朝向的另一个角 → 自动回到播放器主界面，
 * 在播放列表里选视频即可在这块方块面上开播。右键撤销上一个角，V 取消。
 *
 * <p>左键/右键的拦截在 {@code MinecraftInputMixin} 里，选区期间不会挖方块、不会用物品。</p>
 */
public final class RegionPicker {
    private static final int MAX_SIDE = 64;

    public record Region(ResourceKey<Level> dimension, BlockPos anchor, Direction face,
                         int width, int height, int airCells) {
        public int cells() {
            return width * height;
        }

        public WallSpec toSpec(String name, String source) {
            return new WallSpec(name, dimension, anchor, face, width, height, source, true);
        }

        public String faceLabel() {
            return switch (face) {
                case NORTH -> "北面";
                case SOUTH -> "南面";
                case EAST -> "东面";
                case WEST -> "西面";
                case UP -> "顶面";
                case DOWN -> "底面";
            };
        }

        public String sizeLabel() {
            return width + " × " + height;
        }
    }

    private static boolean active;
    private static BlockPos firstPos;
    private static Direction firstFace;
    private static ResourceKey<Level> firstDimension;
    private static Region pending;

    private RegionPicker() {
    }

    public static boolean active() {
        return active;
    }

    public static Region pending() {
        return pending;
    }

    public static void clearPending() {
        pending = null;
    }

    /** 主界面「选择区域」按钮：关界面回世界选区，清掉上一次的选点（待用区域也一起清掉） */
    public static void begin(Minecraft minecraft) {
        active = true;
        firstPos = null;
        firstFace = null;
        firstDimension = null;
        pending = null;
        if (minecraft.gui.screen() != null) {
            minecraft.gui.setScreen(null);
        }
        hint(minecraft, "选择播放区域：左键点第一个角的方块");
    }

    /** 左键：选第一个角 / 第二个角并完成 */
    public static void pickPrimary(Minecraft minecraft) {
        if (!active || minecraft.player == null || minecraft.level == null) {
            return;
        }
        HitResult result = minecraft.hitResult;
        if (!(result instanceof BlockHitResult hit)) {
            hint(minecraft, "准星没有对着方块，请对准要当屏幕的那一面");
            return;
        }
        BlockPos pos = hit.getBlockPos();
        Direction face = hit.getDirection();
        ResourceKey<Level> dimension = minecraft.level.dimension();
        if (firstPos == null) {
            firstPos = pos.immutable();
            firstFace = face;
            firstDimension = dimension;
            hint(minecraft, "已选第一角 " + shortPos(firstPos) + "（" + faceLabel(face) + "）· 再点对角的方块 · 右键撤销");
            return;
        }
        if (face != firstFace || !dimension.equals(firstDimension)) {
            hint(minecraft, "两个角要在同一面、同一朝向的方块上（右键撤销第一个角）");
            return;
        }
        Vec3i delta = pos.subtract(firstPos);
        int normal = delta.getX() * face.getStepX() + delta.getY() * face.getStepY() + delta.getZ() * face.getStepZ();
        if (normal != 0) {
            hint(minecraft, "两个角要在同一面墙上（右键撤销第一个角）");
            return;
        }
        Vec3i right = rightOf(face);
        Vec3i up = upOf(face);
        int rightDot = delta.getX() * right.getX() + delta.getY() * right.getY() + delta.getZ() * right.getZ();
        int upDot = delta.getX() * up.getX() + delta.getY() * up.getY() + delta.getZ() * up.getZ();
        int width = Math.abs(rightDot) + 1;
        int height = Math.abs(upDot) + 1;
        if (width > MAX_SIDE || height > MAX_SIDE) {
            hint(minecraft, "区域太大了（单边最多 " + MAX_SIDE + " 格），请缩小或右键重选");
            return;
        }
        BlockPos anchor = firstPos.offset(
                right.getX() * Math.min(0, rightDot) + up.getX() * Math.min(0, upDot),
                right.getY() * Math.min(0, rightDot) + up.getY() * Math.min(0, upDot),
                right.getZ() * Math.min(0, rightDot) + up.getZ() * Math.min(0, upDot));
        WallSpec probe = new WallSpec("region_probe", dimension, anchor, face, width, height, "", true);
        int air = 0;
        for (BlockPos cell : BlockPos.betweenClosed(probe.min(), probe.max())) {
            if (minecraft.level.getBlockState(cell).isAir()) {
                air++;
            }
        }
        pending = new Region(dimension, anchor, face, width, height, air);
        active = false;
        firstPos = null;
        firstFace = null;
        firstDimension = null;
        hint(minecraft, "已选区域 " + width + "×" + height + "，在播放器里选视频开始播放");
        minecraft.gui.setScreen(new VlcPlayerScreen());
    }

    /** 右键：撤销上一个角 */
    public static void undoPrimary(Minecraft minecraft) {
        if (!active) {
            return;
        }
        if (firstPos == null) {
            hint(minecraft, "还没有选点 · 左键点要当屏幕的方块 · V 取消");
            return;
        }
        firstPos = null;
        firstFace = null;
        firstDimension = null;
        hint(minecraft, "已撤销上一个角 · 左键重新点第一个角");
    }

    /** V 取消选区（并回到播放器主界面） */
    public static void cancel(Minecraft minecraft, boolean reopenMain) {
        if (!active) {
            return;
        }
        active = false;
        firstPos = null;
        firstFace = null;
        firstDimension = null;
        if (reopenMain && minecraft.gui.screen() == null) {
            minecraft.gui.setScreen(new VlcPlayerScreen());
        }
    }

    private static void hint(Minecraft minecraft, String text) {
        if (minecraft.player != null) {
            minecraft.player.sendOverlayMessage(Component.literal(text));
        }
    }

    private static String shortPos(BlockPos pos) {
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private static String faceLabel(Direction face) {
        return switch (face) {
            case NORTH -> "北面";
            case SOUTH -> "南面";
            case EAST -> "东面";
            case WEST -> "西面";
            case UP -> "顶面";
            case DOWN -> "底面";
        };
    }

    private static Vec3i rightOf(Direction face) {
        return switch (face) {
            case SOUTH -> new Vec3i(1, 0, 0);
            case NORTH -> new Vec3i(-1, 0, 0);
            case EAST -> new Vec3i(0, 0, -1);
            case WEST -> new Vec3i(0, 0, 1);
            case UP, DOWN -> new Vec3i(1, 0, 0);
        };
    }

    private static Vec3i upOf(Direction face) {
        return switch (face) {
            case UP -> new Vec3i(0, 0, -1);
            case DOWN -> new Vec3i(0, 0, 1);
            default -> new Vec3i(0, 1, 0);
        };
    }

    /** 给 HUD 图层的提示文字；不活跃/没有待用区域时返回 null */
    public static String hudText() {
        if (active) {
            if (firstPos == null) {
                return "选择播放区域 · 左键点第一个角 · V 取消";
            }
            return "已选第一角 " + shortPos(firstPos) + " · 左键点对角的方块 · 右键撤销 · V 取消";
        }
        if (pending != null) {
            return "已选区域 " + pending.sizeLabel() + "（" + pending.faceLabel() + "）· V 打开播放器选视频";
        }
        return null;
    }

    /** 给待用区域找一个新的本地墙名字 */
    public static String nextWallName() {
        for (int i = 1; i < 10000; i++) {
            String candidate = "screen" + i;
            if (!WallRegistry.exists(candidate) && WallRegistry.find(candidate) == null) {
                return candidate;
            }
        }
        return "screen" + System.nanoTime();
    }
}
