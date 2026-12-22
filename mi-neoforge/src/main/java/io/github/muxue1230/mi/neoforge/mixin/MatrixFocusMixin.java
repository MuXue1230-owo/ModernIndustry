package io.github.muxue1230.mi.neoforge.mixin;

import io.github.muxue1230.mi.neoforge.client.MatrixScreen;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MatrixFocusMixin {
    // A focus loss and return can occur between adjacent client ticks.
    @Inject(method = "setWindowActive", at = @At("HEAD"))
    private void mi$releaseConsole(boolean focused, CallbackInfo ci) {
        if (!focused && ((Minecraft) (Object) this).screen instanceof MatrixScreen screen) screen.releaseInput();
    }
}
