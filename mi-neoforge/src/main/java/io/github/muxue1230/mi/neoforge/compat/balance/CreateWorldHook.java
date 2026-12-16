package io.github.muxue1230.mi.neoforge.compat.balance;

import io.github.muxue1230.mi.neoforge.compat.MiCompat;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** 在创建世界界面「更多」页的「数据包」按钮下面加一个「现代工业兼容」按钮（只在装了兼容模组时出现）。 */
public final class CreateWorldHook {
    private static Button button;

    private CreateWorldHook() {}

    public static void onInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof CreateWorldScreen screen) || MiCompat.balanceAdapters().isEmpty()) return;
        button = Button.builder(Component.translatable("mi.compat.button"), b -> screen.getMinecraft().setScreen(new CompatBalanceScreen(screen)))
                .bounds(0, 0, 210, 20).build();
        button.visible = false;
        event.addListener(button);
    }

    /** 跟着「数据包」按钮走：它显示（切到「更多」页）时我们就显示在它下面。 */
    public static void onRender(ScreenEvent.Render.Pre event) {
        if (!(event.getScreen() instanceof CreateWorldScreen screen) || button == null) return;
        AbstractWidget anchor = null;
        for (var child : screen.children()) {
            if (child instanceof AbstractWidget w && w != button && w.getMessage().getContents() instanceof TranslatableContents t
                    && t.getKey().equals("selectWorld.dataPacks")) {
                anchor = w;
            }
        }
        button.visible = anchor != null && anchor.visible;
        if (anchor != null) {
            button.setWidth(anchor.getWidth());
            button.setPosition(anchor.getX(), anchor.getY() + anchor.getHeight() + 4);
        }
    }
}
