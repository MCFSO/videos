package org.mcfso.videos.client.wall;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * 一面“视频墙”的定义：贴在哪 + 播什么 + 什么时候开始播。
 *
 * <p>坐标部分用「准星锚点 + 朝向 + 宽高」描述，{@code /videos size} 可以原地改大小。</p>
 *
 * <p>播放状态部分（服务端下发时有效）：</p>
 * <ul>
 *   <li>{@code startedAtMillis}：服务端时间轴里“视频第 0 毫秒”对应的服务器时间；
 *       客户端用 {@code 服务器当前时间 - startedAtMillis} 算出该播到哪。
 *       本地墙用 -1 表示“自己跑自己的”。</li>
 *   <li>{@code pausedPositionMillis}：暂停时定格的位置。</li>
 *   <li>{@code paused} / {@code loop}：暂停与循环。</li>
 * </ul>
 */
public record WallSpec(String name, ResourceKey<Level> dimension, BlockPos anchor,
                       Direction face, int width, int height, String source, boolean enabled,
                       long startedAtMillis, long pausedPositionMillis, boolean paused, boolean loop) {

    /** 本地墙用：自己跑自己的时钟 */
    public static final long FREE_RUNNING = -1L;

    public WallSpec(String name, ResourceKey<Level> dimension, BlockPos anchor, Direction face,
                    int width, int height, String source, boolean enabled) {
        this(name, dimension, anchor, face, width, height, source, enabled, FREE_RUNNING, 0L, false, true);
    }

    /** 观众面对这面墙时的“右”方向 */
    public Vec3i right() {
        return switch (face) {
            case SOUTH -> new Vec3i(1, 0, 0);
            case NORTH -> new Vec3i(-1, 0, 0);
            case EAST -> new Vec3i(0, 0, -1);
            case WEST -> new Vec3i(0, 0, 1);
            case UP, DOWN -> new Vec3i(1, 0, 0);
        };
    }

    /** 观众面对这面墙时的“上”方向 */
    public Vec3i up() {
        return switch (face) {
            case UP -> new Vec3i(0, 0, -1);
            case DOWN -> new Vec3i(0, 0, 1);
            default -> new Vec3i(0, 1, 0);
        };
    }

    public BlockPos oppositeCorner() {
        Vec3i r = right();
        Vec3i u = up();
        return anchor.offset(r.getX() * (width - 1) + u.getX() * (height - 1),
                r.getY() * (width - 1) + u.getY() * (height - 1),
                r.getZ() * (width - 1) + u.getZ() * (height - 1));
    }

    public BlockPos min() {
        BlockPos b = oppositeCorner();
        return new BlockPos(Math.min(anchor.getX(), b.getX()), Math.min(anchor.getY(), b.getY()),
                Math.min(anchor.getZ(), b.getZ()));
    }

    public BlockPos max() {
        BlockPos b = oppositeCorner();
        return new BlockPos(Math.max(anchor.getX(), b.getX()), Math.max(anchor.getY(), b.getY()),
                Math.max(anchor.getZ(), b.getZ()));
    }

    /** 墙面所在平面的坐标（法线方向） */
    public double planeCoordinate() {
        BlockPos min = min();
        BlockPos max = max();
        return switch (face.getAxis()) {
            case X -> face.getStepX() > 0 ? max.getX() + 1.0 : min.getX();
            case Y -> face.getStepY() > 0 ? max.getY() + 1.0 : min.getY();
            case Z -> face.getStepZ() > 0 ? max.getZ() + 1.0 : min.getZ();
        };
    }

    public WallSpec withSize(int w, int h) {
        return new WallSpec(name, dimension, anchor, face, w, h, source, enabled,
                startedAtMillis, pausedPositionMillis, paused, loop);
    }

    public WallSpec withAnchor(BlockPos pos, Direction newFace) {
        return new WallSpec(name, dimension, pos, newFace, width, height, source, enabled,
                startedAtMillis, pausedPositionMillis, paused, loop);
    }

    public WallSpec withSource(String s) {
        return new WallSpec(name, dimension, anchor, face, width, height, s, enabled,
                startedAtMillis, pausedPositionMillis, paused, loop);
    }

    public WallSpec withEnabled(boolean v) {
        return new WallSpec(name, dimension, anchor, face, width, height, source, v,
                startedAtMillis, pausedPositionMillis, paused, loop);
    }

    public WallSpec withPlayback(long started, long pausedPos, boolean isPaused, boolean looping) {
        return new WallSpec(name, dimension, anchor, face, width, height, source, enabled,
                started, pausedPos, isPaused, looping);
    }

    /** 服务端下发的墙（带播放时间轴） */
    public boolean isSynced() {
        return startedAtMillis != FREE_RUNNING;
    }

    public String key() {
        return name;
    }
}
