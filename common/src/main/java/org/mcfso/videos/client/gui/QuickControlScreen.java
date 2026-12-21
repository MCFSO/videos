package org.mcfso.videos.client.gui;

import java.util.Locale;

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
import org.mcfso.videos.client.VideoFormat;
import org.mcfso.videos.client.command.VideoCommandOps;
import org.mcfso.videos.client.wall.WallEntry;
import org.mcfso.videos.client.wall.WallRegistry;
import org.mcfso.videos.client.wall.WallSpec;
import org.mcfso.videos.player.VideoPlayer;

/**
 * F10 的小控制条：只有一根进度条、播放/暂停、±10 秒和关闭，不会盖住墙上的画面。
 *
 * <p>按住拖动进度条时直接在这面墙的 {@link VideoPlayer} 上做 {@code previewSeek}：
 * 预览帧就出现在方块面上（没有第二个窗口/预览面板）。松手才把位置应用到墙上；
 * 本地墙直接 seek，服务器墙发 /videosrv seek。按住进度条时冻结 PlaybackSync，
 * 松开/关闭时恢复原来的播放或暂停状态。</p>
 */
public final class QuickControlScreen extends Screen {
    private static final int W = 448;
    private static final int H = 40;
    private static final int CY = 20;

    private static final int PLAY_CX = 22;
    private static final int PLAY_R = 14;
    private static final int BACK_CX = 52;
    private static final int FWD_CX = 78;
    private static final int CURRENT_X = 96;
    private static final int TRACK_X = 130;
    private static final int TRACK_W = 236;
    private static final int TOTAL_X = 372;
    private static final int CLOSE_CX = 426;

    private final Minecraft minecraft = Minecraft.getInstance();

    private boolean initialised;
    private boolean closed;
    private String selectedKey;
    private boolean selectedRemote;

    private boolean scrubbing;
    private boolean draggingSlider;
    private boolean mouseInsideSlider;
    private long originMicros;
    private boolean originPaused;
    private long scrubPosMicros = -1L;
    private long pendingScrubMicros = -1L;
    private float logicalMouseX = -1000f;
    private float logicalMouseY = -1000f;

    private String flashMessage;
    private long flashUntil;

    public QuickControlScreen(String preferredKey) {
        super(Component.literal("Videos Quick Controls"));
        this.selectedKey = preferredKey;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /* ------------------------------ target ------------------------------ */

    private void ensureTarget() {
        if (initialised) {
            return;
        }
        initialised = true;
        if (selectedKey != null && WallRegistry.liveEntry(selectedKey) != null) {
            selectedRemote = WallRegistry.isRemoteKey(selectedKey);
            VideoGuiKeys.remember(selectedKey);
            VideoHud.setControlKey(selectedKey);
            return;
        }
        String key = VideoHud.lookingKey();
        if (key == null || WallRegistry.liveEntry(key) == null) {
            key = VideoGuiKeys.lastKey();
        }
        if (key == null || WallRegistry.liveEntry(key) == null) {
            key = nearestLiveWall();
        }
        selectedKey = key;
        selectedRemote = key != null && WallRegistry.isRemoteKey(key);
        if (key != null) {
            VideoGuiKeys.remember(key);
        }
        VideoHud.setControlKey(key);
    }

    private String nearestLiveWall() {
        if (minecraft.level == null) {
            return null;
        }
        Vec3 eye = minecraft.player != null ? minecraft.player.getEyePosition() : Vec3.ZERO;
        String best = null;
        double bestDistance = Double.MAX_VALUE;
        for (WallSpec spec : WallRegistry.allSpecs()) {
            if (!spec.enabled() || !spec.dimension().equals(minecraft.level.dimension())
                    || WallRegistry.liveEntry(spec.name()) == null) {
                continue;
            }
            var min = spec.min();
            var max = spec.max();
            double dx = (min.getX() + max.getX() + 1) / 2.0 - eye.x;
            double dy = (min.getY() + max.getY() + 1) / 2.0 - eye.y;
            double dz = (min.getZ() + max.getZ() + 1) / 2.0 - eye.z;
            double distance = dx * dx + dy * dy + dz * dz;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = spec.name();
            }
        }
        return best;
    }

