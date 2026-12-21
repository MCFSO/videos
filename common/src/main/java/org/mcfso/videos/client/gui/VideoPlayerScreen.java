package org.mcfso.videos.client.gui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.client.ServerClock;
import org.mcfso.videos.client.ServerWalls;
import org.mcfso.videos.client.VideoFormat;
import org.mcfso.videos.client.VideosConfig;
import org.mcfso.videos.client.command.VideoCommandOps;
import org.mcfso.videos.client.wall.WallEntry;
import org.mcfso.videos.client.wall.WallRegistry;
import org.mcfso.videos.client.wall.WallSpec;
import org.mcfso.videos.net.RemoteWall;
import org.mcfso.videos.player.VideoPlayer;

/**
 * 视频播放器 GUI（Material Design 3）。
 *
 * <p>版式按 M3 的 modal dialog/sheet 来：{@code surfaceContainerHigh} 大圆角卡片 +
 * tonal elevation、type scale 标题、圆角视频 surface、M3 slider（4dp track + pill handle）、
 * filled tonal play FAB、standard icon buttons 和 8% hover state layer。</p>
 *
 * <p>交互：</p>
 * <ul>
 *   <li>V / Esc 关闭；V 是全局“打开播放器”的键</li>
 *   <li>F10 切换「预览拖动」模式：鼠标移到/拖动进度条时，预览区实时显示目标时刻的画面，
 *       进度条上方还会弹出带缩略图和时间码的预览气泡；松开鼠标即把进度条位置应用到墙上。
 *       再按一次 F10 退出预览模式。</li>
 *   <li>Space 播放/暂停，← / → 跳 ±5 秒，↑ / ↓ 音量 ±5%</li>
 * </ul>
 */
public final class VideoPlayerScreen extends Screen {
    private static final int BASE_W = 448;
    private static final int BASE_H = 322;

    private static final int PREVIEW_X = 20;
    private static final int PREVIEW_Y = 48;
    private static final int PREVIEW_W = 408;
    private static final int PREVIEW_H = 178;
    private static final int PREVIEW_R = M3.SHAPE_LARGE;

    private static final int TRACK_X = 24;
    private static final int TRACK_Y = 254;
    private static final int TRACK_W = 400;
    private static final int TRACK_H = 4;
    private static final int TRACK_CY = TRACK_Y + TRACK_H / 2;

    private static final int LABEL_Y = 232;
    private static final int SLIDER_HIT_Y0 = 238;
    private static final int SLIDER_HIT_Y1 = 272;

    private static final int PLAY_CX = 90;
    private static final int PLAY_CY = 290;
    private static final int PLAY_R = 22;
    private static final int BACK_CX = 42;
    private static final int FWD_CX = 138;
    private static final int SKIP_CY = 290;

    private static final int VOL_TRACK_X = 286;
    private static final int VOL_TRACK_W = 100;
    private static final int VOL_CY = 290;

    private static final int CLOSE_CX = 406;
    private static final int NEXT_CX = 372;
    private static final int PREV_CX = 310;
    private static final int TOP_CY = 28;
    private static final int COUNT_CX = 340;

    private static final long STEP_MICROS = 10_000_000L;
    private static final long KEY_SEEK_MICROS = 5_000_000L;

    private static final int BUBBLE_W = 152;
    private static final int BUBBLE_H = 104;

    private final Minecraft minecraft = Minecraft.getInstance();

    private GuiPreview preview;
    private String loadedSource;

    private record Target(String key, boolean remote, String displayName) {
    }

    private List<Target> targets = List.of();
    private String targetSignature = "";
    private String selectedKey;
    private boolean selectedRemote;
    private String selectedDisplayName;
    private boolean initialised;

    private boolean scrubMode;
    private boolean draggingSlider;
    private boolean draggingVolume;
    private long scrubPosMicros;
    private long pendingScrubMicros = -1L;
    private float scrubPointerX = TRACK_X + TRACK_W / 2f;
    private boolean mouseInsideSlider;
    private float logicalMouseX = -1000f;
    private float logicalMouseY = -1000f;

    private long positionBeforeScrub;
    private boolean selfPausedBeforeScrub;
    private boolean committedDuringScrub;

    private String flashMessage;
    private long flashUntil;

    public VideoPlayerScreen() {
        super(Component.literal("Videos Player"));
    }

    /* ============================== lifecycle ============================== */

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void ensureInitialised() {
        if (initialised) {
            return;
        }
        initialised = true;
        targets = collectTargets();
        targetSignature = signature(targets);
        Target pick = null;
        String last = VideoGuiKeys.lastKey();
        if (last != null) {
            for (Target target : targets) {
                if (target.key().equals(last)) {
                    pick = target;
                    break;
                }
            }
        }
        if (pick == null) {
            pick = nearestTarget(targets);
        }
        if (pick != null) {
            applyTarget(pick);
        }
    }

    private void applyTarget(Target target) {
        selectedKey = target.key();
        selectedRemote = target.remote();
        selectedDisplayName = target.displayName();
        VideoGuiKeys.remember(selectedKey);
        scrubMode = false;
        draggingSlider = false;
        draggingVolume = false;
        pendingScrubMicros = -1L;
        committedDuringScrub = false;
        flashMessage = null;
        openPreviewForSelection();
    }

    private void clearSelection() {
        selectedKey = null;
        selectedRemote = false;
        selectedDisplayName = null;
        scrubMode = false;
        draggingSlider = false;
        pendingScrubMicros = -1L;
        closePreview();
    }

