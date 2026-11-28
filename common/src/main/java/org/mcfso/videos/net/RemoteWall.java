package org.mcfso.videos.net;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * 服务端权威的一份“视频墙定义”。
 *
 * <p>只包含「贴在哪 + 播什么网址 + 播放时间轴」，**不包含任何视频数据**：
 * 客户端自己按 {@code 服务器当前时间 - startedAtMillis} 算该播到第几秒。</p>
 */
public record RemoteWall(int id, String name, ResourceKey<Level> dimension, BlockPos anchor,
                         Direction face, int width, int height, String source, boolean enabled,
                         long startedAtMillis, long pausedPositionMillis, boolean paused, boolean loop) {

    public static RemoteWall of(int id, String name, ResourceKey<Level> dimension, BlockPos anchor,
                                Direction face, int width, int height, String source, boolean enabled) {
        return new RemoteWall(id, name, dimension, anchor, face, width, height, source, enabled, 0L, 0L, false, true);
    }

    public String key() {
        return "srv:" + id;
    }

    public RemoteWall withSize(int w, int h) {
        return new RemoteWall(id, name, dimension, anchor, face, w, h, source, enabled,
                startedAtMillis, pausedPositionMillis, paused, loop);
    }

    public RemoteWall withAnchor(BlockPos pos, Direction newFace) {
        return new RemoteWall(id, name, dimension, pos, newFace, width, height, source, enabled,
                startedAtMillis, pausedPositionMillis, paused, loop);
    }

    public RemoteWall withSource(String s) {
        return new RemoteWall(id, name, dimension, anchor, face, width, height, s, enabled,
                startedAtMillis, pausedPositionMillis, paused, loop);
    }

    public RemoteWall withEnabled(boolean v) {
        return new RemoteWall(id, name, dimension, anchor, face, width, height, source, v,
                startedAtMillis, pausedPositionMillis, paused, loop);
    }

    public RemoteWall withId(int newId) {
        return new RemoteWall(newId, name, dimension, anchor, face, width, height, source, enabled,
                startedAtMillis, pausedPositionMillis, paused, loop);
    }

    /** 从服务器时间轴推算“现在应该播到第几毫秒” */
    public long positionAt(long serverNowMillis) {
        if (paused) {
            return Math.max(0L, pausedPositionMillis);
        }
        return Math.max(0L, serverNowMillis - startedAtMillis);
    }

    public RemoteWall withPlayback(long startedAt, long pausedPos, boolean isPaused, boolean looping) {
        return new RemoteWall(id, name, dimension, anchor, face, width, height, source, enabled,
                startedAt, pausedPos, isPaused, looping);
    }

    public static ResourceKey<Level> dim(String id) {
        return ResourceKey.create(Registries.DIMENSION, Identifier.parse(id));
    }
}