    private WallSpec spec() {
        return selectedKey == null ? null : WallRegistry.find(selectedKey);
    }

    private WallEntry entry() {
        return selectedKey == null ? null : WallRegistry.liveEntry(selectedKey);
    }

    private long duration() {
        WallEntry entry = entry();
        return entry == null ? 0L : entry.player().durationMicros();
    }

    private long position() {
        if (scrubbing) {
            return scrubPosMicros;
        }
        WallEntry entry = entry();
        if (entry == null) {
            return 0L;
        }
        long d = entry.player().durationMicros();
        return Math.max(0L, Math.min(entry.player().positionMicros(), Math.max(0L, d)));
    }

    /* ------------------------------ tick / cleanup ------------------------------ */

    @Override
    public void tick() {
        super.tick();
        ensureTarget();
        if (flashMessage != null && System.currentTimeMillis() > flashUntil) {
            flashMessage = null;
        }
        if (!scrubbing) {
            return;
        }
        WallEntry entry = entry();
        if (entry == null) {
            // 墙被删了/服务器重建时换了解码器：结束预览，不提交
            finishScrub(false);
            return;
        }
        VideoPlayer player = entry.player();
        if (!player.isPaused()) {
            player.setPaused(true);
        }
        if (pendingScrubMicros >= 0L) {
            long target = pendingScrubMicros;
            pendingScrubMicros = -1L;
            player.previewSeek(target);
        }
    }

    @Override
    public void removed() {
        cleanup();
        super.removed();
    }

    @Override
    public void onClose() {
        cleanup();
        super.onClose();
    }

    private void cleanup() {
        if (closed) {
            return;
        }
        closed = true;
        if (scrubbing) {
            finishScrub(false);
        }
        VideoHud.setControlKey(null);
        VideoHud.setScrubPreview(false);
    }

    /* ------------------------------ playback ------------------------------ */

    private boolean isPlaying() {
        WallEntry entry = entry();
        return entry != null && !entry.player().isPaused();
    }

    private void togglePlay() {
        if (scrubbing) {
            return;
        }
        WallEntry entry = entry();
        if (entry == null) {
            flash("这面墙现在没在解码");
            return;
        }
        WallSpec spec = spec();
        if (selectedRemote) {
            boolean paused = spec != null ? spec.paused() : entry.player().isPaused();
            sendCommand("videosrv " + (paused ? "resume " : "pause ") + displayName());
        } else {
            if (spec != null && !spec.enabled()) {
                WallRegistry.put(spec.withEnabled(true));
            } else {
                entry.player().togglePaused();
            }
        }
    }

    private String displayName() {
        WallSpec spec = spec();
        if (spec == null) {
            return selectedKey == null ? "" : selectedKey;
        }
        if (!selectedRemote) {
            return spec.name();
        }
        try {
            var remote = org.mcfso.videos.client.ServerWalls.wall(Integer.parseInt(spec.name().substring(3)));
            if (remote != null) {
                return remote.name();
            }
        } catch (RuntimeException ignored) {
        }
        return spec.name();
    }

    private void seekRelative(long delta) {
        if (scrubbing) {
            return;
        }
        WallEntry entry = entry();
        if (entry == null) {
            flash("这面墙现在没在解码");
            return;
        }
        long d = entry.player().durationMicros();
        if (d <= 0L) {
            return;
        }
        long target = Math.max(0L, Math.min(d - 1L, entry.player().positionMicros() + delta));
        if (selectedRemote) {
            sendCommand("videosrv seek " + displayName() + " " + String.format(Locale.ROOT, "%.3f", target / 1_000_000.0));
        } else {
            entry.player().seek(target);
        }
    }

    private void sendCommand(String command) {
        if (minecraft.player == null) {
            return;
        }
        try {
            minecraft.player.connection.sendCommand(command);
        } catch (Throwable t) {
            ExampleMod.LOGGER.warn("videos: quick controls command failed /{}: {}", command, t.toString());
        }
    }