    private void closePreview() {
        if (preview != null) {
            preview.close();
            preview = null;
        }
        loadedSource = null;
    }

    private void openPreviewForSelection() {
        closePreview();
        WallSpec spec = spec();
        if (spec == null) {
            return;
        }
        long startMicros = 0L;
        boolean paused = false;
        boolean loop = spec.loop();
        WallEntry local = localEntry();
        if (local != null) {
            VideoPlayer wallPlayer = local.player();
            startMicros = wallPlayer.positionMicros();
            paused = wallPlayer.isPaused();
            loop = wallPlayer.loop();
        } else if (selectedRemote) {
            paused = spec.paused();
            startMicros = timelineMicros(spec, 0L);
            loop = spec.loop();
        }
        GuiPreview guiPreview = new GuiPreview();
        guiPreview.open(spec.source(), VideosConfig.get().maxWidth, loop, startMicros, paused);
        preview = guiPreview;
        loadedSource = spec.source();
    }

    @Override
    public void tick() {
        super.tick();
        ensureInitialised();
        long now = System.currentTimeMillis();
        if (flashMessage != null && now > flashUntil) {
            flashMessage = null;
        }
        refreshTargets();
        if (selectedKey == null || spec() == null) {
            return;
        }
        if (preview == null || !Objects.equals(loadedSource, spec().source())) {
            openPreviewForSelection();
        }
        if (scrubMode) {
            flushPreviewSeek();
            mouseInsideSlider = isInsideSlider(logicalMouseX, logicalMouseY);
            if (mouseInsideSlider && draggingSlider && !draggingVolume) {
                // dragging 时已在 mouseDragged 里更新；这里兜底
                updateScrubFromPointer(logicalMouseX);
            }
        } else {
            followAuthority();
        }
    }

    private void refreshTargets() {
        List<Target> fresh = collectTargets();
        String freshSignature = signature(fresh);
        if (freshSignature.equals(targetSignature)) {
            return;
        }
        targets = fresh;
        targetSignature = freshSignature;
        if (selectedKey == null) {
            if (!targets.isEmpty()) {
                Target pick = nearestTarget(targets);
                if (pick != null) {
                    applyTarget(pick);
                }
            }
            return;
        }
        Target same = null;
        for (Target target : targets) {
            if (target.key().equals(selectedKey)) {
                same = target;
                break;
            }
        }
        if (same == null) {
            if (targets.isEmpty()) {
                clearSelection();
            } else {
                applyTarget(targets.get(0));
            }
        } else {
            selectedDisplayName = same.displayName();
        }
    }

    private List<Target> collectTargets() {
        if (minecraft.level == null) {
            return List.of();
        }
        ResourceKey<Level> dimension = minecraft.level.dimension();
        List<Target> list = new ArrayList<>();
        for (WallSpec spec : WallRegistry.specs()) {
            if (dimension.equals(spec.dimension())) {
                list.add(new Target(spec.name(), false, spec.name()));
            }
        }
        for (WallSpec spec : WallRegistry.remoteSpecs()) {
            if (dimension.equals(spec.dimension())) {
                String name = spec.name();
                try {
                    RemoteWall remote = ServerWalls.wall(Integer.parseInt(spec.name().substring(3)));
                    if (remote != null) {
                        name = remote.name();
                    }
                } catch (RuntimeException ignored) {
                    // 名字不是 srv<id> 的话就用 key
                }
                list.add(new Target(spec.name(), true, name));
            }
        }
        return list;
    }

    private static String signature(List<Target> list) {
        StringBuilder builder = new StringBuilder();
        for (Target target : list) {
            builder.append(target.key()).append('|').append(target.displayName()).append('\n');
        }
        return builder.toString();
    }

    private Target nearestTarget(List<Target> list) {
        if (list.isEmpty() || minecraft.player == null) {
            return null;
        }
        Vec3 eye = minecraft.player.getEyePosition();
        return list.stream()
                .filter(t -> WallRegistry.find(t.key()) != null)
                .min(Comparator.comparingDouble(t -> center(WallRegistry.find(t.key())).distanceTo(eye)))
                .orElse(list.get(0));
    }

    private static Vec3 center(WallSpec spec) {
        if (spec == null) {
            return Vec3.ZERO;
        }
        var min = spec.min();
        var max = spec.max();
        return new Vec3((min.getX() + max.getX() + 1) / 2.0, (min.getY() + max.getY() + 1) / 2.0,
                (min.getZ() + max.getZ() + 1) / 2.0);
    }

    private WallSpec spec() {
        return selectedKey == null ? null : WallRegistry.find(selectedKey);
    }

    private WallEntry localEntry() {
        if (selectedKey == null || selectedRemote) {
            return null;
        }
        return WallRegistry.liveEntry(selectedKey);
    }

    private WallEntry anyEntry() {
        return selectedKey == null ? null : WallRegistry.liveEntry(selectedKey);
    }

    @Override
    public void removed() {
        disposePreview();
        super.removed();
    }

    @Override
    public void onClose() {
        disposePreview();
        super.onClose();
    }

    private void disposePreview() {
        closePreview();
    }

    /* ============================== playback model ============================== */

    private long durationMicros() {
        if (preview == null || !preview.isReady()) {
            return 0L;
        }
        return preview.player().durationMicros();
    }

