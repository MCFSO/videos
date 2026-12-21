package org.mcfso.videos.client.wall;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.client.MediaResolver;
import org.mcfso.videos.client.VideosConfig;
import org.mcfso.videos.net.RemoteWall;
import org.mcfso.videos.player.VideoPlayer;
import org.mcfso.videos.player.VideoTexture;

/**
 * 视频墙的“命名表” + 运行时实例表（纯客户端）。
 *
 * <p>玩家用 {@code /videos create <名字> <宽> <高> <媒体>} 建墙，
 * 之后用名字管理：{@code size / move / remove / list / play / stop ...}。
 * 定义持久化在 {@code config/videos-walls.json}，只有名字被用到时才创建解码器。</p>
 */
public final class WallRegistry {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final int MAX_ACTIVE = 4;
    private static final double ACTIVE_DISTANCE = 96.0;
    private static final double DROP_DISTANCE = 160.0;
    private static final double AUDIO_RANGE = 48.0;
    private static final boolean DEBUG_VOLUME = System.getProperty("videos.wall.debug") != null;

    private static final Map<String, WallSpec> SPECS = new LinkedHashMap<>();
    /** 服务器下发的墙（只读，不持久化）：key 用 srv:<id> */
    private static final Map<String, WallSpec> REMOTE = new LinkedHashMap<>();
    /** 打开失败后的重试时间 */
    private static final Map<String, Long> RETRY_AFTER = new HashMap<>();
    private static final java.util.Set<String> FAILED_ONCE = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final long RETRY_DELAY_MS = 5_000L;
    private static final Map<String, WallEntry> LIVE = new LinkedHashMap<>();
    /** GUI 里手动拖过的音量（0~1），有值时覆盖按距离算的音量 */
    private static final Map<String, Float> VOLUME_OVERRIDE = new HashMap<>();
    /** F10 预览拖动期间冻结自动播放/时间轴推进的墙 */
    private static final java.util.Set<String> SCRUB_HOLD = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static Path file;
    private static boolean loaded;

    private WallRegistry() {
    }

    /* --------------------------- 持久化 --------------------------- */

    private static final class SavedWall {
        String name;
        String dim;
        int ax;
        int ay;
        int az;
        String face;
        int width;
        int height;
        String source;
        boolean enabled;
    }

    private static final class SavedFile {
        List<SavedWall> walls = new ArrayList<>();
    }

