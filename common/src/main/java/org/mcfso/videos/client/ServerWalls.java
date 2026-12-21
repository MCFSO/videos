package org.mcfso.videos.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.client.wall.WallRegistry;
import org.mcfso.videos.net.RemoteWall;
import org.mcfso.videos.net.SyncPacket;

/**
 * 客户端侧的“服务器墙”缓存：负责分片重组、快照/增量应用，并把结果交给 {@link WallRegistry} 渲染。
 *
 * <p>服务端只发差异：首次进服给快照，之后单面墙改动只发一个几字节的 delta。</p>
 */
public final class ServerWalls {
    /** 服务端 revision；-1 表示还没同步过 */
    private static long revision = -1L;
    private static final Map<Integer, RemoteWall> WALLS = new LinkedHashMap<>();
    /** 正在重组的快照：revision -> 分片数组 */
    private static final Map<Long, byte[][]> PENDING = new HashMap<>();

    private ServerWalls() {
    }

    public static synchronized long revision() {
        return revision;
    }

    public static synchronized int count() {
        return WALLS.size();
    }

    public static synchronized String displayName(int id) {
        RemoteWall wall = WALLS.get(id);
        return wall == null ? ("#" + id) : wall.name();
    }

    public static synchronized RemoteWall wall(int id) {
        return WALLS.get(id);
    }

    public static synchronized List<RemoteWall> walls() {
        return new ArrayList<>(WALLS.values());
    }

    public static synchronized void reset() {
        revision = -1L;
        WALLS.clear();
        PENDING.clear();
        WallRegistry.setRemote(List.of());
    }

    /** 网络线程/主线程都可能调用，内部加锁 */
    public static synchronized void handle(byte[] data) {
        SyncPacket.Decoded packet;
        try {
            packet = SyncPacket.decode(data);
        } catch (Throwable t) {
            ExampleMod.LOGGER.warn("videos: 收到坏包: {}", t.toString());
            return;
        }
        ServerClock.sample(packet.serverNowMillis());
        switch (packet.type()) {
            case SyncPacket.TYPE_SNAPSHOT -> handleSnapshot(packet);
            case SyncPacket.TYPE_DELTA -> handleDelta(packet);
            default -> {
                // HELLO/ACK 不该发到客户端
            }
        }
    }

    private static void handleSnapshot(SyncPacket.Decoded packet) {
        int chunks = Math.max(1, packet.chunkCount());
        byte[][] buffer = PENDING.computeIfAbsent(packet.revision(), k -> new byte[chunks][]);
        if (buffer.length != chunks) {
            buffer = new byte[chunks][];
            PENDING.put(packet.revision(), buffer);
        }
        if (packet.chunkIndex() >= 0 && packet.chunkIndex() < chunks) {
            buffer[packet.chunkIndex()] = packet.body();
        }
        int have = 0;
        int size = 0;
        for (byte[] part : buffer) {
            if (part != null) {
                have++;
                size += part.length;
            }
        }
        if (have < chunks) {
            return;
        }
        byte[] body = new byte[size];
        int offset = 0;
        for (byte[] part : buffer) {
            System.arraycopy(part, 0, body, offset, part.length);
            offset += part.length;
        }
        PENDING.remove(packet.revision());
        try {
            List<SyncPacket.Op> ops = SyncPacket.decodeBody(body, packet.serverNowMillis());
            WALLS.clear();
            for (SyncPacket.Op op : ops) {
                if (op.wall() != null) {
                    WALLS.put(op.wall().id(), op.wall());
                }
            }
            revision = packet.revision();
            push();
            ExampleMod.LOGGER.info("videos: 收到服务器墙快照 rev={} ({} 面)", revision, WALLS.size());
        } catch (Throwable t) {
            ExampleMod.LOGGER.warn("videos: 解析快照失败: {}", t.toString());
        }
    }

    private static void handleDelta(SyncPacket.Decoded packet) {
        if (packet.revision() <= revision) {
            return;   // 旧的增量，忽略
        }
        try {
            List<SyncPacket.Op> ops = SyncPacket.decodeBody(packet.body(), packet.serverNowMillis());
            for (SyncPacket.Op op : ops) {
                if (op.kind() == 2) {
                    WALLS.remove(op.id());
                } else if (op.wall() != null) {
                    WALLS.put(op.wall().id(), op.wall());
                }
            }
            revision = packet.revision();
            push();
            ExampleMod.LOGGER.info("videos: 服务器墙增量 rev={} ops={} ({} 面)", revision, ops.size(), WALLS.size());
        } catch (Throwable t) {
            ExampleMod.LOGGER.warn("videos: 解析增量失败: {}", t.toString());
        }
    }

    private static void push() {
        WallRegistry.setRemote(new ArrayList<>(WALLS.values()));
    }
}
