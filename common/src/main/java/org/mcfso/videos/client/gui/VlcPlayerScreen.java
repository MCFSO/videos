package org.mcfso.videos.client.gui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.client.MediaResolver;
import org.mcfso.videos.client.ServerWalls;
import org.mcfso.videos.client.VideoFormat;
import org.mcfso.videos.client.command.VideoCommandOps;
import org.mcfso.videos.client.wall.WallEntry;
import org.mcfso.videos.client.wall.WallRegistry;
import org.mcfso.videos.client.wall.WallSpec;
import org.mcfso.videos.net.RemoteWall;
import org.mcfso.videos.player.VideoPlayer;

/**
 * V 打开的 VLC 风格主界面：媒体库（游戏目录 videos/ 下的本地文件）、已存在的视频墙、
 * 输出区域和传输控制。**真正的画面始终在方块面上**；这里不放第二块视频预览，只做本地播放器式的选片、选区域、播放/音量/进度。
 *
 * <p>新建播放：点「选择区域」→ 在世界里用准星左键两个对角方块（右键撤销、V 取消）→
 * 自动回到这个窗口 → 在播放列表里点一个视频 → 点「开始播放」/双击视频 → 区域上开播。
 * 也可以点「网络串流」在右下方输入 http(s) 直链后按 Enter。</p>
 */
public final class VlcPlayerScreen extends Screen {
    private static final int W = 560;
    private static final int H = 320;

    private static final int TITLE_H = 24;
    private static final int MENU_Y = 24;
    private static final int MENU_H = 18;
    private static final int TOOL_Y = 42;
    private static final int TOOL_H = 36;
    private static final int TOOL_CY = 60;
    private static final int SEEK_ROW_Y = 78;
    private static final int SEEK_CY = 88;
    private static final int SEEK_X = 54;
    private static final int SEEK_W = 440;
    private static final int CONTENT_Y = 102;
    private static final int CONTENT_BOTTOM = 292;
    private static final int STATUS_Y = 294;

    private static final int SIDE_X = 8;
    private static final int SIDE_W = 180;
    private static final int SIDE_TABS_Y = 102;
    private static final int SIDE_TAB_H = 20;
    private static final int LIST_Y = 128;
    private static final int LIST_BOTTOM = 290;
    private static final int ROW_H = 22;
    private static final int VISIBLE_ROWS = 7;
    private static final int RIGHT_X = 196;
    private static final int RIGHT_W = 356;
    private static final int RIGHT_Y = 102;
    private static final int RIGHT_H = 190;

    private static final int BTN_SELECT_X = 122;
    private static final int BTN_SELECT_W = 88;
    private static final int BTN_STREAM_X = 216;
    private static final int BTN_STREAM_W = 70;
    private static final int BTN_QUICK_X = 300;
    private static final int BTN_QUICK_W = 94;
    private static final int BTN_Y = 48;
    private static final int BTN_H = 24;
    private static final int VOL_ICON_CX = 468;
    private static final int VOL_X = 484;
    private static final int VOL_W = 56;

    private static final int URL_X = 206;
    private static final int URL_Y = 270;
    private static final int URL_W = 336;
    private static final int URL_H = 16;

    private static final int PANE_CX = RIGHT_X + RIGHT_W / 2;
    private static final int PENDING_BTN_X = PANE_CX - 58;
    private static final int PENDING_BTN_Y = 212;
    private static final int PENDING_BTN_W = 116;
    private static final int PENDING_BTN_H = 24;
    private static final int EMPTY_BTN_X = PANE_CX - 74;
    private static final int EMPTY_BTN_Y = 210;
    private static final int EMPTY_BTN_W = 148;
    private static final int EMPTY_BTN_H = 24;

    private static final long STEP_MICROS = 10_000_000L;

    // VLC-inspired dark palette (not VLC's assets)
    private static final int BG = 0xFF1F1F23;
    private static final int TITLE_BG = 0xFF161619;
    private static final int MENU_BG = 0xFF222226;
    private static final int TOOL_BG = 0xFF2A2A2F;
    private static final int PANEL = 0xFF1A1A1E;
    private static final int PANEL_BORDER = 0xFF3A3A41;
    private static final int ROW_HOVER = 0x14FFFFFF;
    private static final int TEXT = 0xFFF0F0F2;
    private static final int DIM = 0xFFB0B0B8;
    private static final int FAINT = 0xFF777780;
    private static final int ORANGE = 0xFFFF8800;
    private static final int ORANGE_HI = 0xFFFFA23A;
    private static final int ORANGE_DARK = 0xFF1B1B1E;
    private static final int ORANGE_SOFT = 0x33FF8800;
    private static final int ORANGE_OUTLINE = 0xFF7A4A12;

    private enum MenuAction {
        SELECT_REGION, REFRESH_LIBRARY, CLEAR_REGION, CLOSE_MENU,
        PLAY_PAUSE, BACK_10, FWD_10, STOP, QUICK,
        VOL_UP, VOL_DOWN, MUTE, RESET_VOLUME,
        REFRESH_WALLS, CLEAR_VOLUME, HELP, ABOUT
    }

    private record MediaFile(Path path, String name, long size) {
    }

    private record WallItem(String key, boolean remote, String displayName, WallSpec spec) {
    }

    private record LabelHit(String label, float x0, float x1) {
    }

    private record MenuItem(String label, MenuAction action, boolean enabled) {
        static MenuItem separator() {
            return new MenuItem(null, null, false);
        }
    }

    private record MenuRow(String label, MenuAction action, float x, float y, float w, float h, boolean enabled) {
    }

    private record Layout(float scale, float ox, float oy) {
        static Layout of(int width, int height) {
            float s = Math.min((width - 16f) / W, (height - 16f) / H);
            s = Math.max(0.5f, Math.min(s, 1.35f));
            return new Layout(s, (width - W * s) / 2f, (height - H * s) / 2f);
        }
    }

    private final Minecraft minecraft = Minecraft.getInstance();
    private final String initialLookingKey = VideoHud.lookingKey();

    private boolean initialised;
    private List<MediaFile> files = new ArrayList<>();
    private List<WallItem> walls = new ArrayList<>();
    private String selectedFile;
    private String selectedWallKey;
    private boolean selectedWallRemote;
    private int leftTab;
    private int listScroll;
    private String statusMessage = "就绪";

    private float logicalMouseX = -1000f;
    private float logicalMouseY = -1000f;
    private List<LabelHit> menuHits = List.of();
    private String openMenu;
    private List<MenuRow> menuRows = List.of();

    private boolean draggingSeek;
    private long dragSeekTargetMicros;
    private boolean draggingVolume;
    private float lastNonZeroVolume = 1f;

    private boolean urlFocused;
    private String urlText = "";