    private static Path configFile() {
        if (file == null) {
            file = Minecraft.getInstance().gameDirectory.toPath()
                    .resolve("config").resolve("videos-walls.json");
        }
        return file;
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path path = configFile();
        if (!Files.isRegularFile(path)) {
            return;
        }
        try {
            SavedFile data = GSON.fromJson(Files.readString(path), SavedFile.class);
            if (data != null && data.walls != null) {
                for (SavedWall w : data.walls) {
                    if (w == null || w.name == null || w.dim == null || w.source == null || w.face == null) {
                        continue;
                    }
                    Direction face = Direction.byName(w.face);
                    if (face == null) {
                        continue;
                    }
                    ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, Identifier.parse(w.dim));
                    SPECS.put(w.name, new WallSpec(w.name, dim, new BlockPos(w.ax, w.ay, w.az), face,
                            Math.max(1, w.width), Math.max(1, w.height), w.source, w.enabled));
                }
            }
            ExampleMod.LOGGER.info("videos: 载入 {} 面视频墙", SPECS.size());
        } catch (Exception e) {
            ExampleMod.LOGGER.warn("videos: 读取 videos-walls.json 失败: {}", e.toString());
        }
    }

    private static void save() {
        SavedFile data = new SavedFile();
        for (WallSpec spec : SPECS.values()) {
            SavedWall w = new SavedWall();
            w.name = spec.name();
            w.dim = spec.dimension().identifier().toString();
            w.ax = spec.anchor().getX();
            w.ay = spec.anchor().getY();
            w.az = spec.anchor().getZ();
            w.face = spec.face().getSerializedName();
            w.width = spec.width();
            w.height = spec.height();
            w.source = spec.source();
            w.enabled = spec.enabled();
            data.walls.add(w);
        }
        try {
            Path path = configFile();
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(data));
        } catch (IOException e) {
            ExampleMod.LOGGER.warn("videos: 写入 videos-walls.json 失败: {}", e.toString());
        }
    }

    /* --------------------------- 增删查 --------------------------- */

    public static synchronized boolean exists(String name) {
        ensureLoaded();
        return SPECS.containsKey(name);
    }

    public static synchronized WallSpec get(String name) {
        ensureLoaded();
        return SPECS.get(name);
    }

    /** 新建或覆盖同名墙 */
    public static synchronized boolean put(WallSpec spec) {
        ensureLoaded();
        boolean replaced = SPECS.containsKey(spec.name());
        SPECS.put(spec.name(), spec);
        close(spec.name());
        save();
        return replaced;
    }

    public static synchronized WallSpec remove(String name) {
        ensureLoaded();
        WallSpec removed = SPECS.remove(name);
        close(name);
        if (removed != null) {
            save();
        }
        return removed;
    }

    public static synchronized void clear() {
        ensureLoaded();
        SPECS.clear();
        closeAll();
        save();
    }

    /** 服务器下发的墙收到后调用（客户端） */
    public static synchronized void setRemote(Collection<RemoteWall> walls) {
        Map<String, WallSpec> next = new LinkedHashMap<>();
        for (RemoteWall wall : walls) {
            WallSpec spec = new WallSpec("srv" + wall.id(), wall.dimension(), wall.anchor(), wall.face(),
                    wall.width(), wall.height(), wall.source(), wall.enabled(),
                    wall.startedAtMillis(), wall.pausedPositionMillis(), wall.paused(), wall.loop());
            next.put(spec.key(), spec);
        }
        for (String key : REMOTE.keySet()) {
            if (!next.containsKey(key)) {
                close(key);
            }
        }
        for (Map.Entry<String, WallSpec> e : next.entrySet()) {
            WallSpec old = REMOTE.get(e.getKey());
            if (old == null || !old.equals(e.getValue())) {
                close(e.getKey());
            }
        }
        REMOTE.clear();
        REMOTE.putAll(next);
    }

    /** 本地 + 服务器下发的全部墙 */
    public static synchronized List<WallSpec> allSpecs() {
        ensureLoaded();
        List<WallSpec> all = new ArrayList<>(SPECS.values());
        all.addAll(REMOTE.values());
        return all;
    }

    public static synchronized List<WallSpec> remoteSpecs() {
        return new ArrayList<>(REMOTE.values());
    }
    public static synchronized List<WallSpec> specs() {
        ensureLoaded();
        return new ArrayList<>(SPECS.values());
    }

    public static synchronized List<String> names() {
        ensureLoaded();
        return new ArrayList<>(SPECS.keySet());
    }

    public static synchronized int liveCount() {
        return LIVE.size();
    }

    public static synchronized WallEntry liveEntry(String name) {
        return LIVE.get(name);
    }

    /** 本地墙或服务器下发的墙，按 key 找当前定义（带最新的播放时间轴） */
    public static synchronized WallSpec find(String key) {
        ensureLoaded();
        WallSpec local = SPECS.get(key);
        return local != null ? local : REMOTE.get(key);
    }

    public static synchronized boolean isRemoteKey(String key) {
        ensureLoaded();
        return !SPECS.containsKey(key) && REMOTE.containsKey(key);
    }

    /** 手动音量（0~1）：设了就不再按距离衰减；传 null 取消 */
    public static synchronized void setVolumeOverride(String key, Float value) {
        if (value == null) {
            VOLUME_OVERRIDE.remove(key);
        } else {
            VOLUME_OVERRIDE.put(key, Math.max(0f, Math.min(1f, value)));
        }
    }

    public static synchronized Float volumeOverride(String key) {
        return VOLUME_OVERRIDE.get(key);
    }

    /** 预览拖动：暂停自动推进（PlaybackSync）和距离活跃状态切换，由 GUI 直接驱动这一面墙的播放器 */
    public static void setScrubHold(String key, boolean held) {
        if (key == null) {
            return;
        }
        if (held) {
            SCRUB_HOLD.add(key);
        } else {
            SCRUB_HOLD.remove(key);
        }
    }

    public static boolean isScrubHeld(String key) {
        return SCRUB_HOLD.contains(key);
    }

    /* --------------------------- 运行时 --------------------------- */

    /** 墙面上第 (i, j) 格（i 沿“观众右方”，j 沿“观众上方”）对应的方块坐标 */
    public static BlockPos cellPos(WallSpec spec, int i, int j) {
        var r = spec.right();
        var u = spec.up();
        return spec.anchor().offset(r.getX() * i + u.getX() * j, r.getY() * i + u.getY() * j,
                r.getZ() * i + u.getZ() * j);
    }

    private static Identifier textureId(WallSpec spec) {
        String dim = spec.dimension().identifier().getNamespace() + "_" + spec.dimension().identifier().getPath();
        String path = String.format(Locale.ROOT, "wall/%s/%s", sanitize(dim), sanitize(spec.name()));
        return Identifier.fromNamespaceAndPath("videos", path);
    }

    /** Identifier 只允许 [a-z0-9/._-]，墙名里可能有中文、大写、# 等 */
    private static String sanitize(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "_";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = Character.toLowerCase(raw.charAt(i));
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '/' || c == '.' || c == '_' || c == '-';
            sb.append(ok ? c : '_');
        }
        return sb.toString();
    }

    /** 渲染阶段用：当前所有需要画的墙 */
    public static synchronized List<WallEntry> active() {
        return new ArrayList<>(LIVE.values());
    }

    public static synchronized void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            if (!LIVE.isEmpty()) {
                closeAll();
            }
            return;
        }
        ensureLoaded();
        if (SPECS.isEmpty() && REMOTE.isEmpty()) {
            return;
        }
        Vec3 eye = minecraft.player.getEyePosition();
        ResourceKey<Level> dimension = minecraft.level.dimension();

        for (WallSpec spec : allSpecs()) {
            if (!spec.enabled() || !spec.dimension().equals(dimension)) {
                close(spec.name());
                continue;
            }
            double distance = distanceTo(spec, eye);
            if (distance > DROP_DISTANCE) {
                close(spec.name());
                continue;
            }
            if (!LIVE.containsKey(spec.name())) {
                Long until = RETRY_AFTER.get(spec.name());
                if (until == null || System.currentTimeMillis() >= until) {
                    create(spec);
                }
            }
            WallEntry entry = LIVE.get(spec.name());
            if (entry != null) {
                entry.setDistance(distance);
                entry.scan(minecraft.level);
                if (!SCRUB_HOLD.contains(spec.name())) {
                    PlaybackSync.drive(entry);
                }
            }
        }

        LIVE.entrySet().removeIf(e -> {
            WallSpec spec = SPECS.containsKey(e.getKey()) ? SPECS.get(e.getKey()) : REMOTE.get(e.getKey());
            if (spec == null || !spec.enabled() || !spec.dimension().equals(dimension)) {
                e.getValue().close();
                return true;
            }
            return false;
        });

        List<WallEntry> sorted = new ArrayList<>(LIVE.values());
        sorted.sort(Comparator.comparingDouble(WallEntry::distance));
        for (int i = 0; i < sorted.size(); i++) {
            WallEntry entry = sorted.get(i);
            double distance = entry.distance();
            // 只有真的有方块、且在解码范围内才解码
            if (!SCRUB_HOLD.contains(entry.spec().name())) {
                entry.setActive(entry.present() > 0 && i < MAX_ACTIVE && distance <= ACTIVE_DISTANCE);
            }
            float volume = distance >= AUDIO_RANGE ? 0f : (float) (1.0 - distance / AUDIO_RANGE);
            volume *= VideosConfig.get().volumeScale;
            Float manual = VOLUME_OVERRIDE.get(entry.spec().name());
            if (manual != null) {
                volume = manual;
            }
            entry.applyVolume(volume);
        }
    }

    private static double distanceTo(WallSpec spec, Vec3 eye) {
        Vec3 center = new Vec3(
                (spec.min().getX() + spec.max().getX() + 1) / 2.0,
                (spec.min().getY() + spec.max().getY() + 1) / 2.0,
                (spec.min().getZ() + spec.max().getZ() + 1) / 2.0);
        return center.distanceTo(eye);
    }

    /** 返回是否成功；失败会退避几秒再试，避免每 tick 重试把内存/显存打爆 */
    private static boolean create(WallSpec spec) {
        VideoPlayer player = null;
        VideoTexture texture = null;
        try {
            Path media = MediaResolver.resolve(spec.source());
            player = VideoPlayer.open(media.toString(), VideosConfig.get().maxWidth, true, true);
            texture = new VideoTexture(textureId(spec), "videos:wall", player.width(), player.height());
            LIVE.put(spec.name(), new WallEntry(spec, player, texture));
            RETRY_AFTER.remove(spec.name());
            FAILED_ONCE.remove(spec.name());
            ExampleMod.LOGGER.info("videos: 视频墙 '{}' {}x{} 开始播放 {} (音频={}, {}x{})",
                    spec.name(), spec.width(), spec.height(), media.getFileName(),
                    player.hasAudio(), player.width(), player.height());
            return true;
        } catch (Throwable t) {
            if (player != null) {
                try {
                    player.close();
                } catch (Throwable ignored) {
                    // 关不掉就算了
                }
            }
            if (texture != null) {
                try {
                    texture.close();
                } catch (Throwable ignored) {
                    // 关不掉就算了
                }
            }
            RETRY_AFTER.put(spec.name(), System.currentTimeMillis() + RETRY_DELAY_MS);
            if (FAILED_ONCE.add(spec.name())) {
                ExampleMod.LOGGER.warn("videos: 视频墙 '{}' 打开 {} 失败（{} 秒后重试，只提示一次）: {}",
                        spec.name(), spec.source(), RETRY_DELAY_MS / 1000, t.toString());
            }
            return false;
        }
    }

    private static void close(String name) {
        WallEntry entry = LIVE.remove(name);
        if (entry != null) {
            entry.close();
        }
    }

    public static synchronized void closeAll() {
        for (WallEntry entry : LIVE.values()) {
            entry.close();
        }
        LIVE.clear();
        SCRUB_HOLD.clear();
    }
}
