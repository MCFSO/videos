package org.mcfso.videos.server;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.net.SyncPacket;

/**
 * 服务端同步器：把墙定义推给客户端。
 *
 * <p>性能相关的几个点：</p>
 * <ul>
 *   <li>编码/压缩在固定线程池里做（默认 2 条，可按 CPU 调），**不占服务端主线程**；</li>
 *   <li>每个玩家维护「已知 revision / 已发 revision / 在途」状态，改动会**合并**，
 *       一帧内多次改动只会发一次；</li>
 *   <li>单面墙改动走 **DELTA**（几十字节），只有历史接不上才退回 SNAPSHOT；</li>
 *   <li>SNAPSHOT 的编码结果按 revision 缓存，多玩家共享同一份压缩结果；</li>
 *   <li>每个玩家有最小发送间隔（80ms）+ 在途保护，天然背压，不怕刷屏；</li>
 *   <li>整个包体 varint + 字符串表 + Deflate，超过 20KB 自动分片。</li>
 * </ul>
 */
public final class WallSyncService {
    private static final int WORKERS = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 4));
    private static final long MIN_INTERVAL_MS = 80L;
    private static final int MAX_DELTA_OPS = 16;
    private static final int MAX_CACHED_SNAPSHOTS = 8;

    private static final Map<UUID, PlayerState> PLAYERS = new ConcurrentHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(WORKERS, new ThreadFactory() {
        private final AtomicInteger seq = new AtomicInteger();

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "videos-sync-" + seq.incrementAndGet());
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        }
    });
    /** 由加载器注入的发送实现 */
    private static volatile WallSender SEND = (player, data) -> { };

    public static void setSender(WallSender sender) {
        SEND = sender == null ? (player, data) -> { } : sender;
    }

    private static final Map<Long, byte[]> SNAPSHOT_CACHE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, byte[]> eldest) {
            return size() > MAX_CACHED_SNAPSHOTS;
        }
    };

    private WallSyncService() {
    }

    private static final class PlayerState {
        long known = -1L;
        long sent = -1L;
        boolean inFlight;
        boolean dirty = true;
        long lastSendAt;
    }

    /* --------------------------- 生命周期 --------------------------- */

    public static void onJoin(ServerPlayer player) {
        PLAYERS.put(player.getUUID(), new PlayerState());
    }

    public static void onLeave(ServerPlayer player) {
        PLAYERS.remove(player.getUUID());
    }

    public static void onWallsChanged() {
        for (PlayerState state : PLAYERS.values()) {
            state.dirty = true;
        }
    }

    /** 客户端 HELLO / ACK：带上它当前已知的 revision */
    public static void handleClientPacket(ServerPlayer player, byte[] data) {
        try {
            SyncPacket.Decoded packet = SyncPacket.decode(data);
            PlayerState state = PLAYERS.computeIfAbsent(player.getUUID(), k -> new PlayerState());
            if (packet.type() == SyncPacket.TYPE_HELLO || packet.type() == SyncPacket.TYPE_ACK) {
                state.known = packet.revision();
                state.sent = -1L;          // 强制对齐一次
                state.dirty = true;
            }
        } catch (Throwable t) {
            ExampleMod.LOGGER.warn("videos: 客户端同步包解析失败: {}", t.toString());
        }
    }

    /** 每个服务端 tick 调一次，主线程只做“决定要不要发”，编码在别的线程 */
    public static void tick(MinecraftServer server) {
        long now = System.currentTimeMillis();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PlayerState state = PLAYERS.get(player.getUUID());
            if (state == null) {
                continue;
            }
            if (!state.dirty || state.inFlight) {
                continue;
            }
            if (now - state.lastSendAt < MIN_INTERVAL_MS) {
                continue;
            }
            flush(server, player, state, now);
        }
    }

    /* --------------------------- 发送 --------------------------- */

    private static void flush(MinecraftServer server, ServerPlayer player, PlayerState state, long now) {
        ServerWallStore store = ServerWallStore.get();
        long target = store.revision();
        if (state.sent == target) {
            state.dirty = false;
            return;
        }
        List<SyncPacket.Op> delta = state.sent >= 0 ? store.changesSince(state.sent) : null;
        if (delta != null && delta.size() > MAX_DELTA_OPS) {
            delta = null;
        }
        final List<SyncPacket.Op> ops = delta;
        state.inFlight = true;
        state.lastSendAt = now;

        POOL.submit(() -> {
            try {
                byte[] body;
                int type;
                if (ops != null) {
                    body = SyncPacket.encodeBody(ops, now);
                    type = SyncPacket.TYPE_DELTA;
                } else {
                    body = snapshotBody(target, now);
                    type = SyncPacket.TYPE_SNAPSHOT;
                }
                List<byte[]> packets = SyncPacket.frame(type, target, now, body);
                for (byte[] packet : packets) {
                    SEND.send(player, packet);
                }
                state.sent = target;
                state.inFlight = false;
                state.dirty = state.known != target;
                if (type == SyncPacket.TYPE_SNAPSHOT) {
                    ExampleMod.LOGGER.info("videos: -> {} 全量同步 rev={} {} 字节/{} 包",
                            player.getGameProfile().name(), target, body.length, packets.size());
                }
            } catch (Throwable t) {
                state.inFlight = false;
                ExampleMod.LOGGER.warn("videos: 同步给 {} 失败: {}", player.getGameProfile().name(), t.toString());
            }
        });
    }

    private static byte[] snapshotBody(long revision, long serverNowMillis) {
        synchronized (SNAPSHOT_CACHE) {
            byte[] cached = SNAPSHOT_CACHE.get(revision);
            if (cached != null) {
                return cached;
            }
        }
        List<SyncPacket.Op> ops = new ArrayList<>();
        for (var wall : ServerWallStore.get().walls()) {
            ops.add(SyncPacket.Op.upsert(wall));
        }
        byte[] body = SyncPacket.encodeBody(ops, serverNowMillis);
        synchronized (SNAPSHOT_CACHE) {
            SNAPSHOT_CACHE.put(revision, body);
        }
        return body;
    }
}