    /** 服务器时间轴 → 应该播到的位置（毫秒精度，和 PlaybackSync 保持一致） */
    private static long timelineMicros(WallSpec spec, long durationMicros) {
        if (spec.paused()) {
            long ms = Math.max(0L, spec.pausedPositionMillis());
            return ms * 1000L;
        }
        long ms = Math.max(0L, ServerClock.now() - spec.startedAtMillis());
        long durMs = durationMicros / 1000L;
        if (durMs > 0L) {
            if (spec.loop()) {
                ms %= durMs;
            } else if (ms >= durMs) {
                ms = durMs - 1L;
            }
        }
        return ms * 1000L;
    }

    private long authorityPositionMicros() {
        long duration = durationMicros();
        if (selectedRemote) {
            WallSpec spec = spec();
            return spec == null ? 0L : timelineMicros(spec, duration);
        }
        WallEntry entry = localEntry();
        if (entry != null) {
            return clamp(entry.player().positionMicros(), 0L, duration);
        }
        if (preview != null && preview.isReady()) {
            return clamp(preview.player().positionMicros(), 0L, duration);
        }
        return 0L;
    }

    private static long clamp(long value, long min, long max) {
        if (max > 0 && value > max) {
            return max;
        }
        return Math.max(min, value);
    }

    private long displayPositionMicros() {
        if (scrubMode) {
            return scrubPosMicros;
        }
        return authorityPositionMicros();
    }

    private boolean isPlaying() {
        if (selectedRemote) {
            WallSpec spec = spec();
            return spec != null && !spec.paused();
        }
        WallEntry entry = localEntry();
        if (entry != null) {
            return !entry.player().isPaused();
        }
        if (scrubMode) {
            return !selfPausedBeforeScrub;
        }
        if (preview != null && preview.isReady()) {
            return !preview.player().isPaused();
        }
        return false;
    }

    private void togglePlay() {
        if (selectedRemote) {
            WallSpec spec = spec();
            if (spec == null) {
                return;
            }
            sendCommand("videosrv " + (spec.paused() ? "resume " : "pause ") + selectedDisplayName);
        } else {
            WallEntry entry = localEntry();
            if (entry != null) {
                entry.player().togglePaused();
            } else if (preview != null && preview.isReady()) {
                if (scrubMode) {
                    selfPausedBeforeScrub = !selfPausedBeforeScrub;
                } else {
                    preview.player().togglePaused();
                }
            }
        }
    }

    private void seekRelative(long deltaMicros) {
        seekTo(authorityPositionMicros() + deltaMicros);
    }

    /** 把进度应用到“权威播放器”（本地墙的播放器 / 服务器时间轴 / 无墙时的预览播放器） */
    private void seekTo(long targetMicros) {
        long duration = durationMicros();
        long target = clamp(targetMicros, 0L, duration > 0 ? duration - 1L : Long.MAX_VALUE);
        if (selectedRemote) {
            sendCommand("videosrv seek " + selectedDisplayName + " "
                    + String.format(Locale.ROOT, "%.3f", target / 1_000_000.0));
        } else {
            WallEntry entry = localEntry();
            if (entry != null) {
                entry.player().seek(target);
            } else if (preview != null && preview.isReady()) {
                preview.player().seek(target);
            }
        }
    }

    private void sendCommand(String command) {
        if (minecraft.player == null) {
            return;
        }
        try {
            minecraft.player.connection.sendCommand(command);
            ExampleMod.LOGGER.debug("videos: GUI -> /{}", command);
        } catch (Throwable t) {
            ExampleMod.LOGGER.warn("videos: GUI 命令发送失败 /{}: {}", command, t.toString());
        }
    }

    /** 跟着权威播放器走：位置漂了才 seek，暂停状态 / 循环跟着变 */
    private void followAuthority() {
        if (preview == null || !preview.isReady()) {
            return;
        }
        VideoPlayer pv = preview.player();
        if (selectedRemote) {
            WallSpec spec = spec();
            if (spec == null) {
                return;
            }
            long tolerance = spec.paused() ? 25_000L : 350_000L;
            syncPreview(pv, spec.paused(), timelineMicros(spec, pv.durationMicros()), spec.loop(), tolerance);
            return;
        }
        WallEntry entry = localEntry();
        if (entry == null) {
            return;
        }
        VideoPlayer wall = entry.player();
        long tolerance = wall.isPaused() ? 25_000L : 350_000L;
        syncPreview(pv, wall.isPaused(), wall.positionMicros(), wall.loop(), tolerance);
    }

    private static void syncPreview(VideoPlayer pv, boolean paused, long desiredMicros, boolean loop, long tolerance) {
        if (pv.loop() != loop) {
            pv.setLoop(loop);
        }
        if (paused) {
            if (!pv.isPaused()) {
                pv.setPaused(true);
            }
            long current = pv.positionMicros();
            if (Math.abs(current - desiredMicros) > tolerance) {
                pv.seek(desiredMicros);
            }
        } else {
            if (pv.isPaused()) {
                pv.setPaused(false);
            }
            long current = pv.positionMicros();
            if (Math.abs(current - desiredMicros) > tolerance) {
                pv.seek(desiredMicros);
            }
        }
    }

    /* ============================== scrub / preview ============================== */

    private void toggleScrub() {
        if (scrubMode) {
            exitScrub();
        } else {
            enterScrub();
        }
    }

    private void enterScrub() {
        if (preview == null || !preview.isReady()) {
            flash("预览还在载入…");
            return;
        }
        long start = authorityPositionMicros();
        boolean selfPaused = preview.player().isPaused();
        scrubMode = true;
        positionBeforeScrub = start;
        selfPausedBeforeScrub = selfPaused;
        committedDuringScrub = false;
        pendingScrubMicros = -1L;
        scrubPosMicros = start;
        scrubPointerX = pointerXFor(start);
        preview.player().setPaused(true);
        preview.player().previewSeek(start);
        mouseInsideSlider = isInsideSlider(logicalMouseX, logicalMouseY);
        if (mouseInsideSlider) {
            updateScrubFromPointer(logicalMouseX);
        }
    }

