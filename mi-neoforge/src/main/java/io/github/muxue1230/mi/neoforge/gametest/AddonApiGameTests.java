package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.energy.CurrentType;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.EnergyPort;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.api.inventory.CommitResult;
import io.github.muxue1230.mi.api.storage.StorageApi;
import io.github.muxue1230.mi.api.storage.StorageEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AddonApiGameTests {
    private AddonApiGameTests() {}

    @GameTest(template = TEMPLATE)
    public static void reservationSnapshotsCannotRetargetOrReleaseSomeoneElsesDimension(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        put(h, pos, Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) level.getBlockEntity(pos);
        var named = new ItemStack(Items.IRON_INGOT, 5);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("A"));
        chest.setItem(0, named.copy());
        chest.setItem(1, new ItemStack(Items.IRON_INGOT, 8));
        var inventory = MiApi.inventory();
        var token = inventory.reserve(level, pos, named, 3, 80).orElseThrow();
        named.remove(DataComponents.CUSTOM_NAME);
        token.template().remove(DataComponents.CUSTOM_NAME);
        inventory.reservations(level, pos).getFirst().template().setCount(0);
        inventory.view(level, pos, null).get(0).setCount(0);
        var other = level.getServer().getLevel(Level.NETHER);
        check(h, other != null && !inventory.release(other, token.id())
                && inventory.commit(other, token.id(), null).status() == CommitResult.Status.NOT_FOUND,
                "A dimension cannot consume or cancel a foreign reservation");
        check(h, inventory.available(level, pos, chest.getItem(0)) == 2
                && inventory.available(level, pos, chest.getItem(1)) == 8, "Leaked live template");
        var result = inventory.commit(level, token.id(), null);
        check(h, result.committed() && result.total() == 3
                && result.items().getFirst().has(DataComponents.CUSTOM_NAME)
                && chest.getItem(0).getCount() == 2 && chest.getItem(1).getCount() == 8, "Wrong item was debited");
        check(h, !inventory.commit(level, token.id(), null).committed(), "Duplicate debit");
        var expiring = inventory.reserve(level, pos, chest.getItem(1), 8, 2).orElseThrow();
        h.runAfterDelay(3, () -> {
            check(h, !inventory.release(level, expiring.id()) && inventory.available(level, pos, named) == 8,
                    "Expired reservation retained stock");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void storageRegistryMatchesLoadedProvider(GameTestHelper h) {
        var storage = MiApi.storage();
        var conditions = storage.conditions();
        for (var rule : conditions) {
            check(h, storage.condition(rule.id()).orElseThrow() == rule, "Storage condition lookup " + rule.id());
        }
        check(h, conditions.stream().map(rule -> rule.id()).distinct().count() == conditions.size(),
                "Duplicate storage condition");
        String expected = System.getProperty("mi.storageTestJar");
        if (expected != null) {
            // Do not infer a provider from a condition registered by a consumer such as Icebox.
            var ids = net.neoforged.fml.ModList.get().getMods().stream().filter(mod -> {
                try {
                    return Files.isSameFile(Path.of(expected), mod.getOwningFile().getFile().getFilePath());
                } catch (java.io.IOException ignored) {
                    return false;
                }
            }).map(mod -> mod.getModId()).sorted().toList();
            check(h, !ids.isEmpty(), "NeoForge did not load the requested Storage JAR");
            check(h, storage.installed(), "Requested " + ids + " loaded but no Storage provider announced itself");
            io.github.muxue1230.mi.core.MiCore.LOGGER.info(
                    "[MI-COMPAT-RUN] Storage provider {} registered with {} conditions", ids, conditions.size());
        }
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void storageEventListenersObserveIndependentItemAndPositionSnapshots(GameTestHelper h) {
        var bus = new StorageApi();
        var pos = new BlockPos.MutableBlockPos(3, 2, 1);
        var stack = new ItemStack(Items.ICE, 5);
        var event = new StorageEvent(StorageEvent.Kind.STORE, h.getLevel(), pos, stack);
        pos.set(8, 1, 2);
        stack.shrink(1);
        var seen = new ArrayList<Integer>();
        bus.addListener(e -> {
            seen.add(e.stack().getCount());
            e.stack().shrink(3);
            bus.addListener(later -> seen.add(10));
        });
        bus.addListener(e -> seen.add(e.stack().getCount()));
        bus.fire(event);
        check(h, seen.equals(List.of(5, 5)) && stack.getCount() == 4
                && event.warehouse().equals(new BlockPos(3, 2, 1)), "A listener changed the provider's data");
        bus.fire(new StorageEvent(StorageEvent.Kind.RETRIEVE, h.getLevel(), pos, stack));
        check(h, seen.equals(List.of(5, 5, 4, 4, 10)), "Listener registration must affect the next event only");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void legacyEnergyPortRequiresNoNewImplementation(GameTestHelper h) {
        EnergyPort port = new EnergyPort() {
            public EnergyMedium medium() { return EnergyMedium.ELECTRIC; }
            public VoltageTier tier() { return VoltageTier.LV; }
            public long acceptable() { return 0; }
            public long available() { return 0; }
            public long insert(long joules, boolean simulate) { return 0; }
            public long extract(long joules, boolean simulate) { return 0; }
        };
        check(h, port.currentType() == CurrentType.ANY && port.medium().id().getNamespace().equals("mi")
                && port.tier().getSerializedName().equals("lv"), "Legacy energy contract changed");
        h.succeed();
    }
}
