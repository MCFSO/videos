package org.mcfso.videos.fabric.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.net.RemoteWall;
import org.mcfso.videos.net.SyncPacket;

/**
 * 服务端权威的墙定义表（持久化 + revision + 变更历史）。
 *
 * <p>所有改动都会 {@code revision++} 并记录一条 {@link Change}，
 * 增量同步时按玩家已知 revision 从这里取差量；历史不够就退回发快照。</p>
 */
public final class ServerWallStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int HISTORY_LIMIT = 128;

    private static final ServerWallStore INSTANCE = new ServerWallStore();

    public record Change(long revision, List<SyncPacket.Op> ops) {
    }

    private final Map<Integer, RemoteWall> walls = new LinkedHashMap<>();
    private final Deque<Change> history = new ArrayDeque<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private int nextId = 1;
    private long revision;
    private Path file;

    private ServerWallStore() {
    }

    public static ServerWallStore get() {
        return INSTANCE;
    }

    /* --------------------------- 生命周期 --------------------------- */

    public synchronized void load(MinecraftServer server) {
        walls.clear();
        history.clear();
        revision = 0L;
        nextId = 1;
        try {
            file = server.getWorldPath(LevelResource.ROOT).resolve("videos-walls.json");
        } catch (Throwable t) {
            file = Path.of("videos-walls.json");
        }
        if (file != null && Files.isRegularFile(file)) {
            try {
                Saved data = GSON.fromJson(Files.readString(file), Saved.class);
                if (data != null && data.walls != null) {
                    for (SavedWall w : data.walls) {
                        if (w == null || w.name == null || w.dim == null || w.source == null || w.face == null) {
                            continue;
                        }
                        Direction face = Direction.byName(w.face);
                        if (face == null) {
                            continue;
                        }
                        RemoteWall wall = new RemoteWall(w.id, w.name, RemoteWall.dim(w.dim),
                                new BlockPos(w.x, w.y, w.z), face, Math.max(1, w.width), Math.max(1, w.height),
                                w.source, w.enabled, w.startedAtMillis, w.pausedPositionMillis, w.paused, w.loop);
                        walls.put(wall.id(), wall);
                        nextId = Math.max(nextId, wall.id() + 1);
                    }
                }
                revision = Math.max(1L, data != null ? data.revision : 1L);
            } catch (Exception e) {
                ExampleMod.LOGGER.warn("videos: 读取服务端墙定义失败: {}", e.toString());
            }
        }
        ExampleMod.LOGGER.info("videos: 服务端墙定义 {} 面 (rev={})", walls.size(), revision);
    }

    private static final class SavedWall {
        int id;
        String name;
        String dim;
        int x;
        int y;
        int z;
        String face;
        int width;
        int height;
        String source;
        boolean enabled;
        long startedAtMillis;
        long pausedPositionMillis;
        boolean paused;
        boolean loop;
    }

    private static final class Saved {
        long revision;
        List<SavedWall> walls = new ArrayList<>();
    }

    public synchronized void save() {
        if (file == null) {
            return;
        }
        Saved data = new Saved();
        data.revision = revision;
        for (RemoteWall wall : walls.values()) {
            SavedWall w = new SavedWall();
            w.id = wall.id();
            w.name = wall.name();
            w.dim = wall.dimension().identifier().toString();
            w.x = wall.anchor().getX();
            w.y = wall.anchor().getY();
            w.z = wall.anchor().getZ();
            w.face = wall.face().getSerializedName();
            w.width = wall.width();
            w.height = wall.height();
            w.source = wall.source();
            w.enabled = wall.enabled();
            w.startedAtMillis = wall.startedAtMillis();
            w.pausedPositionMillis = wall.pausedPositionMillis();
            w.paused = wall.paused();
            w.loop = wall.loop();
            data.walls.add(w);
        }
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(data));
        } catch (IOException e) {
            ExampleMod.LOGGER.warn("videos: 写入服务端墙定义失败: {}", e.toString());
        }
    }

    /* --------------------------- 查询 --------------------------- */

    public synchronized long revision() {
        return revision;
    }

    public synchronized List<RemoteWall> walls() {
        return new ArrayList<>(walls.values());
    }

    public synchronized RemoteWall get(int id) {
        return walls.get(id);
    }

    public synchronized RemoteWall byName(String name) {
        for (RemoteWall wall : walls.values()) {
            if (wall.name().equals(name)) {
                return wall;
            }
        }
        return null;
    }

    /** 取 revision 之后的所有 op；历史不够返回 null（需要发快照） */
    public synchronized List<SyncPacket.Op> changesSince(long sinceRevision) {
        if (sinceRevision >= revision) {
            return List.of();
        }
        long oldest = history.isEmpty() ? revision : history.peekFirst().revision();
        if (!history.isEmpty() && sinceRevision + 1 < oldest) {
            return null;
        }
        List<SyncPacket.Op> ops = new ArrayList<>();
        for (Change change : history) {
            if (change.revision() > sinceRevision) {
                ops.addAll(change.ops());
            }
        }
        return ops;
    }

    /* --------------------------- 修改 --------------------------- */

    public synchronized RemoteWall upsert(RemoteWall wall) {
        RemoteWall base = wall.startedAtMillis() > 0 ? wall : wall.withPlayback(System.currentTimeMillis(), 0L, false, wall.loop());
        RemoteWall stored = base.id() > 0 ? base : base.withId(nextId++);
        walls.put(stored.id(), stored);
        record(List.of(SyncPacket.Op.upsert(stored)));
        return stored;
    }

    public synchronized boolean remove(int id) {
        if (walls.remove(id) == null) {
            return false;
        }
        record(List.of(SyncPacket.Op.remove(id)));
        return true;
    }

    public synchronized void clear() {
        for (Integer id : new ArrayList<>(walls.keySet())) {
            walls.remove(id);
            record(List.of(SyncPacket.Op.remove(id)));
        }
        walls.clear();
    }

    private void record(List<SyncPacket.Op> ops) {
        revision++;
        history.addLast(new Change(revision, ops));
        while (history.size() > HISTORY_LIMIT) {
            history.removeFirst();
        }
        save();
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (Throwable t) {
                ExampleMod.LOGGER.warn("videos: 墙定义监听器异常: {}", t.toString());
            }
        }
    }

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    /** 便于其它模组/插件桥接用：维度标识符直接给字符串 */
    public synchronized RemoteWall upsert(String name, String dimension, BlockPos anchor, Direction face,
                                         int width, int height, String source, boolean enabled, int id) {
        return upsert(new RemoteWall(id, name, RemoteWall.dim(dimension), anchor, face, width, height, source, enabled,
                0L, 0L, false, true));
    }

    public synchronized RemoteWall byIdentifier(String name, String dimension) {
        Identifier dimId = Identifier.tryParse(dimension);
        for (RemoteWall wall : walls.values()) {
            if (wall.name().equals(name) && (dimId == null || wall.dimension().identifier().equals(dimId))) {
                return wall;
            }
        }
        return null;
    }
}
