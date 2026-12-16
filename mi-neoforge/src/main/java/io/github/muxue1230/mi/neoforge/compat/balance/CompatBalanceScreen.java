package io.github.muxue1230.mi.neoforge.compat.balance;

import io.github.muxue1230.mi.neoforge.compat.MiCompat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.WorldDataConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 创建世界时选每个兼容模组的平衡方式；确定后改写新世界启用的数据包。 */
public final class CompatBalanceScreen extends Screen {
    private final CreateWorldScreen parent;
    private final Map<String, CompatBalance.Tier> choice = new LinkedHashMap<>();

    public CompatBalanceScreen(CreateWorldScreen parent) {
        super(Component.translatable("mi.compat.screen.title"));
        this.parent = parent;
        List<String> enabled = parent.getUiState().getSettings().dataConfiguration().dataPacks().getEnabled();
        for (MiCompat.Adapter a : MiCompat.balanceAdapters()) choice.put(a.modId(), CompatBalance.tierOf(a.modId(), enabled));
    }

    @Override
    protected void init() {
        int y = 54;
        int x = width / 2 - 155;
        for (MiCompat.Adapter a : MiCompat.balanceAdapters()) {
            String mod = a.modId();
            addRenderableWidget(CycleButton.builder(CompatBalance.Tier::label)
                    .withValues(CompatBalance.Tier.values())
                    .withInitialValue(choice.get(mod))
                    .withTooltip(t -> net.minecraft.client.gui.components.Tooltip.create(
                            Component.translatable("mi.compat.tier." + t.name().toLowerCase(java.util.Locale.ROOT) + ".tip")))
                    .create(x, y, 310, 20, Component.literal(a.displayName() + " (" + a.level() + ")"), (b, v) -> choice.put(mod, v)));
            y += 24;
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> apply()).bounds(width / 2 - 155, height - 28, 150, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose()).bounds(width / 2 + 5, height - 28, 150, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(font, title, width / 2, 14, 0xFFFFFF);
        int y = 28;
        for (var line : font.split(Component.translatable("mi.compat.screen.hint"), Math.min(width - 20, 320))) {
            g.drawCenteredString(font, line, width / 2, y, 0xA0A0A0);
            y += 10;
        }
        if (choice.isEmpty()) g.drawCenteredString(font, Component.translatable("mi.compat.screen.none"), width / 2, 60, 0xA0A0A0);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    private void apply() {
        WorldDataConfiguration config = parent.getUiState().getSettings().dataConfiguration();
        List<String> enabled = new ArrayList<>(config.dataPacks().getEnabled());
        for (var e : choice.entrySet()) enabled = CompatBalance.applyTier(e.getKey(), e.getValue(), enabled);
        if (enabled.equals(config.dataPacks().getEnabled())) {
            onClose();
            return;
        }
        var pair = parent.getDataPackSelectionSettings(config);
        if (pair == null) {
            onClose();
            return;
        }
        var repo = pair.getSecond();
        repo.setSelected(enabled.stream().filter(repo.getAvailableIds()::contains).toList());
        parent.tryApplyNewDataPacks(repo, false, c -> minecraft.setScreen(parent));
    }
}
