package org.mcfso.videos.client.gui;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * 播放器的两个全局按键（都可以在「选项 → 控制」里重绑）：
 * <ul>
 *   <li><b>V</b> —— 打开/关闭 VLC 布局 + Material Design 3 的主界面（媒体库、视频墙、选择区域）</li>
 *   <li><b>F10</b> —— 打开/关闭屏幕底部的小控制条：播放/暂停、±10 秒、进度条；
 *       按住拖动进度条时预览直接显示在方块上的视频墙</li>
 * </ul>
 */
public final class VideoGuiKeys {
    public static final KeyMapping OPEN_PLAYER = new KeyMapping("key.videos.open_player",
            InputConstants.KEY_V, KeyMapping.Category.MISC);
    public static final KeyMapping SCRUB_PREVIEW = new KeyMapping("key.videos.scrub_preview",
            InputConstants.KEY_F10, KeyMapping.Category.MISC);

    private static String lastKey;

    private VideoGuiKeys() {
    }

    public static String lastKey() {
        return lastKey;
    }

    public static void remember(String key) {
        lastKey = key;
    }

    /** 客户端 tick 调：处理全局开关键和选区提示 */
    public static void tick(Minecraft minecraft) {
        VideoHud.tick(minecraft);
        boolean openRequested = false;
        boolean quickRequested = false;
        while (OPEN_PLAYER.consumeClick()) {
            openRequested = true;
        }
        while (SCRUB_PREVIEW.consumeClick()) {
            quickRequested = true;
        }
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        if (RegionPicker.active()) {
            if (openRequested || quickRequested) {
                RegionPicker.cancel(minecraft, true);
            }
            return;
        }
        if (minecraft.gui.screen() != null) {
            return;
        }
        if (quickRequested) {
            minecraft.gui.setScreen(new QuickControlScreen(VideoHud.lookingKey()));
        } else if (openRequested) {
            minecraft.gui.setScreen(new VlcPlayerScreen());
        }
    }
}
