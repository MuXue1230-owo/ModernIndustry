package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.neoforge.compat.MiCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

/** 应用能源 2 兼容（需要 -Pwith_ae2 运行；没装时直接通过）。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class Ae2GameTests {
    private Ae2GameTests() {}

    /** 创造能源元件 + ME 驱动器（插 1k 存储元件）组成的网络：现代工业的库存接口从驱动器和元件上都能读到整个网络的物品。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void inventoryReadsMeNetwork(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "ae2", "Ae2GameTests.inventoryReadsMeNetwork")) return;
        Probe.run(h);
    }

    static final class Probe {
        static void run(GameTestHelper h) {
            var level = h.getLevel();
            BlockPos cell = h.absolutePos(new BlockPos(2, 1, 2));
            BlockPos drive = cell.east();
            ProcessGameTests.put(h, cell, block("ae2:creative_energy_cell").defaultBlockState());
            ProcessGameTests.put(h, drive, block("ae2:drive").defaultBlockState());
            var d = (appeng.blockentity.storage.DriveBlockEntity) level.getBlockEntity(drive);
            d.getInternalInventory().setItemDirect(0, new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("ae2:item_storage_cell_1k"))));
            h.runAfterDelay(30, () -> {
                var host = level.getCapability(appeng.api.AECapabilities.IN_WORLD_GRID_NODE_HOST, drive, null);
                var node = host == null ? null : host.getGridNode(null);
                if (node == null && host != null) for (Direction dir : Direction.values()) if ((node = host.getGridNode(dir)) != null) break;
                check(h, node != null && node.isActive(), "ME 网络应已通电：host=" + host + " node=" + node
                        + (node == null ? "" : " powered=" + node.isPowered() + " online=" + node.isOnline() + " grid=" + node.getGrid().size()));
                long in = node.getGrid().getStorageService().getInventory().insert(appeng.api.stacks.AEItemKey.of(Items.IRON_INGOT), 100,
                        appeng.api.config.Actionable.MODULATE, appeng.api.networking.security.IActionSource.empty());
                check(h, in == 100, "应存进 100 铁锭，实际 " + in);
            });
            h.runAfterDelay(40, () -> {
                long a = MiApi.inventory().view(level, drive, Direction.WEST).count(s -> s.is(Items.IRON_INGOT));
                long b = MiApi.inventory().view(level, cell, Direction.UP).count(s -> s.is(Items.IRON_INGOT));
                check(h, a == 100 && b == 100, "驱动器 / 能源元件上都应读到 100 铁锭，实际 " + a + " / " + b);
                h.succeed();
            });
        }

        private static net.minecraft.world.level.block.Block block(String id) {
            return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
        }
    }
}