    private void exitScrub() {
        scrubMode = false;
        draggingSlider = false;
        pendingScrubMicros = -1L;
        mouseInsideSlider = false;
        if (preview == null || !preview.isReady()) {
            committedDuringScrub = false;
            return;
        }
        WallEntry entry = localEntry();
        if (entry == null) {
            // 自己就是权威：按进入前的状态恢复；没提交过就回到原来的位置
            if (!committedDuringScrub) {
                preview.player().seek(positionBeforeScrub);
            }
            preview.player().setPaused(selfPausedBeforeScrub);
        }
        committedDuringScrub = false;
    }

    private void flushPreviewSeek() {
        if (pendingScrubMicros < 0L || preview == null || !preview.isReady()) {
            return;
        }
        preview.player().previewSeek(pendingScrubMicros);
        pendingScrubMicros = -1L;
    }

    private boolean isInsideSlider(float x, float y) {
        return x >= 14f && x <= 434f && y >= SLIDER_HIT_Y0 && y <= SLIDER_HIT_Y1;
    }

    private float pointerXFor(long micros) {
        long duration = durationMicros();
        float ratio = duration > 0 ? (float) ((double) micros / duration) : 0f;
        return TRACK_X + Math.max(0f, Math.min(1f, ratio)) * TRACK_W;
    }

    private void updateScrubFromPointer(double pointerX) {
        long duration = durationMicros();
        if (duration <= 0L) {
            return;
        }
        float ratio = (float) ((pointerX - TRACK_X) / TRACK_W);
        ratio = Math.max(0f, Math.min(1f, ratio));
        long target = (long) (ratio * duration);
        target = clamp(target, 0L, duration - 1L);
        if (target == scrubPosMicros && pendingScrubMicros < 0L) {
            return;
        }
        scrubPosMicros = target;
        pendingScrubMicros = target;
        scrubPointerX = TRACK_X + ratio * TRACK_W;
    }

    private void commitScrub() {
        committedDuringScrub = true;
        seekTo(scrubPosMicros);
        flash("已跳转到 " + VideoFormat.time(scrubPosMicros));
    }

    private void flash(String message) {
        flashMessage = message;
        flashUntil = System.currentTimeMillis() + 1600L;
    }

    /* ============================== volume ============================== */

    private float currentVolume() {
        if (selectedKey == null) {
            return 1f;
        }
        Float override = WallRegistry.volumeOverride(selectedKey);
        if (override != null) {
            return override;
        }
        WallEntry entry = anyEntry();
        if (entry != null && entry.appliedVolume() >= 0f) {
            return entry.appliedVolume();
        }
        return 1f;
    }

    private void setVolume(float value) {
        if (selectedKey == null) {
            return;
        }
        WallRegistry.setVolumeOverride(selectedKey, Math.max(0f, Math.min(1f, value)));
    }

    private void updateVolumeFromPointer(double pointerX) {
        setVolume((float) ((pointerX - VOL_TRACK_X) / VOL_TRACK_W));
    }

    private void adjustVolume(float delta) {
        setVolume(currentVolume() + delta);
    }

    /* ============================== input ============================== */

    private Layout layout() {
        return Layout.of(width, height);
    }

    private float toLogicalX(double screenX) {
        Layout l = layout();
        return (float) ((screenX - l.ox) / l.scale);
    }

    private float toLogicalY(double screenY) {
        Layout l = layout();
        return (float) ((screenY - l.oy) / l.scale);
    }

    private static boolean inside(float x, float y, float x0, float y0, float x1, float y1) {
        return x >= x0 && x <= x1 && y >= y0 && y <= y1;
    }

    private static boolean insideCircle(float x, float y, float cx, float cy, float radius) {
        float dx = x - cx;
        float dy = y - cy;
        return dx * dx + dy * dy <= radius * radius;
    }

    private boolean hoverClose(float x, float y) {
        return inside(x, y, CLOSE_CX - 16, TOP_CY - 16, CLOSE_CX + 16, TOP_CY + 16);
    }

    private boolean hoverPrev(float x, float y) {
        return targets.size() > 1 && inside(x, y, PREV_CX - 16, TOP_CY - 16, PREV_CX + 16, TOP_CY + 16);
    }

    private boolean hoverNext(float x, float y) {
        return targets.size() > 1 && inside(x, y, NEXT_CX - 16, TOP_CY - 16, NEXT_CX + 16, TOP_CY + 16);
    }

    private boolean hoverPlay(float x, float y) {
        return insideCircle(x, y, PLAY_CX, PLAY_CY, PLAY_R + 2);
    }

    private boolean hoverBack(float x, float y) {
        return inside(x, y, BACK_CX - 18, SKIP_CY - 18, BACK_CX + 18, SKIP_CY + 18);
    }

    private boolean hoverFwd(float x, float y) {
        return inside(x, y, FWD_CX - 18, SKIP_CY - 18, FWD_CX + 18, SKIP_CY + 18);
    }

    private boolean hoverVolumeTrack(float x, float y) {
        return inside(x, y, VOL_TRACK_X - 10, VOL_CY - 16, VOL_TRACK_X + VOL_TRACK_W + 10, VOL_CY + 16);
    }

