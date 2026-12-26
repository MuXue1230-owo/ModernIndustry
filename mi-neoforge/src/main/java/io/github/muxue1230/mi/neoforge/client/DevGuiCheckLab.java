package io.github.muxue1230.mi.neoforge.client;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.machines.logic.FacilityStorage;
import io.github.muxue1230.mi.machines.research.Prototype;
import io.github.muxue1230.mi.machines.research.Prototype.Mode;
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
    static final boolean RAM = "1".equals(System.getenv("MI_GUICHECK_MEMORY"));
    private static final Prototype[] DESIGNS = RAM ? new Prototype[]{
            Prototype.of(MEMORY, 0, 0, 7, 1, 1, 2), Prototype.of(MEMORY, 1, 1, 5, 3, 2, 2),
            Prototype.of(MEMORY, 2, 2, 5, 3, 3, 2)
    } : new Prototype[]{
            CASTING.dials(3, 3, 5, 10, 2, 1), POLYMER.dials(4, 6, 5, 3, 10, 0),
            WIRE.dials(3, 3, 5, 2, 4, 2), RECOVERY.dials(7, 2, 5, 0, 1, 0),
            CASTING.dials(3, 3, 5, 10, 2, 1), POLYMER.dials(4, 6, 5, 2, 9, 1),
            WIRE.dials(3, 3, 8, 4, 4, 2), RECOVERY.dials(8, 2, 3, 1, 1, 0),
            CASTING.dials(3, 3, 5, 13, 1, 1), POLYMER.dials(5, 7, 4, 3, 9, 2),
            WIRE.dials(2, 2, 8, 4, 4, 2), RECOVERY.dials(7, 2, 3, 1, 1, 1)
    };
    private static final int PERIOD = 126;
    private static final Mode[] MODES = RAM ? new Mode[]{Mode.STANDARD, Mode.BURST, Mode.DENSE} : new Mode[]{
            Mode.STANDARD, Mode.STANDARD, Mode.STANDARD, Mode.STANDARD,
            Mode.ECO, Mode.ECO, Mode.FAST, Mode.FAST,
            Mode.FAST, Mode.FAST, Mode.ECO, Mode.ECO
    };
    private static final int[] ROUTE_ROWS = {0, 2, 3, 1};
    private static volatile int checked;
    private static volatile String error;

    private DevGuiCheckLab() {}

    private static void checkAndStock(BlockPos base, int index) {
        server((level, player) -> {
            var ports = FacilityStorage.of(level, base);
            var in = ports.itemIn();
            String expected = index == 0 ? CELL.id : DESIGNS[index - 1].subject().id + MODES[index - 1].suffix;
            var id = MiConstants.id(expected);
            int matches = ports.itemOut().count(s -> id.equals(s.get(MiDataComponents.RESEARCH_TOPIC.get())));
            System.out.println("[mi-guicheck] Lab spent=" + in.isEmpty() + " dossier=" + id + " count=" + matches);
            int stored = RAM ? index : index + 1 - (index > 8 ? 4 : 0);
            int expectedMatches = RAM && index == 0 ? 0 : 1;
            if (!in.isEmpty() || matches != expectedMatches || ports.itemOut().count(s -> !s.isEmpty()) != stored) {
                error = "Unexpected trial stock or dossier for " + expected;
                return;
            }
            // The ninth dossier fills the last output slot. Pick up four originals
            // before testing the remaining specializations on the same prototypes.
            if (index == 8) {
                for (int slot = 0; slot < 4; slot++) {
                    var dossier = ports.itemOut().removeItem(slot, 1);
                    if (dossier.isEmpty() || !player.getInventory().add(dossier)) {
                        error = "Failed to collect completed dossiers";
                        return;
                    }
                }
            }
            if (index < DESIGNS.length) {
                var subject = DESIGNS[index].subject();
                var mode = MODES[index];
                var topic = ResearchTopics.INSTANCE.get(MiConstants.id(subject.id + mode.suffix)).orElseThrow();
                int slot = 0;
                if (mode == Mode.STANDARD) {
                    in.setItem(slot++, new ItemStack(Items.NETHER_STAR));
                    in.setItem(slot++, new ItemStack(BuiltInRegistries.ITEM.get(topic.sample().orElseThrow())));
                }
                for (var part : topic.trial()) {
                    in.setItem(slot++, new ItemStack(BuiltInRegistries.ITEM.get(part.item()), part.count() * mode.sets));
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
            if (step == 10) screen.keyPressed(84, 0, 0);
            if (step == 17) shot("lab_tree_completed");
            if (step == 20 && !RAM) screen.mouseClicked(x + 24, y + 12, 0);
            if (step == 26) shot("lab_tree_parts");
            if (step == 29) screen.onClose();
            if (step == 34) screen.onClose();
            if (step == 52) shot("lab_output");
            if (step == 60) mc.stop();
            return;
        }
        var target = DESIGNS[index];
        boolean branch = MODES[index] != Mode.STANDARD;
        String name = "lab_" + target.subject().name().toLowerCase(Locale.ROOT) + MODES[index].suffix;
        int page = Math.clamp(w / 7, 44, 70);
        int tab = (w - 12 - page) / ROUTE_ROWS.length;
        switch (step) {
            case 4 -> {
                if (RAM && !branch) screen.keyPressed(48, 0, 0); // 0 selects the tenth subject
                else if (branch) screen.keyPressed(84, 0, 0);
                else screen.mouseClicked(index == 0 ? x + w - 20 : x + 6 + tab * index + tab / 2, y + 33, 0);
            }
            case 14 -> shot(branch ? name + "_tree" : name + "_sample");
            case 16 -> {
                if (branch && RAM) {
                    int row = (h - 50) / 6;
                    screen.mouseClicked(x + 6 + (w - 12) * (index == 1 ? 55 : 78) / 100,
                            y + 27 + 5 * row + row / 2, 0);
                } else if (branch) {
                    int row = (h - 50) / 4;
                    int dy = Math.min(18, row / 2 - 3) / 2 + 1;
                    int mid = y + 27 + row * ROUTE_ROWS[index % 4] + row / 2;
                    screen.mouseClicked(x + 6 + (w - 12) * 55 / 100, mid + (MODES[index] == Mode.ECO ? -dy : dy), 0);
                } else screen.mouseClicked(x + w - 28, y + h - 14, 0);
            }
            case 83 -> screen.mouseClicked(x + w - 28, y + h - 14, 0);
            case 34, 101 -> {
                if (branch && step == 34) return;
                int ph = Math.min(h - 7, step == 34 ? 163 : 183 + (RAM ? index * 20 : 0));
                screen.mouseClicked(x + w / 2 + 70, y + (h - ph) / 2 + ph - 15, 0);
            }
            case 49 -> shot(name + (branch ? "_baseline" : "_fault"));
            case 52 -> screen.keyPressed(66, 0, 0);
            case 55, 58, 61, 64, 67, 70 ->
                    adjust(screen, target, branch ? DESIGNS[index - (RAM ? 1 : 4)] : target.subject().original(),
                            (step - 55) / 3, x, y, w, h);
            case 74 -> screen.mouseClicked(x + w - 42, y + 52, 0);
            case 80 -> shot(name);
            case 97 -> shot(name + "_confirm");
            case 119 -> shot(name + "_verified");
            default -> {}
        }
    }

    private static void adjust(Screen screen, Prototype target, Prototype initial, int i, int x, int y, int w, int h) {
        int slot = (w - Math.clamp(w / 3, 98, 153) - 28) / 3;
        int height = Math.clamp((h - 91) * 54 / 100, 70, h - 156);
        int diff = target.dial(i) - initial.dial(i);
        for (int j = 0; j < Math.abs(diff); j++) {
            screen.mouseClicked(x + 10 + i % 3 * (slot + 1) + slot / 2, y + 65 + (i < 3 ? 9 : height - 9),
                    diff < 0 ? 1 : 0);
        }
    }
}
