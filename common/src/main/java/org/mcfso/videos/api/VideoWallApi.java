package org.mcfso.videos.api;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import org.mcfso.videos.net.RemoteWall;

/**
 * 给其它模组 / 服主脚本留的接口（服务端侧）。
 *
 * <p>用法：在服务端启动后（{@code ServerLifecycleEvents.SERVER_STARTED} 之后）调用
 * {@link #isAvailable()}，然后用 {@link #upsert(String, String, BlockPos, Direction, int, int, String)}
 * 增改墙、{@link #remove(int)} 删除，改动会自动同步给所有装了本模组的客户端。</p>
 *
 * <p>Paper 插件不是 Java 调用这条路 —— 插件直接用插件通道 {@code videos:wall_sync} 发同样格式的包，
 * 格式见 {@code docs/PLUGIN_API.md}。</p>
 */
public final class VideoWallApi {
    /** 由模组在服务端初始化时注入 */
    public interface Backend {
        RemoteWall upsert(RemoteWall wall);

        boolean remove(int id);

        void clear();

        List<RemoteWall> walls();

        long revision();
    }

    private static volatile Backend backend;

    private VideoWallApi() {
    }

    public static void setBackend(Backend value) {
        backend = value;
    }

    public static boolean isAvailable() {
        return backend != null;
    }

    /**
     * 新建或更新一面墙。{@code id <= 0} 表示新建（返回的对象里带分配好的 id）。
     *
     * @param name      名字（同名不会自动去重，建议自己保证唯一）
     * @param dimension 维度标识符，例如 {@code minecraft:overworld}
     * @param anchor    准星命中的方块（视频从这一格朝观众右/上铺开）
     * @param face      贴哪一面（一般就是玩家看的那一面）
     */
    public static RemoteWall upsert(String name, String dimension, BlockPos anchor, Direction face,
                                    int width, int height, String source) {
        Backend b = backend;
        if (b == null) {
            throw new IllegalStateException("videos: 服务端同步还没初始化");
        }
        return b.upsert(RemoteWall.of(0, name, RemoteWall.dim(dimension), anchor, face,
                Math.max(1, width), Math.max(1, height), source, true));
    }

    /** 更新已有 id 的墙（改了尺寸/位置/媒体都走这里） */
    public static RemoteWall update(RemoteWall wall) {
        Backend b = backend;
        if (b == null) {
            throw new IllegalStateException("videos: 服务端同步还没初始化");
        }
        return b.upsert(wall);
    }

    public static boolean remove(int id) {
        Backend b = backend;
        return b != null && b.remove(id);
    }

    public static void clear() {
        Backend b = backend;
        if (b != null) {
            b.clear();
        }
    }

    public static List<RemoteWall> walls() {
        Backend b = backend;
        return b == null ? List.of() : b.walls();
    }

    public static long revision() {
        Backend b = backend;
        return b == null ? -1L : b.revision();
    }
}