    private void flash(String message) {
        flashMessage = message;
        flashUntil = System.currentTimeMillis() + 1500L;
    }

    /* ------------------------------ F10 scrub preview ------------------------------ */

    private boolean inTrack(float x, float y) {
        return x >= 122f && x <= 372f && y >= 4f && y <= 36f;
    }

    private void updateScrubFromPointer(double pointerX) {
        long d = duration();
        if (d <= 0L) {
            return;
        }
        float ratio = (float) ((pointerX - TRACK_X) / TRACK_W);
        ratio = Math.max(0f, Math.min(1f, ratio));
        long target = Math.max(0L, Math.min(d - 1L, (long) (ratio * d)));
        scrubPosMicros = target;
        pendingScrubMicros = target;
    }

    private void beginScrub(double pointerX) {
        WallEntry entry = entry();
        if (entry == null) {
            flash("这面墙现在没在解码");
            return;
        }
        VideoPlayer player = entry.player();
        long d = player.durationMicros();
        if (d <= 0L) {
            flash("视频还在载入");
            return;
        }
        originMicros = Math.max(0L, Math.min(player.positionMicros(), d));
        originPaused = player.isPaused();
        scrubbing = true;
        draggingSlider = true;
        pendingScrubMicros = -1L;
        scrubPosMicros = originMicros;

        WallRegistry.setScrubHold(selectedKey, true);
        VideoHud.setScrubPreview(true);
        player.setPaused(true);
        updateScrubFromPointer(pointerX);

        // 鼠标按下立即给一帧反馈，后续拖动每 tick 最多一次 seek
        long target = scrubPosMicros;
        pendingScrubMicros = -1L;
        player.previewSeek(target);
    }

    /** 松手提交或取消预览：恢复被冻结的低层播放状态 */
    private void finishScrub(boolean commit) {
        WallEntry entry = entry();
        String key = selectedKey;
        boolean remote = selectedRemote;
        if (commit && entry != null) {
            if (remote) {
                sendCommand("videosrv seek " + displayName() + " "
                        + String.format(Locale.ROOT, "%.3f", scrubPosMicros / 1_000_000.0));
            } else {
                entry.player().seek(scrubPosMicros);
            }
        }
        if (entry != null && !remote) {
            if (!commit) {
                entry.player().seek(originMicros);
            }
            entry.player().setPaused(originPaused);
        }
        if (key != null) {
            WallRegistry.setScrubHold(key, false);
        }
        scrubbing = false;
        draggingSlider = false;
        pendingScrubMicros = -1L;
        VideoHud.setScrubPreview(false);
        if (commit) {
            flash("已跳转到 " + VideoFormat.time(scrubPosMicros));
        }
    }

    /* ------------------------------ input ------------------------------ */

    private record Layout(float scale, float ox, float oy) {
        static Layout of(int width, int height) {
            float s = Math.min(1.15f, (width - 16f) / W);
            s = Math.max(0.55f, s);
            float ox = (width - W * s) / 2f;
            float oy = height - H * s - 8f;
            return new Layout(s, ox, oy);
        }
    }

    private Layout layout() {
        return Layout.of(width, height);
    }

    private float lx(double screenX) {
        return (float) ((screenX - layout().ox) / layout().scale);
    }

