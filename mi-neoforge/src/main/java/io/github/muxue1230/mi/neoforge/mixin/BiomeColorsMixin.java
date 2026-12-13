package io.github.muxue1230.mi.neoforge.mixin;

import io.github.muxue1230.mi.machines.gui.client.WaterTint;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 水体变色（主规格 8.9）：原版水方块颜色和 NeoForge 水的流体颜色都取自这里。
 * 在群系水色算完之后按所在区块的水体污染等级混色；群系色缓存不受影响。
 */
@Mixin(BiomeColors.class)
public abstract class BiomeColorsMixin {
    @Inject(method = "getAverageWaterColor", at = @At("RETURN"), cancellable = true)
    private static void mi$pollutedWater(BlockAndTintGetter getter, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        int original = cir.getReturnValueI();
        int tinted = WaterTint.apply(original, pos);
        if (tinted != original) cir.setReturnValue(tinted);
    }
}