    private void cycleTarget(int direction) {
        if (targets.size() <= 1) {
            return;
        }
        int index = 0;
        for (int i = 0; i < targets.size(); i++) {
            if (targets.get(i).key().equals(selectedKey)) {
                index = i;
                break;
            }
        }
        int next = Math.floorMod(index + direction, targets.size());
        applyTarget(targets.get(next));
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        logicalMouseX = toLogicalX(mouseX);
        logicalMouseY = toLogicalY(mouseY);
        mouseInsideSlider = scrubMode && isInsideSlider(logicalMouseX, logicalMouseY)
                && selectedKey != null && !targets.isEmpty();
        if (scrubMode && (mouseInsideSlider || draggingSlider) && !draggingVolume) {
            updateScrubFromPointer(logicalMouseX);
        }
        super.mouseMoved(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        ensureInitialised();
        if (event.button() != 0) {
            return super.mouseClicked(event, doubleClick);
        }
        float x = toLogicalX(event.x());
        float y = toLogicalY(event.y());
        logicalMouseX = x;
        logicalMouseY = y;
        if (hoverClose(x, y)) {
            onClose();
            return true;
        }
        if (selectedKey != null) {
            if (hoverPrev(x, y)) {
                cycleTarget(-1);
                return true;
            }
            if (hoverNext(x, y)) {
                cycleTarget(1);
                return true;
            }
            if (isInsideSlider(x, y)) {
                if (scrubMode) {
                    draggingSlider = true;
                    updateScrubFromPointer(x);
                    if (preview != null && preview.isReady()) {
                        preview.player().previewSeek(scrubPosMicros);
                        pendingScrubMicros = -1L;
                    }
                } else {
                    flash("按 F10 开启预览拖动");
                }
                return true;
            }
            if (hoverVolumeTrack(x, y)) {
                draggingVolume = true;
                updateVolumeFromPointer(x);
                return true;
            }
            if (hoverPlay(x, y)) {
                togglePlay();
                return true;
            }
            if (hoverBack(x, y)) {
                seekRelative(-STEP_MICROS);
                return true;
            }
            if (hoverFwd(x, y)) {
                seekRelative(STEP_MICROS);
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        float x = toLogicalX(event.x());
        float y = toLogicalY(event.y());
        logicalMouseX = x;
        logicalMouseY = y;
        if (draggingSlider) {
            updateScrubFromPointer(x);
            return true;
        }
        if (draggingVolume) {
            updateVolumeFromPointer(x);
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingSlider) {
            draggingSlider = false;
            if (scrubMode) {
                commitScrub();
            }
            return true;
        }
        if (draggingVolume) {
            draggingVolume = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        ensureInitialised();
        if (VideoGuiKeys.OPEN_PLAYER.matches(event)) {
            onClose();
            return true;
        }
        if (VideoGuiKeys.SCRUB_PREVIEW.matches(event)) {
            toggleScrub();
            return true;
        }
        InputConstants.Key key = InputConstants.getKey(event);
        int code = key.getValue();
        if (code == InputConstants.KEY_SPACE) {
            togglePlay();
            return true;
        }
        if (code == InputConstants.KEY_LEFT) {
            seekRelative(-KEY_SEEK_MICROS);
            return true;
        }
        if (code == InputConstants.KEY_RIGHT) {
            seekRelative(KEY_SEEK_MICROS);
            return true;
        }
        if (code == InputConstants.KEY_UP) {
            adjustVolume(0.05f);
            return true;
        }
        if (code == InputConstants.KEY_DOWN) {
            adjustVolume(-0.05f);
            return true;
        }
        return super.keyPressed(event);
    }

    /* ============================== rendering ============================== */

    private static final class Layout {
        final float scale;
        final float ox;
        final float oy;

        private Layout(float scale, float ox, float oy) {
            this.scale = scale;
            this.ox = ox;
            this.oy = oy;
        }

        static Layout of(int width, int height) {
            float scale = Math.min((width - 16f) / BASE_W, (height - 16f) / BASE_H);
            scale = Math.max(0.35f, Math.min(scale, 2.4f));
            float ox = (width - BASE_W * scale) / 2f;
            float oy = (height - BASE_H * scale) / 2f;
            return new Layout(scale, ox, oy);
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        // M3 scrim：深色、微渐变（不用默认菜单背景 / 模糊）
        g.fillGradient(0, 0, width, height, 0xC2141218, 0xDB141218);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        ensureInitialised();
        Layout l = layout();
        float x = (float) ((mouseX - l.ox) / l.scale);
        float y = (float) ((mouseY - l.oy) / l.scale);
        if (logicalMouseX < -500f) {
            // 第一帧还没收到 mouseMoved 时，用引擎给的鼠标位置兜底；之后以 mouseMoved 为准
            logicalMouseX = x;
            logicalMouseY = y;
        }
        if (preview != null) {
            preview.upload();
        }
        g.pose().pushMatrix();
        g.pose().translate(l.ox, l.oy);
        g.pose().scale(l.scale, l.scale);
        draw(g, x, y);
        g.pose().popMatrix();
    }

    private void draw(GuiGraphicsExtractor g, float mx, float my) {
        Font font = minecraft.font;
        long now = System.nanoTime();
        float seconds = now / 1_000_000_000f;

        UiDraw.shadow(g, 0, 0, BASE_W, BASE_H, M3.SHAPE_EXTRA_LARGE);
        UiDraw.roundRect(g, 0, 0, BASE_W, BASE_H, M3.SHAPE_EXTRA_LARGE, M3.SURFACE_CONTAINER_HIGH);

        drawCloseButton(g, mx, my);

        if (selectedKey == null || targets.isEmpty()) {
            drawEmptyState(g, font);
            return;
        }

        WallSpec spec = spec();
        String title = spec == null ? "—" : VideoCommandOps.fileName(spec.source());
        if (title == null || title.isEmpty()) {
            title = spec == null ? "—" : spec.source();
        }
        title = UiDraw.fit(font, title, 252f, 1.35f);
        UiDraw.textWithSoftShadow(g, font, title, 24, 13, M3.ON_SURFACE, 1.35f);

        String subtitle = "视频墙 · " + selectedDisplayName;
        if (preview != null && preview.isReady()) {
            VideoPlayer pv = preview.player();
            subtitle += "  ·  " + pv.width() + "×" + pv.height();
        }
        subtitle = UiDraw.fit(font, subtitle, 252f, 1f);
        UiDraw.text(g, font, subtitle, 24, 31, M3.ON_SURFACE_VARIANT, 1f);

        drawWallSwitcher(g, font, mx, my);
        drawPreview(g, font, mx, my, seconds);

        boolean ready = preview != null && preview.isReady();
        long duration = durationMicros();
        long position = displayPositionMicros();

        drawTimelineLabels(g, font, position, duration, ready);
        drawSlider(g, mx, my, position, duration);

        drawTransport(g, mx, my, ready);
        drawVolume(g, font, mx, my);

        if (shouldShowBubble(mx, my, ready)) {
            drawPreviewBubble(g, font, mx, my);
        }
    }

    private void drawCloseButton(GuiGraphicsExtractor g, float mx, float my) {
        boolean hover = hoverClose(mx, my);
        if (hover) {
            UiDraw.circle(g, CLOSE_CX, TOP_CY, 17, M3.alpha(M3.ON_SURFACE, M3.STATE_HOVER));
        }
        UiDraw.closeIcon(g, CLOSE_CX, TOP_CY, 12, M3.ON_SURFACE_VARIANT);
    }

    private void drawWallSwitcher(GuiGraphicsExtractor g, Font font, float mx, float my) {
        boolean multi = targets.size() > 1;
        int iconColor = multi ? M3.ON_SURFACE_VARIANT : M3.alpha(M3.ON_SURFACE_VARIANT, M3.DISABLED_CONTENT);
        if (hoverPrev(mx, my)) {
            UiDraw.circle(g, PREV_CX, TOP_CY, 16, M3.alpha(M3.ON_SURFACE, M3.STATE_HOVER));
        }
        if (hoverNext(mx, my)) {
            UiDraw.circle(g, NEXT_CX, TOP_CY, 16, M3.alpha(M3.ON_SURFACE, M3.STATE_HOVER));
        }
        UiDraw.chevronIcon(g, PREV_CX, TOP_CY, 12, true, iconColor);
        UiDraw.chevronIcon(g, NEXT_CX, TOP_CY, 12, false, iconColor);

        int index = 0;
        for (int i = 0; i < targets.size(); i++) {
            if (targets.get(i).key().equals(selectedKey)) {
                index = i;
                break;
            }
        }
        String count = (index + 1) + "/" + targets.size();
        int w = font.width(count);
        UiDraw.text(g, font, count, COUNT_CX - w / 2f, TOP_CY - 4.5f, M3.ON_SURFACE_VARIANT, 1f);
    }

    private void drawPreview(GuiGraphicsExtractor g, Font font, float mx, float my, float seconds) {
        UiDraw.roundRect(g, PREVIEW_X, PREVIEW_Y, PREVIEW_W, PREVIEW_H, PREVIEW_R, M3.SURFACE_CONTAINER_LOWEST);

        if (preview == null || preview.isLoading()) {
            int cx = PREVIEW_X + PREVIEW_W / 2;
            int cy = PREVIEW_Y + PREVIEW_H / 2 - 8;
            UiDraw.spinner(g, cx, cy, 14, seconds, M3.PRIMARY);
            String text = "正在载入预览…";
            int w = font.width(text);
            UiDraw.text(g, font, text, cx - w / 2f, cy + 26, M3.ON_SURFACE_VARIANT, 1f);
        } else if (preview.error() != null) {
            int cx = PREVIEW_X + PREVIEW_W / 2;
            int cy = PREVIEW_Y + PREVIEW_H / 2 - 14;
            UiDraw.circle(g, cx, cy, 16, M3.ERROR_CONTAINER);
            UiDraw.closeIcon(g, cx, cy, 12, M3.ON_ERROR_CONTAINER);
            String headline = "预览加载失败";
            UiDraw.text(g, font, headline, cx - font.width(headline) / 2f, cy + 24, M3.ERROR, 1f);
            String detail = UiDraw.fit(font, preview.error(), PREVIEW_W - 40, 1f);
            UiDraw.text(g, font, detail, cx - font.width(detail) / 2f, cy + 38, M3.ON_SURFACE_VARIANT, 1f);
        } else if (preview.isReady()) {
            VideoPlayer pv = preview.player();
            float fit = Math.min(PREVIEW_W / (float) pv.width(), PREVIEW_H / (float) pv.height());
            int dw = Math.max(1, (int) Math.floor(pv.width() * fit));
            int dh = Math.max(1, (int) Math.floor(pv.height() * fit));
            int dx = PREVIEW_X + (PREVIEW_W - dw) / 2;
            int dy = PREVIEW_Y + (PREVIEW_H - dh) / 2;
            UiDraw.roundRect(g, dx, dy, dw, dh, M3.SHAPE_MEDIUM, M3.SURFACE_CONTAINER_LOWEST);
            g.blit(preview.texture().view(), preview.texture().sampler(), dx, dy, dx + dw, dy + dh, 0f, 1f, 0f, 1f);
            UiDraw.maskCorners(g, dx, dy, dw, dh, M3.SHAPE_MEDIUM, M3.SURFACE_CONTAINER_LOWEST);
        }

        if (scrubMode && preview != null && preview.isReady()) {
            String chip = "预览 " + VideoFormat.time(scrubPosMicros);
            int w = font.width(chip) + 16;
            int x = PREVIEW_X + 10;
            int y = PREVIEW_Y + 10;
            UiDraw.roundRect(g, x, y, w, 18, 9, M3.TERTIARY_CONTAINER);
            UiDraw.text(g, font, chip, x + 8, y + 4.5f, M3.ON_TERTIARY_CONTAINER, 1f);
        }
    }

    private void drawTimelineLabels(GuiGraphicsExtractor g, Font font, long position, long duration, boolean ready) {
        String current = VideoFormat.time(position);
        String total = VideoFormat.time(duration);
        int trackRight = TRACK_X + TRACK_W;
        UiDraw.text(g, font, current, TRACK_X, LABEL_Y, scrubMode ? M3.TERTIARY : M3.ON_SURFACE_VARIANT, 1f);
        UiDraw.text(g, font, total, trackRight - font.width(total), LABEL_Y, M3.ON_SURFACE_VARIANT, 1f);

        String center;
        int centerColor;
        long now = System.currentTimeMillis();
        if (flashMessage != null && now < flashUntil) {
            center = flashMessage;
            centerColor = M3.PRIMARY;
        } else if (scrubMode) {
            center = "预览模式 · 拖动进度条，松开应用";
            centerColor = M3.TERTIARY;
        } else if (!ready) {
            center = "";
            centerColor = M3.ON_SURFACE_VARIANT;
        } else {
            center = (isPlaying() ? "播放中" : "已暂停") + " · 按 F10 拖动进度条预览";
            centerColor = M3.ON_SURFACE_VARIANT;
        }
        if (!center.isEmpty()) {
            String shown = UiDraw.fit(font, center, 272f, 1f);
            UiDraw.text(g, font, shown, BASE_W / 2f - font.width(shown) / 2f, LABEL_Y, centerColor, 1f);
        }
    }

    private void drawSlider(GuiGraphicsExtractor g, float mx, float my, long position, long duration) {
        boolean ready = duration > 0L;
        float ratio = ready ? Math.max(0f, Math.min(1f, (float) ((double) position / (double) duration))) : 0f;
        float hx = TRACK_X + ratio * TRACK_W;
        int accent = scrubMode ? M3.TERTIARY : M3.PRIMARY;

        UiDraw.roundRect(g, TRACK_X, TRACK_Y, TRACK_W, TRACK_H, TRACK_H / 2, M3.OUTLINE_VARIANT);
        if (ratio > 0f) {
            UiDraw.roundRect(g, TRACK_X, TRACK_Y, Math.max(TRACK_H, Math.round(hx) - TRACK_X), TRACK_H,
                    TRACK_H / 2, accent);
        }

        boolean hover = scrubMode && (mouseInsideSlider || draggingSlider);
        if (hover) {
            UiDraw.circle(g, Math.round(hx), TRACK_CY, 15, M3.alpha(accent, 0.14f));
        }
        int handleH = hover ? 36 : 28;
        UiDraw.roundRect(g, Math.round(hx) - 2, TRACK_CY - handleH / 2, 4, handleH, 2, accent);

        if (scrubMode) {
            // 正在预览的目标位置在轨道上也有一个小圆点（slider handle 已跟着走）
            UiDraw.circle(g, Math.round(hx), TRACK_CY, 3, M3.alpha(M3.ON_TERTIARY, 0.9f));
        }
    }

    private void drawTransport(GuiGraphicsExtractor g, float mx, float my, boolean ready) {
        int iconColor = ready ? M3.ON_SURFACE : M3.alpha(M3.ON_SURFACE, M3.DISABLED_CONTENT);

        if (hoverBack(mx, my) && ready) {
            UiDraw.circle(g, BACK_CX, SKIP_CY, 18, M3.alpha(M3.ON_SURFACE, M3.STATE_HOVER));
        }
        if (hoverFwd(mx, my) && ready) {
            UiDraw.circle(g, FWD_CX, SKIP_CY, 18, M3.alpha(M3.ON_SURFACE, M3.STATE_HOVER));
        }
        UiDraw.skipIcon(g, BACK_CX, SKIP_CY, 14, false, iconColor);
        UiDraw.skipIcon(g, FWD_CX, SKIP_CY, 14, true, iconColor);

        boolean playHover = hoverPlay(mx, my) && ready;
        int fabColor = playHover
                ? M3.layer(M3.PRIMARY_CONTAINER, M3.ON_PRIMARY_CONTAINER, M3.STATE_HOVER)
                : M3.PRIMARY_CONTAINER;
        if (!ready) {
            fabColor = M3.alpha(M3.PRIMARY_CONTAINER, 0.6f);
        }
        UiDraw.circle(g, PLAY_CX, PLAY_CY + 1, PLAY_R + 1, 0x30000000);
        UiDraw.circle(g, PLAY_CX, PLAY_CY, PLAY_R, fabColor);
        int fabIcon = ready ? M3.ON_PRIMARY_CONTAINER : M3.alpha(M3.ON_PRIMARY_CONTAINER, M3.DISABLED_CONTENT);
        if (isPlaying()) {
            UiDraw.pauseIcon(g, PLAY_CX, PLAY_CY, 16, fabIcon);
        } else {
            UiDraw.playIcon(g, PLAY_CX + 1, PLAY_CY, 18, fabIcon);
        }
    }

    private void drawVolume(GuiGraphicsExtractor g, Font font, float mx, float my) {
        float volume = currentVolume();
        int labelColor = M3.ON_SURFACE_VARIANT;
        String label = "音量";
        UiDraw.text(g, font, label, 260, VOL_CY - 4.5f, labelColor, 1f);

        UiDraw.roundRect(g, VOL_TRACK_X, VOL_CY - 2, VOL_TRACK_W, 4, 2, M3.OUTLINE_VARIANT);
        int fillW = Math.round(VOL_TRACK_W * volume);
        if (fillW > 0) {
            UiDraw.roundRect(g, VOL_TRACK_X, VOL_CY - 2, Math.max(4, fillW), 4, 2, M3.PRIMARY);
        }
        boolean hover = draggingVolume || hoverVolumeTrack(mx, my);
        int hx = VOL_TRACK_X + fillW;
        if (hover) {
            UiDraw.circle(g, hx, VOL_CY, 11, M3.alpha(M3.PRIMARY, 0.14f));
        }
        UiDraw.roundRect(g, hx - 2, VOL_CY - (hover ? 10 : 8), 4, hover ? 20 : 16, 2, M3.PRIMARY);

        String percent = Math.round(volume * 100f) + "%";
        int w = font.width(percent);
        UiDraw.text(g, font, percent, TRACK_X + TRACK_W - w, VOL_CY - 4.5f, M3.ON_SURFACE_VARIANT, 1f);
    }

    private boolean shouldShowBubble(float mx, float my, boolean ready) {
        if (!scrubMode || !ready || preview == null || !preview.isReady()) {
            return false;
        }
        return draggingSlider || (mouseInsideSlider && !draggingVolume);
    }

    private void drawPreviewBubble(GuiGraphicsExtractor g, Font font, float mx, float my) {
        VideoPlayer pv = preview.player();
        int bx = Math.round(Math.max(12f, Math.min(BASE_W - 12f - BUBBLE_W, scrubPointerX - BUBBLE_W / 2f)));
        int by = LABEL_Y - 8 - BUBBLE_H;

        UiDraw.shadow(g, bx, by, BUBBLE_W, BUBBLE_H, M3.SHAPE_MEDIUM);
        UiDraw.roundRect(g, bx, by, BUBBLE_W, BUBBLE_H, M3.SHAPE_MEDIUM, M3.SURFACE_CONTAINER_HIGHEST);

        int tx = bx + 4;
        int ty = by + 4;
        int tw = BUBBLE_W - 8;
        int th = BUBBLE_H - 23;
        UiDraw.roundRect(g, tx, ty, tw, th, M3.SHAPE_SMALL, M3.SURFACE_CONTAINER_LOWEST);
        float fit = Math.min(tw / (float) pv.width(), th / (float) pv.height());
        int dw = Math.max(1, (int) Math.floor(pv.width() * fit));
        int dh = Math.max(1, (int) Math.floor(pv.height() * fit));
        int dx = tx + (tw - dw) / 2;
        int dy = ty + (th - dh) / 2;
        g.blit(preview.texture().view(), preview.texture().sampler(), dx, dy, dx + dw, dy + dh, 0f, 1f, 0f, 1f);
        UiDraw.maskCorners(g, dx, dy, dw, dh, M3.SHAPE_SMALL, M3.SURFACE_CONTAINER_LOWEST);

        String time = VideoFormat.time(scrubPosMicros);
        int w = font.width(time);
        UiDraw.text(g, font, time, bx + BUBBLE_W / 2f - w / 2f, by + BUBBLE_H - 16, M3.ON_SURFACE, 1f);
    }

    private void drawEmptyState(GuiGraphicsExtractor g, Font font) {
        UiDraw.textWithSoftShadow(g, font, "播放器", 24, 13, M3.ON_SURFACE, 1.35f);
        UiDraw.text(g, font, "还没有可用的视频墙", 24, 31, M3.ON_SURFACE_VARIANT, 1f);

        int cx = BASE_W / 2;
        int cy = 142;
        UiDraw.circle(g, cx, cy, 46, M3.SECONDARY_CONTAINER);
        UiDraw.playIcon(g, cx + 4, cy, 30, M3.ON_SECONDARY_CONTAINER);

        String headline = "还没有视频墙";
        UiDraw.text(g, font, headline, cx - font.width(headline) / 2f, 202, M3.ON_SURFACE, 1f);

        String line1 = "准星对着方块，输入 /videos create <名字> <宽> <高> <媒体>";
        line1 = UiDraw.fit(font, line1, BASE_W - 48, 1f);
        UiDraw.text(g, font, line1, cx - font.width(line1) / 2f, 218, M3.ON_SURFACE_VARIANT, 1f);
        String line2 = "服务器墙用 /videosrv create … 建好后所有人都能看到";
        UiDraw.text(g, font, line2, cx - font.width(line2) / 2f, 232, M3.ON_SURFACE_VARIANT, 1f);

        String hint = "按 V / Esc 关闭";
        UiDraw.text(g, font, hint, cx - font.width(hint) / 2f, 284, M3.OUTLINE, 1f);
    }
}