    private float ly(double screenY) {
        return (float) ((screenY - layout().oy) / layout().scale);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        logicalMouseX = lx(mouseX);
        logicalMouseY = ly(mouseY);
        mouseInsideSlider = inTrack(logicalMouseX, logicalMouseY);
        if (scrubbing && draggingSlider) {
            updateScrubFromPointer(logicalMouseX);
        }
        super.mouseMoved(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        ensureTarget();
        if (event.button() != 0) {
            return super.mouseClicked(event, doubleClick);
        }
        float x = lx(event.x());
        float y = ly(event.y());
        logicalMouseX = x;
        logicalMouseY = y;
        if (x >= CLOSE_CX - 14 && x <= CLOSE_CX + 14 && y >= 6 && y <= 34) {
            onClose();
            return true;
        }
        if (inTrack(x, y)) {
            beginScrub(x);
            return true;
        }
        float dx = x - PLAY_CX;
        float dy = y - CY;
        if (dx * dx + dy * dy <= (PLAY_R + 2) * (PLAY_R + 2)) {
            togglePlay();
            return true;
        }
        if (Math.abs(x - BACK_CX) <= 13 && Math.abs(y - CY) <= 15) {
            seekRelative(-10_000_000L);
            return true;
        }
        if (Math.abs(x - FWD_CX) <= 13 && Math.abs(y - CY) <= 15) {
            seekRelative(10_000_000L);
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        float x = lx(event.x());
        logicalMouseX = x;
        logicalMouseY = ly(event.y());
        if (draggingSlider && scrubbing) {
            updateScrubFromPointer(x);
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (scrubbing && draggingSlider) {
            finishScrub(true);
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        ensureTarget();
        if (VideoGuiKeys.OPEN_PLAYER.matches(event)) {
            cleanup();
            minecraft.gui.setScreen(new VlcPlayerScreen());
            return true;
        }
        if (VideoGuiKeys.SCRUB_PREVIEW.matches(event) || InputConstants.getKey(event).getValue() == InputConstants.KEY_ESCAPE) {
            onClose();
            return true;
        }
        int code = InputConstants.getKey(event).getValue();
        if (code == InputConstants.KEY_SPACE) {
            togglePlay();
            return true;
        }
        if (code == InputConstants.KEY_LEFT) {
            seekRelative(-10_000_000L);
            return true;
        }
        if (code == InputConstants.KEY_RIGHT) {
            seekRelative(10_000_000L);
            return true;
        }
        return super.keyPressed(event);
    }

    /* ------------------------------ rendering ------------------------------ */

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        // 不铺默认的模糊/暗色背景：F10 小控制条打开时，方块上的视频要保持清晰可见（拖动时它本身就是预览）
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        ensureTarget();
        WallEntry entry = entry();
        if (entry != null) {
            entry.upload();
        }
        Layout l = layout();
        float mx = (float) ((mouseX - l.ox) / l.scale);
        float my = (float) ((mouseY - l.oy) / l.scale);
        if (logicalMouseX < -500f) {
            logicalMouseX = mx;
            logicalMouseY = my;
        }
        g.pose().pushMatrix();
        g.pose().translate(l.ox, l.oy);
        g.pose().scale(l.scale, l.scale);
        draw(g, mx, my, entry);
        g.pose().popMatrix();
    }

    private void draw(GuiGraphicsExtractor g, float mx, float my, WallEntry entry) {
        Font font = minecraft.font;
        boolean hoverInside = scrubbing || mouseInsideSlider;
        boolean ready = entry != null && entry.player().durationMicros() > 0L;

        // Material Design 3 compact surface: surfaceContainerHigh pill + M3 state layers.
        UiDraw.shadow(g, 0, 0, W, H, 20);
        UiDraw.roundRect(g, 0, 0, W, H, 20, M3.alpha(M3.SURFACE_CONTAINER_HIGH, 0.96f));
        UiDraw.roundOutline(g, 0, 0, W, H, 20, 1, M3.OUTLINE_VARIANT);

        // 播放 / 暂停
        boolean playHover = inside(mx, my, PLAY_CX, CY, PLAY_R + 2);
        int playColor = !ready ? M3.alpha(M3.ON_SURFACE, M3.DISABLED_CONTAINER)
                : playHover ? M3.layer(M3.PRIMARY, M3.ON_PRIMARY, M3.STATE_HOVER) : M3.PRIMARY;
        UiDraw.circle(g, PLAY_CX, CY, PLAY_R, playColor);
        int playIcon = ready ? M3.ON_PRIMARY : M3.alpha(M3.ON_SURFACE, M3.DISABLED_CONTENT);
        if (ready && isPlaying()) {
            UiDraw.pauseIcon(g, PLAY_CX, CY, 12, playIcon);
        } else {
            UiDraw.playIcon(g, PLAY_CX + 1, CY, 13, playIcon);
        }

        // ±10 秒
        boolean backHover = inside(mx, my, BACK_CX, CY, 13);
        boolean fwdHover = inside(mx, my, FWD_CX, CY, 13);
        if (backHover) {
            UiDraw.circle(g, BACK_CX, CY, 13, M3.alpha(M3.ON_SURFACE, M3.STATE_HOVER));
        }
        if (fwdHover) {
            UiDraw.circle(g, FWD_CX, CY, 13, M3.alpha(M3.ON_SURFACE, M3.STATE_HOVER));
        }
        int skipColor = ready ? M3.ON_SURFACE : M3.alpha(M3.ON_SURFACE, M3.DISABLED_CONTENT);
        UiDraw.skipIcon(g, BACK_CX, CY, 11, false, skipColor);
        UiDraw.skipIcon(g, FWD_CX, CY, 11, true, skipColor);

        // 时间
        long pos = position();
        long dur = duration();
        String current = VideoFormat.time(pos);
        String total = VideoFormat.time(dur);
        UiDraw.text(g, font, current, CURRENT_X, CY - 4.5f, scrubbing ? M3.TERTIARY : M3.ON_SURFACE_VARIANT, 1f);
        UiDraw.text(g, font, total, TOTAL_X, CY - 4.5f, M3.alpha(M3.ON_SURFACE_VARIANT, 0.78f), 1f);

        // 进度条
        float ratio = dur > 0L ? Math.max(0f, Math.min(1f, (float) ((double) pos / dur))) : 0f;
        float hx = TRACK_X + ratio * TRACK_W;
        int accent = scrubbing ? M3.TERTIARY : M3.PRIMARY;
        UiDraw.roundRect(g, TRACK_X, CY - 2, TRACK_W, 4, 2, M3.SECONDARY_CONTAINER);
        if (ratio > 0f) {
            UiDraw.roundRect(g, TRACK_X, CY - 2, Math.max(4, Math.round(ratio * TRACK_W)), 4, 2, accent);
        }
        if (ready) {
            if (hoverInside) {
                UiDraw.circle(g, Math.round(hx), CY, 12, M3.alpha(accent, 0.10f));
            }
            // ModernUI SliderThumbDrawable: vertical 4dp bar, narrows to 2dp while pressed/dragging
            int handleWidth = scrubbing ? 2 : 4;
            UiDraw.roundRect(g, Math.round(hx) - handleWidth / 2, CY - 12, handleWidth, 24, 1, accent);
        } else if (entry == null) {
            String text = "没在解码的视频墙 · F10 / Esc 关闭";
            UiDraw.text(g, font, text, (TRACK_X + TRACK_X + TRACK_W) / 2f - font.width(text) / 2f,
                    CY - 4.5f, M3.ON_SURFACE_VARIANT, 1f);
        }

        // 关闭
        boolean closeHover = inside(mx, my, CLOSE_CX, CY, 14);
        if (closeHover) {
            UiDraw.circle(g, CLOSE_CX, CY, 13, M3.alpha(M3.ON_SURFACE, M3.STATE_HOVER));
        }
        UiDraw.closeIcon(g, CLOSE_CX, CY, 8, M3.ON_SURFACE_VARIANT);

        // 操作反馈：M3 snackbar（反向色），显示在进度条上方
        if (flashMessage != null && System.currentTimeMillis() < flashUntil) {
            int textWidth = font.width(flashMessage);
            int toastWidth = textWidth + 20;
            int tx = (W - toastWidth) / 2;
            int ty = -24;
            UiDraw.roundRect(g, tx, ty, toastWidth, 17, 8, M3.INVERSE_SURFACE);
            UiDraw.text(g, font, flashMessage, tx + 10, ty + 4, M3.INVERSE_ON_SURFACE, 1f);
        }
    }

    private static boolean inside(float x, float y, float cx, float cy, float radius) {
        float dx = x - cx;
        float dy = y - cy;
        return dx * dx + dy * dy <= radius * radius;
    }
}
