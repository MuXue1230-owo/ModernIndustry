package io.github.muxue1230.mi.neoforge.client;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.machines.logic.FacilityStorage;
import io.github.muxue1230.mi.machines.research.Prototype;
import io.github.muxue1230.mi.machines.research.ResearchTopics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Locale;

import static io.github.muxue1230.mi.machines.research.Prototype.Subject.*;
import static io.github.muxue1230.mi.neoforge.client.DevGuiCheck.server;
import static io.github.muxue1230.mi.neoforge.client.DevGuiCheck.shot;

/** Continue from the network tab. Only stock the ports on the server. Use the actual
 * client widgets for paging, both confirmations, probe changes and every dial edit. */
final class DevGuiCheckLab {
    private static final Prototype[] DESIGNS = {
            CASTING.dials(3, 3, 5, 10, 2, 1), POLYMER.dials(4, 6, 5, 3, 10, 0),
            WIRE.dials(3, 3, 5, 2, 4, 2), RECOVERY.dials(7, 2, 5, 0, 1, 0)
    };
    private static final int PERIOD = 126;
    private static volatile int checked;
    private static volatile String error;

    private DevGuiCheckLab() {}

    private static void checkAndStock(BlockPos base, int index) {
        server((level, player) -> {
            var ports = FacilityStorage.of(level, base);
            var in = ports.itemIn();
            String expected = index == 0 ? CELL.id : DESIGNS[index - 1].subject().id;
            var id = MiConstants.id(expected);
            int matches = ports.itemOut().count(s -> id.equals(s.get(MiDataComponents.RESEARCH_TOPIC.get())));
            System.out.println("[mi-guicheck] Lab spent=" + in.isEmpty() + " dossier=" + id + " count=" + matches);
            if (!in.isEmpty() || matches != 1 || ports.itemOut().count(s -> !s.isEmpty()) != index + 1) {
                error = "Unexpected trial stock or dossier for " + expected;
                return;
            }
            if (index < DESIGNS.length) {
                var subject = DESIGNS[index].subject();
                var topic = ResearchTopics.INSTANCE.get(MiConstants.id(subject.id)).orElseThrow();
                in.setItem(0, new ItemStack(Items.NETHER_STAR));
                in.setItem(1, new ItemStack(BuiltInRegistries.ITEM.get(topic.sample().orElseThrow())));
                int slot = 2;
                for (var part : topic.trial()) {
                    in.setItem(slot++, new ItemStack(BuiltInRegistries.ITEM.get(part.item()), part.count()));
                }
            }
            checked = index + 1;
        });
    }

    static void tick(Minecraft mc, BlockPos base, int tick, int x, int y, int w, int h) {
        int index = tick / PERIOD, step = tick % PERIOD;
        if (error != null) throw new IllegalStateException(error);
        if (step == 0) checkAndStock(base, index);
        if (step == 9 && checked != index + 1) throw new IllegalStateException("Lab verification timed out");
        var screen = mc.screen;
        if (index == DESIGNS.length) {
            if (step == 10) screen.onClose();
            if (step == 28) shot("lab_output");
            if (step == 36) mc.stop();
            return;
        }
        var target = DESIGNS[index];
        String name = "lab_" + target.subject().name().toLowerCase(Locale.ROOT);
        int page = Math.clamp(w / 7, 44, 70);
        int tab = (w - 12 - page) / DESIGNS.length;
        switch (step) {
            case 4 -> screen.mouseClicked(index == 0 ? x + w - 20 : x + 6 + tab * index + tab / 2, y + 33, 0);
            case 14 -> shot(name + "_sample");
            case 16, 83 -> screen.mouseClicked(x + w - 28, y + h - 14, 0);
            case 34, 101 -> {
                int ph = Math.min(h - 7, step == 34 ? 163 : 183);
                screen.mouseClicked(x + w / 2 + 70, y + (h - ph) / 2 + ph - 15, 0);
            }
            case 49 -> shot(name + "_fault");
            case 52 -> screen.keyPressed(66, 0, 0);
            case 55, 58, 61, 64, 67, 70 -> adjust(screen, target, (step - 55) / 3, x, y, w, h);
            case 74 -> screen.mouseClicked(x + w - 42, y + 52, 0);
            case 80 -> shot(name);
            case 97 -> shot(name + "_confirm");
            case 119 -> shot(name + "_verified");
            default -> {}
        }
    }

    private static void adjust(Screen screen, Prototype target, int i, int x, int y, int w, int h) {
        int slot = (w - Math.clamp(w / 3, 98, 153) - 28) / 3;
        int height = Math.clamp((h - 91) * 54 / 100, 70, h - 156);
        int diff = target.dial(i) - target.subject().original().dial(i);
        for (int j = 0; j < Math.abs(diff); j++) {
            screen.mouseClicked(x + 10 + i % 3 * (slot + 1) + slot / 2, y + 65 + (i < 3 ? 9 : height - 9),
                    diff < 0 ? 1 : 0);
        }
    }
}
