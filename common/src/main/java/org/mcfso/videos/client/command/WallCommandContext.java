package org.mcfso.videos.client.command;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * 命令执行时的“反馈通道”，把 {@code /videos ...} 的逻辑和两个加载器各自的
 * 命令源类型（Fabric 的 {@code FabricClientCommandSource} / NeoForge 的 {@code CommandSourceStack}）解耦。
 */
public interface WallCommandContext {
    /** 成功提示（绿色） */
    void ok(String message);

    /** 错误提示（红色） */
    void error(String message);

    /** 准星命中的方块面；没对着方块返回 null */
    default BlockHitResult crosshair() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return null;
        }
        HitResult hit = minecraft.player.pick(48.0, 1.0f, false);
        return hit instanceof BlockHitResult blockHit ? blockHit : null;
    }
}