    public VlcPlayerScreen() {
        super(Component.literal("Videos Player"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /* ============================== model ============================== */

    private void ensureInitialised() {
        if (initialised) {
            return;
        }
        initialised = true;
        reloadFiles();
        refreshWalls();
        String initial = null;
        if (initialLookingKey != null && wallItem(initialLookingKey) != null) {
            initial = initialLookingKey;
        } else {
            String last = VideoGuiKeys.lastKey();
            if (last != null && wallItem(last) != null) {
                initial = last;
            } else if (!walls.isEmpty()) {
                initial = walls.get(0).key();
            }
        }
        selectWall(initial);
        leftTab = (!files.isEmpty() || RegionPicker.pending() != null) ? 0 : 1;
        if (RegionPicker.pending() != null) {
            statusMessage = "新区域已选好 · 在左侧选视频，再点「开始播放」";
        }
    }

    private void reloadFiles() {
        List<MediaFile> next = new ArrayList<>();
        try {
            Path dir = MediaResolver.videosDir();
            Files.createDirectories(dir);
            try (var stream = Files.list(dir)) {
                stream.filter(Files::isRegularFile).filter(p -> isVideoFile(p.getFileName().toString()))
                        .forEach(path -> {
                            try {
                                next.add(new MediaFile(path, path.getFileName().toString(), Files.size(path)));
                            } catch (IOException ignored) {
                                next.add(new MediaFile(path, path.getFileName().toString(), 0L));
                            }
                        });
            }
        } catch (IOException e) {
            statusMessage = "读取 videos/ 目录失败: " + e.getMessage();
        }
        next.sort(Comparator.comparing(m -> m.name().toLowerCase(Locale.ROOT)));
        files = next;
        if (selectedFile == null || next.stream().noneMatch(m -> m.path().toString().equals(selectedFile))) {
            selectedFile = next.isEmpty() ? null : next.get(0).path().toString();
        }
        listScroll = clampScroll(listScroll);
    }

    private static boolean isVideoFile(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        if (dot < 0) {
            return false;
        }
        return switch (lower.substring(dot + 1)) {
            case "mp4", "m4v", "mov", "webm", "mkv", "avi", "flv", "ogg", "ogv", "ts", "gif",
                 "wav", "mp3", "m4a", "aac", "flac", "opus" -> true;
            default -> false;
        };
    }

    private void refreshWalls() {
        if (minecraft.level == null) {
            walls = List.of();
            return;
        }
        ResourceKey<Level> dimension = minecraft.level.dimension();
        List<WallItem> next = new ArrayList<>();
        for (WallSpec spec : WallRegistry.specs()) {
            if (dimension.equals(spec.dimension())) {
                next.add(new WallItem(spec.name(), false, spec.name(), spec));
            }
        }
        for (WallSpec spec : WallRegistry.remoteSpecs()) {
            if (!dimension.equals(spec.dimension())) {
                continue;
            }
            String display = spec.name();
            try {
                RemoteWall remote = ServerWalls.wall(Integer.parseInt(spec.name().substring(3)));
                if (remote != null) {
                    display = remote.name();
                }
            } catch (RuntimeException ignored) {
                // 保持 key 作显示名
            }
            next.add(new WallItem(spec.name(), true, display, spec));
        }
        walls = next;
        if (selectedWallKey != null && wallItem(selectedWallKey) == null) {
            selectedWallKey = null;
            selectedWallRemote = false;
            draggingSeek = false;
            draggingVolume = false;
        }
        listScroll = clampScroll(listScroll);
    }

    private WallItem wallItem(String key) {
        if (key == null) {
            return null;
        }
        for (WallItem item : walls) {
            if (item.key().equals(key)) {
                return item;
            }
        }
        return null;
    }

    private WallSpec spec() {
        return selectedWallKey == null ? null : WallRegistry.find(selectedWallKey);
    }

    private WallEntry entry() {
        return selectedWallKey == null ? null : WallRegistry.liveEntry(selectedWallKey);
    }

    private MediaFile selectedFileObj() {
        if (selectedFile == null) {
            return null;
        }
        for (MediaFile file : files) {
            if (file.path().toString().equals(selectedFile)) {
                return file;
            }
        }
        return null;
    }

    private void selectWall(String key) {
        selectedWallKey = key;
        WallItem item = wallItem(key);
        selectedWallRemote = item != null && item.remote();
        if (key != null) {
            VideoGuiKeys.remember(key);
        }
        draggingSeek = false;
        draggingVolume = false;
        openMenu = null;
    }

    @Override
    public void tick() {
        super.tick();
        ensureInitialised();
        refreshWalls();
    }

    /* ============================== playback actions ============================== */

    private long duration() {
        WallEntry entry = entry();
        return entry == null ? 0L : entry.player().durationMicros();
    }

    private long authorityPosition() {
        WallEntry entry = entry();
        if (entry == null) {
            return 0L;
        }
        long d = entry.player().durationMicros();
        return Math.max(0L, Math.min(entry.player().positionMicros(), Math.max(0L, d)));
    }

    private String displayName() {
        WallItem item = wallItem(selectedWallKey);
        return item == null ? "" : item.displayName();
    }

    private void sendCommand(String command) {
        if (minecraft.player == null) {
            return;
        }
        try {
            minecraft.player.connection.sendCommand(command);
        } catch (Throwable t) {
            ExampleMod.LOGGER.warn("videos: player command failed /{}: {}", command, t.toString());
        }
    }

    /** 工具栏大播放键：有等待区域时开始新墙，否则控制当前选中的墙 */
    private void primaryPlayAction() {
        if (RegionPicker.pending() != null) {
            startPendingPlayback();
        } else {
            toggleSelectedPlayback();
        }
    }

    private void toggleSelectedPlayback() {
        WallItem item = wallItem(selectedWallKey);
        if (item == null) {
            statusMessage = "先在左侧「视频墙」里选一面墙，或点「选择区域」新建";
            return;
        }
        WallSpec spec = item.spec();
        WallEntry entry = entry();
        if (item.remote()) {
            boolean paused = entry != null && entry.player().isPaused();
            sendCommand("videosrv " + (paused ? "resume " : "pause ") + item.displayName());
            statusMessage = paused ? "已请求继续播放 · " + item.displayName() : "已请求暂停 · " + item.displayName();
            return;
        }
        if (!spec.enabled()) {
            WallRegistry.put(spec.withEnabled(true));
            statusMessage = "开始播放 · " + item.displayName();
            return;
        }
        if (entry == null) {
            statusMessage = "这面墙没在解码（走近到 96 格内会自动开始）";
            return;
        }
        entry.player().togglePaused();
        statusMessage = (entry.player().isPaused() ? "已暂停" : "播放中") + " · " + item.displayName();
    }

    private void stopSelected() {
        WallItem item = wallItem(selectedWallKey);
        if (item == null) {
            statusMessage = "没有选中的视频墙";
            return;
        }
        if (item.remote()) {
            sendCommand("videosrv pause " + item.displayName());
            statusMessage = "已请求暂停服务器墙 · " + item.displayName();
            return;
        }
        WallRegistry.put(item.spec().withEnabled(false));
        statusMessage = "已停止 · " + item.displayName() + "（墙还在列表里，按播放可重新开始）";
    }

    private void seekRelative(long delta) {
        WallEntry entry = entry();
        if (entry == null) {
            statusMessage = "这面墙没在解码，无法跳转";
            return;
        }
        long d = entry.player().durationMicros();
        if (d <= 0L) {
            return;
        }
        seekSelectedTo(Math.max(0L, Math.min(d - 1L, entry.player().positionMicros() + delta)));
    }

    private void seekSelectedTo(long target) {
        WallEntry entry = entry();
        if (entry == null) {
            return;
        }
        long d = entry.player().durationMicros();
        long clamped = Math.max(0L, Math.min(d > 0L ? d - 1L : target, target));
        if (selectedWallRemote) {
            sendCommand("videosrv seek " + displayName() + " " + String.format(Locale.ROOT, "%.3f", clamped / 1_000_000.0));
        } else {
            entry.player().seek(clamped);
        }
        statusMessage = "已跳转到 " + VideoFormat.time(clamped) + " · " + displayName();
    }

    private void cycleWall(int direction) {
        if (walls.isEmpty()) {
            statusMessage = "还没有视频墙";
            return;
        }
        int index = 0;
        for (int i = 0; i < walls.size(); i++) {
            if (walls.get(i).key().equals(selectedWallKey)) {
                index = i;
                break;
            }
        }
        WallItem next = walls.get(Math.floorMod(index + direction, walls.size()));
        selectWall(next.key());
        statusMessage = "当前输出 · " + next.displayName();
    }

    private void startPendingPlayback() {
        RegionPicker.Region region = RegionPicker.pending();
        if (region == null) {
            return;
        }
        MediaFile file = selectedFileObj();
        if (file == null) {
            statusMessage = "先在左侧播放列表选择视频";
            return;
        }
        startPendingWithSource(file.path().toString(), file.name());
    }

    private void startPendingWithSource(String source, String label) {
        RegionPicker.Region region = RegionPicker.pending();
        if (region == null) {
            return;
        }
        String name = RegionPicker.nextWallName();
        WallRegistry.put(region.toSpec(name, source));
        RegionPicker.clearPending();
        selectWall(name);
        refreshWalls();
        statusMessage = "已在方块上开始播放 " + label + " · " + region.sizeLabel() + " 格";
    }

    /** 改成当前选中本地墙的源并从头播放 */
    private void replaceSelectedSource(String source, String label) {
        WallItem item = wallItem(selectedWallKey);
        if (item == null) {
            statusMessage = "先点「选择区域」选一块方块墙面";
            return;
        }
        if (item.remote()) {
            statusMessage = "服务器墙由服务器同步，不能用本地文件覆盖 · 请点「选择区域」新建本地播放";
            return;
        }
        WallSpec current = WallRegistry.get(item.key());
        if (current == null) {
            return;
        }
        WallRegistry.put(current.withSource(source).withEnabled(true)
                .withPlayback(WallSpec.FREE_RUNNING, 0L, false, current.loop()));
        statusMessage = "正在播放 " + label + " · " + item.displayName();
    }

    private void playSelectedFile() {
        MediaFile file = selectedFileObj();
        if (file == null) {
            statusMessage = files.isEmpty() ? "把视频放进游戏目录的 videos/ 文件夹" : "先在左侧播放列表选择一个视频";
            return;
        }
        if (RegionPicker.pending() != null) {
            startPendingWithSource(file.path().toString(), file.name());
        } else {
            replaceSelectedSource(file.path().toString(), file.name());
        }
    }

    private void submitUrl() {
        String url = urlText.trim();
        if (url.isEmpty()) {
            statusMessage = "请输入 http(s) 视频直链";
            return;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            statusMessage = "网络串流需要 http:// 或 https:// 开头";
            return;
        }
        urlFocused = false;
        if (RegionPicker.pending() != null) {
            startPendingWithSource(url, url);
        } else {
            replaceSelectedSource(url, url);
        }
        if (RegionPicker.pending() == null) {
            urlText = "";
        }
    }

    /* ============================== volume ============================== */

    private float currentVolume() {
        if (selectedWallKey == null) {
            return 1f;
        }
        Float override = WallRegistry.volumeOverride(selectedWallKey);
        if (override != null) {
            return override;
        }
        WallEntry entry = entry();
        return entry != null && entry.appliedVolume() >= 0f ? entry.appliedVolume() : 1f;
    }

    private void setVolume(float value) {
        if (selectedWallKey == null) {
            statusMessage = "没有选中的视频墙，无法调音量";
            return;
        }
        float clamped = Math.max(0f, Math.min(1f, value));
        WallRegistry.setVolumeOverride(selectedWallKey, clamped);
        if (clamped > 0.001f) {
            lastNonZeroVolume = clamped;
        }
    }

    private void toggleMute() {
        if (selectedWallKey == null) {
            statusMessage = "没有选中的视频墙，无法静音";
            return;
        }
        float volume = currentVolume();
        setVolume(volume > 0.001f ? 0f : Math.max(0.05f, lastNonZeroVolume));
    }

    private void updateVolumeFromPointer(double x) {
        setVolume((float) ((x - VOL_X) / VOL_W));
    }

    /* ============================== input ============================== */

    private Layout layout() {
        return Layout.of(width, height);
    }

    private float lx(double screenX) {
        Layout l = layout();
        return (float) ((screenX - l.ox) / l.scale);
    }

    private float ly(double screenY) {
        Layout l = layout();
        return (float) ((screenY - l.oy) / l.scale);
    }

    private static boolean inside(float x, float y, float bx, float by, float bw, float bh) {
        return x >= bx && x <= bx + bw && y >= by && y <= by + bh;
    }

    private boolean insideURL(float x, float y) {
        return inside(x, y, URL_X, URL_Y, URL_W, URL_H);
    }

    private boolean insidePendingPlay(float x, float y) {
        return RegionPicker.pending() != null && selectedFileObj() != null
                && inside(x, y, PENDING_BTN_X, PENDING_BTN_Y, PENDING_BTN_W, PENDING_BTN_H);
    }

    private boolean insideEmptySelect(float x, float y) {
        return RegionPicker.pending() == null && wallItem(selectedWallKey) == null
                && inside(x, y, EMPTY_BTN_X, EMPTY_BTN_Y, EMPTY_BTN_W, EMPTY_BTN_H);
    }

    private boolean insideList(float x, float y) {
        return inside(x, y, SIDE_X, LIST_Y, SIDE_W, LIST_BOTTOM - LIST_Y);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        logicalMouseX = lx(mouseX);
        logicalMouseY = ly(mouseY);
        super.mouseMoved(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        ensureInitialised();
        refreshWalls();
        float x = lx(event.x());
        float y = ly(event.y());
        logicalMouseX = x;
        logicalMouseY = y;
        if (event.button() != 0) {
            return super.mouseClicked(event, doubleClick);
        }
        if (openMenu != null) {
            for (MenuRow row : menuRows) {
                if (row.enabled() && inside(x, y, row.x(), row.y(), row.w(), row.h())) {
                    openMenu = null;
                    menuRows = List.of();
                    performMenuAction(row.action());
                    return true;
                }
            }
            openMenu = null;
            menuRows = List.of();
            return true;
        }
        if (urlFocused && !insideURL(x, y)) {
            urlFocused = false;
        }
        if (insideURL(x, y)) {
            urlFocused = true;
            statusMessage = "网络串流：输入视频直链，Enter 打开";
            return true;
        }

        // 标题栏
        if (y <= TITLE_H) {
            if (inside(x, y, 536, 2, 18, 20)) {
                onClose();
                return true;
            }
            if (inside(x, y, 512, 2, 18, 20)) {
                statusMessage = "窗口已适配屏幕大小";
                return true;
            }
            if (inside(x, y, 488, 2, 18, 20)) {
                // 最小化：缩成 F10 小控制条
                minecraft.gui.setScreen(new QuickControlScreen(selectedWallKey));
                return true;
            }
            return false;
        }

        // 菜单栏
        if (y >= MENU_Y && y <= MENU_Y + MENU_H) {
            for (LabelHit hit : menuHits) {
                if (x >= hit.x0() && x <= hit.x1()) {
                    openMenu = openMenu != null && openMenu.equals(hit.label()) ? null : hit.label();
                    menuRows = List.of();
                    return true;
                }
            }
            return false;
        }

        // 工具栏
        if (y >= TOOL_Y && y <= TOOL_Y + TOOL_H) {
            if (inside(x, y, VOL_X - 4, 48, VOL_W + 8, 24)) {
                if (selectedWallKey != null) {
                    draggingVolume = true;
                    updateVolumeFromPointer(x);
                }
                return true;
            }
            if (Math.abs(x - VOL_ICON_CX) <= 12 && Math.abs(y - TOOL_CY) <= 14) {
                toggleMute();
                return true;
            }
            if (inside(x, y, BTN_SELECT_X, BTN_Y, BTN_SELECT_W, BTN_H)) {
                RegionPicker.begin(minecraft);
                return true;
            }
            if (inside(x, y, BTN_STREAM_X, BTN_Y, BTN_STREAM_W, BTN_H)) {
                urlFocused = true;
                statusMessage = "网络串流：输入视频直链，Enter 打开";
                return true;
            }
            if (inside(x, y, BTN_QUICK_X, BTN_Y, BTN_QUICK_W, BTN_H)) {
                minecraft.gui.setScreen(new QuickControlScreen(selectedWallKey));
                return true;
            }
            if (Math.abs(x - 24) <= 16 && Math.abs(y - TOOL_CY) <= 17) {
                primaryPlayAction();
                return true;
            }
            if (Math.abs(x - 52) <= 13 && Math.abs(y - TOOL_CY) <= 15) {
                cycleWall(-1);
                return true;
            }
            if (Math.abs(x - 78) <= 13 && Math.abs(y - TOOL_CY) <= 15) {
                cycleWall(1);
                return true;
            }
            if (Math.abs(x - 100) <= 13 && Math.abs(y - TOOL_CY) <= 15) {
                stopSelected();
                return true;
            }
            return false;
        }

        // 主进度条
        if (y >= SEEK_ROW_Y && y <= SEEK_ROW_Y + 20 && x >= SEEK_X - 6 && x <= SEEK_X + SEEK_W + 6) {
            WallEntry entry = entry();
            if (entry == null || entry.player().durationMicros() <= 0L) {
                statusMessage = "没有可跳转的视频墙";
                return true;
            }
            draggingSeek = true;
            updateSeekDrag(x);
            return true;
        }

        // 左侧栏
        if (inside(x, y, SIDE_X, SIDE_TABS_Y, SIDE_W, SIDE_TAB_H)) {
            int tab = x < SIDE_X + SIDE_W / 2 ? 0 : 1;
            if (tab != leftTab) {
                leftTab = tab;
                listScroll = 0;
                openMenu = null;
            }
            return true;
        }
        if (insideList(x, y)) {
            int row = (int) ((y - LIST_Y) / ROW_H);
            int index = listScroll + row;
            if (leftTab == 0) {
                if (index >= 0 && index < files.size()) {
                    MediaFile file = files.get(index);
                    selectedFile = file.path().toString();
                    if (doubleClick) {
                        playSelectedFile();
                    } else {
                        statusMessage = "已选视频 · " + file.name();
                    }
                }
            } else if (index >= 0 && index < walls.size()) {
                WallItem wall = walls.get(index);
                selectWall(wall.key());
                statusMessage = "已选输出 · " + wall.displayName();
            }
            return true;
        }

        // 右侧详情按钮
        if (insidePendingPlay(x, y)) {
            startPendingPlayback();
            return true;
        }
        if (insideEmptySelect(x, y)) {
            RegionPicker.begin(minecraft);
            return true;
        }
        return false;
    }

    private void updateSeekDrag(double x) {
        WallEntry entry = entry();
        if (entry == null) {
            return;
        }
        long d = entry.player().durationMicros();
        if (d <= 0L) {
            return;
        }
        float ratio = (float) ((x - SEEK_X) / SEEK_W);
        ratio = Math.max(0f, Math.min(1f, ratio));
        dragSeekTargetMicros = Math.max(0L, Math.min(d - 1L, (long) (ratio * d)));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        float x = lx(event.x());
        logicalMouseX = x;
        logicalMouseY = ly(event.y());
        if (draggingSeek) {
            updateSeekDrag(x);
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
        if (draggingSeek) {
            draggingSeek = false;
            seekSelectedTo(dragSeekTargetMicros);
            return true;
        }
        if (draggingVolume) {
            draggingVolume = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        float x = lx(mouseX);
        float y = ly(mouseY);
        if (insideList(x, y)) {
            listScroll -= (int) Math.round(scrollY * 2.0);
            listScroll = clampScroll(listScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private int listSize() {
        return leftTab == 0 ? files.size() : walls.size();
    }

    private int clampScroll(int value) {
        return Math.max(0, Math.min(Math.max(0, listSize() - VISIBLE_ROWS), value));
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (urlFocused && event.codepoint() >= 32 && event.codepoint() != 127 && urlText.length() < 512) {
            urlText += Character.toString(event.codepoint());
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        ensureInitialised();
        int code = InputConstants.getKey(event).getValue();
        if (urlFocused) {
            boolean ctrl = (event.modifiers() & 0x2) != 0;
            if (code == InputConstants.KEY_ESCAPE) {
                urlFocused = false;
                return true;
            }
            if (code == InputConstants.KEY_BACKSPACE) {
                if (!urlText.isEmpty()) {
                    int cut = urlText.offsetByCodePoints(urlText.length(), -1);
                    urlText = urlText.substring(0, cut);
                }
                return true;
            }
            if (code == InputConstants.KEY_RETURN) {
                submitUrl();
                return true;
            }
            if (ctrl && code == InputConstants.KEY_V) {
                String clip = minecraft.keyboardHandler.getClipboard();
                if (clip != null) {
                    urlText = (urlText + clip.replace('\n', ' ').replace('\r', ' ')).trim();
                    if (urlText.length() > 512) {
                        urlText = urlText.substring(0, 512);
                    }
                }
                return true;
            }
            if (VideoGuiKeys.OPEN_PLAYER.matches(event) || VideoGuiKeys.SCRUB_PREVIEW.matches(event)) {
                // 输入框里打 v，不要让 V 快捷键把窗口关了
                return true;
            }
            return super.keyPressed(event);
        }

        if (VideoGuiKeys.OPEN_PLAYER.matches(event)) {
            onClose();
            return true;
        }
        if (VideoGuiKeys.SCRUB_PREVIEW.matches(event)) {
            urlFocused = false;
            minecraft.gui.setScreen(new QuickControlScreen(selectedWallKey));
            return true;
        }
        if (code == InputConstants.KEY_ESCAPE) {
            if (openMenu != null) {
                openMenu = null;
                menuRows = List.of();
            } else {
                onClose();
            }
            return true;
        }
        if (code == InputConstants.KEY_SPACE) {
            primaryPlayAction();
            return true;
        }
        if (code == InputConstants.KEY_LEFT) {
            seekRelative(-STEP_MICROS);
            return true;
        }
        if (code == InputConstants.KEY_RIGHT) {
            seekRelative(STEP_MICROS);
            return true;
        }
        if (code == InputConstants.KEY_UP) {
            setVolume(currentVolume() + 0.05f);
            return true;
        }
        if (code == InputConstants.KEY_DOWN) {
            setVolume(currentVolume() - 0.05f);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        urlFocused = false;
        openMenu = null;
        super.onClose();
    }

    /* ============================== menus ============================== */

    private List<MenuItem> menuItems(String menu) {
        return switch (menu) {
            case "媒体" -> List.of(
                    new MenuItem("选择播放区域…", MenuAction.SELECT_REGION, true),
                    new MenuItem("刷新媒体库", MenuAction.REFRESH_LIBRARY, true),
                    MenuItem.separator(),
                    new MenuItem("取消待用区域", MenuAction.CLEAR_REGION, RegionPicker.pending() != null),
                    MenuItem.separator(),
                    new MenuItem("退出播放器", MenuAction.CLOSE_MENU, true));
            case "播放" -> List.of(
                    new MenuItem("播放 / 暂停", MenuAction.PLAY_PAUSE, true),
                    new MenuItem("后退 10 秒", MenuAction.BACK_10, true),
                    new MenuItem("前进 10 秒", MenuAction.FWD_10, true),
                    MenuItem.separator(),
                    new MenuItem("停止", MenuAction.STOP, true),
                    new MenuItem("小控制条（F10）", MenuAction.QUICK, true));
            case "音频" -> List.of(
                    new MenuItem("音量 +5%", MenuAction.VOL_UP, true),
                    new MenuItem("音量 -5%", MenuAction.VOL_DOWN, true),
                    MenuItem.separator(),
                    new MenuItem("静音 / 取消静音", MenuAction.MUTE, true),
                    new MenuItem("清除手动音量", MenuAction.CLEAR_VOLUME, true));
            case "工具" -> List.of(
                    new MenuItem("刷新媒体库", MenuAction.REFRESH_LIBRARY, true),
                    new MenuItem("刷新视频墙", MenuAction.REFRESH_WALLS, true),
                    new MenuItem("音量恢复 100%", MenuAction.RESET_VOLUME, true));
            case "帮助" -> List.of(
                    new MenuItem("快捷键说明", MenuAction.HELP, true),
                    new MenuItem("关于 Videos Player", MenuAction.ABOUT, true));
            default -> List.of();
        };
    }

    private void performMenuAction(MenuAction action) {
        switch (action) {
            case SELECT_REGION -> RegionPicker.begin(minecraft);
            case REFRESH_LIBRARY -> {
                reloadFiles();
                statusMessage = "媒体库已刷新 · " + files.size() + " 个视频";
            }
            case CLEAR_REGION -> {
                RegionPicker.clearPending();
                statusMessage = "已取消待用区域";
            }
            case CLOSE_MENU -> onClose();
            case PLAY_PAUSE -> primaryPlayAction();
            case BACK_10 -> seekRelative(-STEP_MICROS);
            case FWD_10 -> seekRelative(STEP_MICROS);
            case STOP -> stopSelected();
            case QUICK -> minecraft.gui.setScreen(new QuickControlScreen(selectedWallKey));
            case VOL_UP -> setVolume(currentVolume() + 0.05f);
            case VOL_DOWN -> setVolume(currentVolume() - 0.05f);
            case MUTE -> toggleMute();
            case RESET_VOLUME -> setVolume(1f);
            case REFRESH_WALLS -> {
                refreshWalls();
                statusMessage = "视频墙列表已刷新";
            }
            case CLEAR_VOLUME -> {
                if (selectedWallKey != null) {
                    WallRegistry.setVolumeOverride(selectedWallKey, null);
                    statusMessage = "已清除手动音量，恢复按距离衰减";
                }
            }
            case HELP -> statusMessage = "V 主界面 · F10 小控制条 · Space 播放/暂停 · ←/→ ±10s · ↑/↓ 音量 · Esc 关闭";
            case ABOUT -> statusMessage = "Videos Player · 输出在方块面上的本地视频播放器";
        }
    }

    /* ============================== rendering ============================== */

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x66000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        ensureInitialised();
        Layout l = layout();
        if (logicalMouseX < -500f) {
            logicalMouseX = (float) ((mouseX - l.ox) / l.scale);
            logicalMouseY = (float) ((mouseY - l.oy) / l.scale);
        }
        g.pose().pushMatrix();
        g.pose().translate(l.ox, l.oy);
        g.pose().scale(l.scale, l.scale);
        draw(g);
        g.pose().popMatrix();
    }

    private void draw(GuiGraphicsExtractor g) {
        Font font = minecraft.font;
        float mx = logicalMouseX;
        float my = logicalMouseY;

        UiDraw.shadow(g, 0, 0, W, H, 8);
        UiDraw.roundRect(g, 0, 0, W, H, 6, BG);
        g.fill(1, 1, W - 1, TITLE_H, TITLE_BG);
        g.fill(1, MENU_Y, W - 1, MENU_Y + MENU_H, MENU_BG);
        g.fill(1, TOOL_Y, W - 1, TOOL_Y + TOOL_H, TOOL_BG);
        g.fill(1, SEEK_ROW_Y, W - 1, SEEK_ROW_Y + 20, BG);
        g.fill(1, STATUS_Y, W - 1, H - 1, TITLE_BG);
        g.fill(1, STATUS_Y - 1, W - 1, STATUS_Y, PANEL_BORDER);
        UiDraw.roundOutline(g, 0, 0, W, H, 6, 1, 0xFF44444C);

        drawTitleBar(g, font, mx, my);
        drawMenuBar(g, font, mx, my);
        drawToolbar(g, font, mx, my);
        drawSeekRow(g, font, mx, my);
        drawSidebar(g, font, mx, my);
        drawRightPane(g, font, mx, my);
        drawStatusBar(g, font);
        drawMenuDropDown(g, font, mx, my);
    }

    private void drawTitleBar(GuiGraphicsExtractor g, Font font, float mx, float my) {
        UiDraw.roundRect(g, 8, 4, 16, 16, 4, ORANGE);
        UiDraw.playIcon(g, 16, 12, 9, ORANGE_DARK);
        UiDraw.text(g, font, "Videos Player", 30, 8, TEXT, 1.05f);
        String sub = "方块视频播放器";
        UiDraw.text(g, font, sub, 30 + UiDraw.textWidth(font, "Videos Player", 1.05f) + 12, 9, FAINT, 0.95f);

        // VLC 式窗口按钮：最小化缩成 F10 小控制条，最大化提示已适配，关闭退出
        int dashX = 496;
        UiDraw.line(g, dashX, 12, dashX + 8, 12, 1.6f, DIM);
        UiDraw.roundOutline(g, 520, 8, 8, 8, 1, 1, DIM);
        int closeHoverColor = inside(mx, my, 536, 2, 18, 20) ? 0x55FF5555 : DIM;
        if (inside(mx, my, 536, 2, 18, 20)) {
            UiDraw.roundRect(g, 536, 2, 18, 20, 4, 0x44FF5555);
        }
        UiDraw.closeIcon(g, 544, 12, 8, closeHoverColor);
    }

    private void drawMenuBar(GuiGraphicsExtractor g, Font font, float mx, float my) {
        String[] labels = {"媒体", "播放", "音频", "工具", "帮助"};
        List<LabelHit> hits = new ArrayList<>();
        float x = 12;
        for (String label : labels) {
            float w = font.width(label);
            boolean hover = inside(mx, my, x - 6, MENU_Y, w + 12, MENU_H);
            if (hover || label.equals(openMenu)) {
                g.fill(Math.round(x - 6), MENU_Y + 1, Math.round(x + w + 6), MENU_Y + MENU_H - 1, label.equals(openMenu) ? 0x33FF8800 : 0x18FFFFFF);
            }
            UiDraw.text(g, font, label, x, MENU_Y + 5, label.equals(openMenu) ? ORANGE_HI : TEXT, 1f);
            hits.add(new LabelHit(label, x - 6, x + w + 6));
            x += w + 20;
        }
        menuHits = hits;
    }

    private void drawToolbar(GuiGraphicsExtractor g, Font font, float mx, float my) {
        boolean hasWall = wallItem(selectedWallKey) != null;

        boolean playHover = Math.abs(mx - 24) <= 16 && Math.abs(my - TOOL_CY) <= 17;
        UiDraw.circle(g, 24, TOOL_CY, 15, playHover ? ORANGE_HI : ORANGE);
        boolean playing = entry() != null && !entry().player().isPaused();
        if (playing) {
            UiDraw.pauseIcon(g, 24, TOOL_CY, 12, ORANGE_DARK);
        } else {
            UiDraw.playIcon(g, 25, TOOL_CY, 13, ORANGE_DARK);
        }

        drawToolIconCircle(g, mx, my, 52, TOOL_CY, "back");
        UiDraw.skipIcon(g, 52, TOOL_CY, 11, false, TEXT);
        drawToolIconCircle(g, mx, my, 78, TOOL_CY, "fwd");
        UiDraw.skipIcon(g, 78, TOOL_CY, 11, true, TEXT);
        boolean stopHover = Math.abs(mx - 100) <= 13 && Math.abs(my - TOOL_CY) <= 15;
        if (stopHover) {
            UiDraw.circle(g, 100, TOOL_CY, 13, 0x22FFFFFF);
        }
        UiDraw.roundRect(g, 95, TOOL_CY - 5, 10, 10, 1, hasWall ? TEXT : FAINT);

        g.fill(114, 47, 115, 73, PANEL_BORDER);

        drawButton(g, font, BTN_SELECT_X, BTN_Y, BTN_SELECT_W, BTN_H, "选择区域", true, inside(mx, my, BTN_SELECT_X, BTN_Y, BTN_SELECT_W, BTN_H), true);
        drawButton(g, font, BTN_STREAM_X, BTN_Y, BTN_STREAM_W, BTN_H, "网络串流", false, inside(mx, my, BTN_STREAM_X, BTN_Y, BTN_STREAM_W, BTN_H), true);
        drawButton(g, font, BTN_QUICK_X, BTN_Y, BTN_QUICK_W, BTN_H, "F10 小控制条", false, inside(mx, my, BTN_QUICK_X, BTN_Y, BTN_QUICK_W, BTN_H), true);

        // 音量
        UiDraw.volumeIcon(g, VOL_ICON_CX, TOOL_CY, 12, selectedWallKey != null ? DIM : FAINT);
        float volume = currentVolume();
        int fill = Math.round(VOL_W * volume);
        boolean volHover = inside(mx, my, VOL_X - 4, 48, VOL_W + 8, 24);
        UiDraw.roundRect(g, VOL_X, TOOL_CY - 2, VOL_W, 4, 2, PANEL_BORDER);
        if (fill > 0) {
            UiDraw.roundRect(g, VOL_X, TOOL_CY - 2, Math.max(4, fill), 4, 2, selectedWallKey != null ? ORANGE : FAINT);
        }
        UiDraw.circle(g, VOL_X + fill, TOOL_CY, volHover ? 4 : 3, selectedWallKey != null ? ORANGE_HI : FAINT);
    }

    private void drawToolIconCircle(GuiGraphicsExtractor g, float mx, float my, int cx, int cy, String kind) {
        if (Math.abs(mx - cx) <= 13 && Math.abs(my - cy) <= 15) {
            UiDraw.circle(g, cx, cy, 13, 0x22FFFFFF);
        }
    }

    private void drawButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label,
                            boolean primary, boolean hover, boolean enabled) {
        int background;
        int foreground;
        int border;
        if (!enabled) {
            background = 0xFF28282D;
            foreground = FAINT;
            border = PANEL_BORDER;
        } else if (primary) {
            background = hover ? ORANGE_HI : ORANGE;
            foreground = ORANGE_DARK;
            border = background;
        } else {
            background = hover ? 0xFF382A1A : 0xFF2E2E34;
            foreground = hover ? ORANGE_HI : TEXT;
            border = hover ? ORANGE : PANEL_BORDER;
        }
        UiDraw.roundRect(g, x, y, w, h, 4, background);
        UiDraw.roundOutline(g, x, y, w, h, 4, 1, border);
        String shown = UiDraw.fit(font, label, w - 10, 1f);
        UiDraw.text(g, font, shown, x + (w - font.width(shown)) / 2f, y + (h - 9) / 2f, foreground, 1f);
    }

    private void drawSeekRow(GuiGraphicsExtractor g, Font font, float mx, float my) {
        WallEntry entry = entry();
        boolean ready = entry != null && entry.player().durationMicros() > 0L;
        long d = ready ? entry.player().durationMicros() : 0L;
        long pos = draggingSeek ? dragSeekTargetMicros : authorityPosition();
        float ratio = ready ? Math.max(0f, Math.min(1f, (float) ((double) pos / d))) : 0f;
        int hx = Math.round(SEEK_X + ratio * SEEK_W);

        String current = VideoFormat.time(pos);
        String total = VideoFormat.time(d);
        UiDraw.text(g, font, current, 12, SEEK_CY - 4.5f, draggingSeek ? ORANGE_HI : (ready ? TEXT : FAINT), 1f);
        UiDraw.text(g, font, total, W - 12 - font.width(total), SEEK_CY - 4.5f, ready ? DIM : FAINT, 1f);

        UiDraw.roundRect(g, SEEK_X, SEEK_CY - 2, SEEK_W, 4, 2, 0xFF4B4B52);
        if (ratio > 0f) {
            UiDraw.roundRect(g, SEEK_X, SEEK_CY - 2, Math.max(4, Math.round(ratio * SEEK_W)), 4, 2, ORANGE);
        }
        if (ready) {
            boolean hover = mouseInSeek(mx, my);
            if (hover || draggingSeek) {
                UiDraw.circle(g, hx, SEEK_CY, 9, 0x33FF8800);
            }
            UiDraw.circle(g, hx, SEEK_CY, draggingSeek ? 6 : 5, draggingSeek ? ORANGE_HI : ORANGE);
        }
    }

    private boolean mouseInSeek(float x, float y) {
        return x >= SEEK_X - 6 && x <= SEEK_X + SEEK_W + 6 && y >= SEEK_ROW_Y && y <= SEEK_ROW_Y + 20;
    }

    private void drawSidebar(GuiGraphicsExtractor g, Font font, float mx, float my) {
        // tabs
        for (int i = 0; i < 2; i++) {
            int tx = SIDE_X + i * (SIDE_W / 2);
            int tw = SIDE_W / 2;
            boolean active = leftTab == i;
            boolean hover = inside(mx, my, tx, SIDE_TABS_Y, tw, SIDE_TAB_H);
            g.fill(tx, SIDE_TABS_Y, tx + tw, SIDE_TABS_Y + SIDE_TAB_H, active ? 0xFF24242A : hover ? 0xFF202025 : PANEL);
            String label = i == 0 ? "播放列表" : "视频墙";
            UiDraw.text(g, font, label, tx + (tw - font.width(label)) / 2f, SIDE_TABS_Y + 5, active ? ORANGE_HI : DIM, 1f);
            if (active) {
                g.fill(tx + 10, SIDE_TABS_Y + SIDE_TAB_H - 2, tx + tw - 10, SIDE_TABS_Y + SIDE_TAB_H, ORANGE);
            }
        }
        UiDraw.roundRect(g, SIDE_X, SIDE_TABS_Y + SIDE_TAB_H, SIDE_W, LIST_BOTTOM - SIDE_TABS_Y - SIDE_TAB_H, 3, PANEL);
        UiDraw.roundOutline(g, SIDE_X, SIDE_TABS_Y + SIDE_TAB_H, SIDE_W, LIST_BOTTOM - SIDE_TABS_Y - SIDE_TAB_H, 3, 1, PANEL_BORDER);

        int total = leftTab == 0 ? files.size() : walls.size();
        if (total == 0) {
            String line1 = leftTab == 0 ? "videos/ 里还没有视频" : "还没有视频墙";
            String line2 = leftTab == 0 ? "把本地视频放进游戏目录的 videos/ 文件夹" : "点「选择区域」选方块墙面即可创建";
            String shown1 = UiDraw.fit(font, line1, SIDE_W - 20, 1f);
            UiDraw.text(g, font, shown1, SIDE_X + (SIDE_W - font.width(shown1)) / 2f, LIST_Y + 40, DIM, 1f);
            String shown2 = UiDraw.fit(font, line2, SIDE_W - 20, 0.92f);
            UiDraw.text(g, font, shown2, SIDE_X + (SIDE_W - UiDraw.textWidth(font, shown2, 0.92f)) / 2f, LIST_Y + 58, FAINT, 0.92f);
        } else {
            int visible = Math.min(VISIBLE_ROWS, total - listScroll);
            for (int i = 0; i < visible; i++) {
                int index = listScroll + i;
                int ry = LIST_Y + i * ROW_H;
                boolean hover = inside(mx, my, SIDE_X + 2, ry, SIDE_W - 4, ROW_H - 2);
                boolean selected;
                String label;
                int iconColor;

                if (leftTab == 0) {
                    MediaFile file = files.get(index);
                    selected = file.path().toString().equals(selectedFile);
                    label = file.name();
                    iconColor = selected ? ORANGE : 0xFFFFA64D;
                } else {
                    WallItem wall = walls.get(index);
                    selected = wall.key().equals(selectedWallKey);
                    label = wall.displayName();
                    iconColor = wall.remote() ? 0xFF63C9C0 : (selected ? ORANGE : 0xFFFFA64D);
                }

                if (selected) {
                    g.fill(SIDE_X + 2, ry, SIDE_X + SIDE_W - 2, ry + ROW_H - 2, ORANGE_SOFT);
                    g.fill(SIDE_X + 2, ry, SIDE_X + 4, ry + ROW_H - 2, ORANGE);
                } else if (hover) {
                    g.fill(SIDE_X + 2, ry, SIDE_X + SIDE_W - 2, ry + ROW_H - 2, ROW_HOVER);
                }
                if (leftTab == 0) {
                    UiDraw.playIcon(g, 20, ry + 10, 7, iconColor);
                    label = UiDraw.fit(font, label, 154, 1f);
                    UiDraw.text(g, font, label, 32, ry + 5, selected ? ORANGE_HI : TEXT, 1f);
                } else {
                    UiDraw.roundOutline(g, 14, ry + 5, 12, 9, 1, 1, iconColor);
                    UiDraw.playIcon(g, 21, ry + 9, 4, iconColor);
                    label = UiDraw.fit(font, label, 142, 1f);
                    UiDraw.text(g, font, label, 32, ry + 5, selected ? ORANGE_HI : TEXT, 1f);
                }
            }
            if (total > VISIBLE_ROWS) {
                int trackX = SIDE_X + SIDE_W - 6;
                int trackY = LIST_Y;
                int trackH = VISIBLE_ROWS * ROW_H - 4;
                UiDraw.roundRect(g, trackX, trackY, 3, trackH, 1, 0xFF2E2E34);
                int thumbH = Math.max(12, Math.round(trackH * (float) VISIBLE_ROWS / total));
                int thumbY = trackY + Math.round((trackH - thumbH) * (listScroll / (float) Math.max(1, total - VISIBLE_ROWS)));
                UiDraw.roundRect(g, trackX, thumbY, 3, thumbH, 1, ORANGE);
            }
        }
    }

    private void drawOutputIcon(GuiGraphicsExtractor g, int cx, int cy, int w, int h) {
        UiDraw.roundRect(g, cx - w / 2, cy - h / 2, w, h, 6, ORANGE_SOFT);
        UiDraw.roundOutline(g, cx - w / 2, cy - h / 2, w, h, 6, 2, ORANGE);
        UiDraw.playIcon(g, cx + 1, cy, Math.max(8, Math.min(w, h) / 3), ORANGE);
    }

    private void drawRightPane(GuiGraphicsExtractor g, Font font, float mx, float my) {
        UiDraw.roundRect(g, RIGHT_X, RIGHT_Y, RIGHT_W, RIGHT_H, 4, PANEL);
        UiDraw.roundOutline(g, RIGHT_X, RIGHT_Y, RIGHT_W, RIGHT_H, 4, 1, PANEL_BORDER);

        RegionPicker.Region region = RegionPicker.pending();
        if (region != null) {
            drawPendingPane(g, font, mx, my, region);
        } else {
            WallItem item = wallItem(selectedWallKey);
            if (item == null) {
                drawEmptyPane(g, font, mx, my);
            } else {
                drawWallPane(g, font, mx, my, item);
            }
        }
        drawUrlField(g, font);
    }

    private void drawPendingPane(GuiGraphicsExtractor g, Font font, float mx, float my, RegionPicker.Region region) {
        drawOutputIcon(g, PANE_CX, 126, 46, 32);
        String title = "新播放区域";
        UiDraw.text(g, font, title, PANE_CX - UiDraw.textWidth(font, title, 1.25f) / 2f, 146, TEXT, 1.25f);
        String info = region.sizeLabel() + " 格 · " + region.faceLabel() + " · 画面贴在方块面上播放";
        String shownInfo = UiDraw.fit(font, info, RIGHT_W - 24, 1f);
        UiDraw.text(g, font, shownInfo, PANE_CX - font.width(shownInfo) / 2f, 163, DIM, 1f);
        if (region.airCells() > 0) {
            String air = "提示：其中 " + region.airCells() + " 格是空气，那些格子不会显示画面";
            String shownAir = UiDraw.fit(font, air, RIGHT_W - 24, 0.95f);
            UiDraw.text(g, font, shownAir, PANE_CX - UiDraw.textWidth(font, shownAir, 0.95f) / 2f, 177, ORANGE_HI, 0.95f);
        }
        MediaFile selected = selectedFileObj();
        String fileLine;
        if (selected != null) {
            fileLine = "已选视频：" + selected.name();
        } else {
            fileLine = "在左侧播放列表里选一个视频";
        }
        String shownFile = UiDraw.fit(font, fileLine, RIGHT_W - 24, 1f);
        UiDraw.text(g, font, shownFile, PANE_CX - font.width(shownFile) / 2f, 194, selected != null ? TEXT : DIM, 1f);

        if (selected != null) {
            boolean hover = inside(mx, my, PENDING_BTN_X, PENDING_BTN_Y, PENDING_BTN_W, PENDING_BTN_H);
            drawButton(g, font, PENDING_BTN_X, PENDING_BTN_Y, PENDING_BTN_W, PENDING_BTN_H, "开始播放", true, hover, true);
        }
    }

    private void drawEmptyPane(GuiGraphicsExtractor g, Font font, float mx, float my) {
        drawOutputIcon(g, PANE_CX, 136, 52, 34);
        String title = "选择一块方块墙面播放视频";
        UiDraw.text(g, font, title, PANE_CX - UiDraw.textWidth(font, title, 1.18f) / 2f, 161, TEXT, 1.18f);
        String line1 = "点「选择区域」，在游戏里用准星点方块的两个对角";
        UiDraw.text(g, font, line1, PANE_CX - font.width(line1) / 2f, 180, DIM, 1f);
        String line2 = "回到这里点一个视频，画面就贴在方块上播放";
        UiDraw.text(g, font, line2, PANE_CX - font.width(line2) / 2f, 194, DIM, 1f);
        boolean hover = inside(mx, my, EMPTY_BTN_X, EMPTY_BTN_Y, EMPTY_BTN_W, EMPTY_BTN_H);
        drawButton(g, font, EMPTY_BTN_X, EMPTY_BTN_Y, EMPTY_BTN_W, EMPTY_BTN_H, "选择播放区域", true, hover, true);
        MediaFile selected = selectedFileObj();
        if (selected != null) {
            String hint = UiDraw.fit(font, "已选视频：" + selected.name(), RIGHT_W - 24, 1f);
            UiDraw.text(g, font, hint, PANE_CX - font.width(hint) / 2f, 246, FAINT, 1f);
        }
    }

    private void drawWallPane(GuiGraphicsExtractor g, Font font, float mx, float my, WallItem item) {
        WallSpec spec = item.spec();
        String title = VideoCommandOps.fileName(spec.source());
        if (title == null || title.isEmpty()) {
            title = spec.source();
        }
        title = UiDraw.fit(font, title, RIGHT_W - 32, 1.25f);
        UiDraw.text(g, font, title, RIGHT_X + 16, 112, TEXT, 1.25f);
        String subtitle = "视频墙 · " + item.displayName() + (item.remote() ? " · 服务器同步" : " · 本地");
        subtitle = UiDraw.fit(font, subtitle, RIGHT_W - 32, 1f);
        UiDraw.text(g, font, subtitle, RIGHT_X + 16, 128, DIM, 1f);
        g.fill(RIGHT_X + 16, 140, RIGHT_X + RIGHT_W - 16, 141, PANEL_BORDER);

        WallEntry entry = entry();
        VideoPlayer player = entry == null ? null : entry.player();
        String state;
        if (!spec.enabled()) {
            state = "已停止（按播放可重新开始）";
        } else if (entry == null) {
            state = "等待解码（走到 96 格内）";
        } else if (player.isPaused()) {
            state = "已暂停";
        } else {
            state = "播放中";
        }

        drawInfoRow(g, font, "类型", item.remote() ? "服务器墙 · 位置跟着服务端时间轴" : "本地墙 · 自己控制时间轴", 149);
        drawInfoRow(g, font, "区域", spec.width() + " × " + spec.height() + " 格 · " + faceLabel(spec.face()), 166);
        drawInfoRow(g, font, "状态", state, 183);
        String res = player == null ? "—" : player.width() + " × " + player.height();
        String time = player != null && player.durationMicros() > 0L
                ? VideoFormat.time(authorityPosition()) + " / " + VideoFormat.time(player.durationMicros()) : "—";
        drawInfoRow(g, font, "画面", res + "  ·  " + VideoFormat.time(authorityPosition()) + " / " + VideoFormat.time(duration()), 200);

        UiDraw.roundOutline(g, RIGHT_X + RIGHT_W - 70, 150, 52, 34, 4, 1, ORANGE_OUTLINE);
        UiDraw.playIcon(g, RIGHT_X + RIGHT_W - 43, 167, 15, ORANGE_OUTLINE);
        String output = "输出到方块面";
        UiDraw.text(g, font, output, RIGHT_X + RIGHT_W - 16 - font.width(output), 190, FAINT, 0.95f);
        String tip = "拖动进度条只跳转，预览请按 F10 小控制条";
        String shownTip = UiDraw.fit(font, tip, RIGHT_W - 32, 0.95f);
        UiDraw.text(g, font, shownTip, RIGHT_X + 16, 244, FAINT, 0.95f);
    }

    private void drawInfoRow(GuiGraphicsExtractor g, Font font, String label, String value, float y) {
        UiDraw.text(g, font, label, RIGHT_X + 16, y, FAINT, 1f);
        String shown = UiDraw.fit(font, value, RIGHT_W - 16 - 48 - 96, 1f);
        UiDraw.text(g, font, shown, RIGHT_X + 48, y, TEXT, 1f);
    }

    private void drawUrlField(GuiGraphicsExtractor g, Font font) {
        UiDraw.roundRect(g, URL_X, URL_Y, URL_W, URL_H, 3, 0xFF141417);
        UiDraw.roundOutline(g, URL_X, URL_Y, URL_W, URL_H, 3, 1, urlFocused ? ORANGE : PANEL_BORDER);
        String placeholder = "网络串流：输入或 Ctrl+V 粘贴 http(s) 视频直链，Enter 打开";
        String shown = urlText.isEmpty() ? placeholder : urlText;
        int color = urlText.isEmpty() ? FAINT : TEXT;
        shown = UiDraw.fit(font, shown, URL_W - 10, 0.95f);
        UiDraw.text(g, font, shown, URL_X + 5, URL_Y + 4, color, 0.95f);
        if (urlFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) {
            float caretX = URL_X + 5 + UiDraw.textWidth(font, urlText.isEmpty() ? "" : UiDraw.fit(font, urlText, URL_W - 10, 0.95f), 0.95f);
            UiDraw.line(g, caretX + 1, URL_Y + 3, caretX + 1, URL_Y + URL_H - 3, 1f, ORANGE_HI);
        }
    }

    private void drawStatusBar(GuiGraphicsExtractor g, Font font) {
        String shown = UiDraw.fit(font, statusMessage == null ? "就绪" : statusMessage, W - 190, 0.95f);
        UiDraw.text(g, font, shown, 12, STATUS_Y + 8, DIM, 0.95f);
        String hint = "F10 小控制条 · Esc 关闭";
        UiDraw.text(g, font, hint, W - 12 - UiDraw.textWidth(font, hint, 0.95f), STATUS_Y + 8, FAINT, 0.95f);
    }

    private void drawMenuDropDown(GuiGraphicsExtractor g, Font font, float mx, float my) {
        menuRows = List.of();
        if (openMenu == null) {
            return;
        }
        LabelHit anchor = null;
        for (LabelHit hit : menuHits) {
            if (hit.label().equals(openMenu)) {
                anchor = hit;
                break;
            }
        }
        if (anchor == null) {
            return;
        }
        List<MenuItem> items = menuItems(openMenu);
        float boxW = 150;
        for (MenuItem item : items) {
            if (item.label() != null) {
                boxW = Math.max(boxW, font.width(item.label()) + 36);
            }
        }
        float boxH = 8;
        for (MenuItem item : items) {
            boxH += item.label() == null ? 7 : 18;
        }
        float boxX = Math.max(4, Math.min(anchor.x0() - 4, W - boxW - 4));
        float boxY = MENU_Y + MENU_H;
        UiDraw.shadow(g, Math.round(boxX), Math.round(boxY), Math.round(boxW), Math.round(boxH), 4);
        UiDraw.roundRect(g, Math.round(boxX), Math.round(boxY), Math.round(boxW), Math.round(boxH), 4, 0xFF29292E);
        UiDraw.roundOutline(g, Math.round(boxX), Math.round(boxY), Math.round(boxW), Math.round(boxH), 4, 1, PANEL_BORDER);
        float rowY = boxY + 4;
        List<MenuRow> rows = new ArrayList<>();
        for (MenuItem item : items) {
            if (item.label() == null) {
                g.fill(Math.round(boxX + 10), Math.round(rowY + 3), Math.round(boxX + boxW - 10), Math.round(rowY + 3) + 1, PANEL_BORDER);
                rowY += 7;
                continue;
            }
            boolean hover = inside(mx, my, boxX, rowY, boxW, 18) && item.enabled();
            if (hover) {
                UiDraw.roundRect(g, Math.round(boxX + 4), Math.round(rowY), Math.round(boxW - 8), 18, 3, 0x33FF8800);
            }
            UiDraw.text(g, font, item.label(), boxX + 14, rowY + 5, !item.enabled() ? FAINT : hover ? ORANGE_HI : TEXT, 1f);
            rows.add(new MenuRow(item.label(), item.action(), boxX, rowY, boxW, 18, item.enabled()));
            rowY += 18;
        }
        menuRows = rows;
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
}
