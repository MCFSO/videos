package org.mcfso.videos.client.gui;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * 播放器 GUI 的按键：
 * <ul>
 *   <li>V —— 打开/关闭播放器（默认键，可在“控制”里改）</li>
 *   <li>F10 —— 在 GUI 里切换「预览拖动」模式（拖动进度条时逐帧预览）</li>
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

    /** 客户端 tick 调：处理全局开关键 */
    public static void tick(Minecraft minecraft) {
        boolean openRequested = false;
        while (OPEN_PLAYER.consumeClick()) {
            openRequested = true;
        }
        while (SCRUB_PREVIEW.consumeClick()) {
            // 全局按键只用于打开；预览模式在 Screen 打开时处理
        }
        if (!openRequested) {
            return;
        }
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        if (minecraft.gui.screen() != null) {
            return;
        }
        minecraft.gui.setScreen(new VideoPlayerScreen());
    }
}
