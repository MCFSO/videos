package org.mcfso.videos.mixin;

import net.minecraft.client.Minecraft;

import org.mcfso.videos.client.gui.RegionPicker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 选区模式（{@link RegionPicker}）：玩家在世界里左键/右键选方块角，不让原版挖方块或用物品。
 * SE 26.3 的 Mojmap 名字：Minecraft#startAttack / startUseItem / continueAttack。
 */
@Mixin(Minecraft.class)
public class MinecraftInputMixin {
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void videos$pickRegion(CallbackInfoReturnable<Boolean> cir) {
        if (RegionPicker.active()) {
            RegionPicker.pickPrimary(Minecraft.getInstance());
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void videos$undoRegion(CallbackInfo ci) {
        if (RegionPicker.active()) {
            RegionPicker.undoPrimary(Minecraft.getInstance());
            ci.cancel();
        }
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void videos$blockBreaking(boolean breaking, CallbackInfo ci) {
        if (RegionPicker.active()) {
            ci.cancel();
        }
    }
}
