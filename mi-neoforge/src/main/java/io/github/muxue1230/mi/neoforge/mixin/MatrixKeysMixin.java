package io.github.muxue1230.mi.neoforge.mixin;

import io.github.muxue1230.mi.neoforge.client.MatrixScreen;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public abstract class MatrixKeysMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void mi$consoleKey(long window, int key, int scan, int action, int modifiers, CallbackInfo ci) {
        var client = Minecraft.getInstance();
        if (client.screen instanceof MatrixScreen screen && client.getWindow().getWindow() == window
                && screen.routeKey(key, action, modifiers)) ci.cancel();
    }
}
