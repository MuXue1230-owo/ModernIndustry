package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.MiConstants;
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

/** Refined Storage 2 兼容（需要 -Pwith_rs 运行；未安装时跳过并记录日志）。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RsGameTests {
    private RsGameTests() {}

    /** 阶段 4 / D2 验收：创造控制器 + 磁盘驱动器（插 1k 存储盘）组成的 RS2 网络，现代工业库存接口从驱动器和控制器上都能读到整网物品。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void inventoryReadsRsNetwork(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "refinedstorage", "RsGameTests.inventoryReadsRsNetwork")) return;
        Probe.run(h);
    }

    static final class Probe {
        static void run(GameTestHelper h) {
            var level = h.getLevel();
            BlockPos ctrl = h.absolutePos(new BlockPos(2, 1, 2));
            BlockPos drive = ctrl.east();
            ProcessGameTests.put(h, ctrl, block("refinedstorage:creative_controller").defaultBlockState());
            ProcessGameTests.put(h, drive, block("refinedstorage:disk_drive").defaultBlockState());
            var driveBe = (com.refinedmods.refinedstorage.common.storage.diskdrive.AbstractDiskDriveBlockEntity) level.getBlockEntity(drive);
            check(h, driveBe != null, "RS2 磁盘驱动器方块实体应存在");
            h.runAfterDelay(10, () -> {
                // 等 RS2 网络节点初始化并连网后初始化磁盘并插入，触发 StorageRepository 分配与 onDiskChanged
                ItemStack disk = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("refinedstorage:1k_storage_disk")));
                disk.inventoryTick(level, net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level), 0, false);
                driveBe.getDiskInventory().setItem(0, disk);
            });
            h.runAfterDelay(25, () -> {
                var cap = com.refinedmods.refinedstorage.neoforge.api.RefinedStorageNeoForgeApi.INSTANCE.getNetworkNodeContainerProviderCapability();
                var provider = level.getCapability(cap, drive, null);
                if (provider == null) {
                    for (Direction d : Direction.values()) {
                        provider = level.getCapability(cap, drive, d);
                        if (provider != null) break;
                    }
                }
                check(h, provider != null, "RS2 磁盘驱动器应暴露 NetworkNodeContainerProvider 能力");
                com.refinedmods.refinedstorage.api.network.Network net = null;
                for (var c : provider.getContainers()) {
                    if (c.getNode() != null && c.getNode().getNetwork() != null) {
                        net = c.getNode().getNetwork();
                        break;
                    }
                }
                check(h, net != null, "RS2 磁盘驱动器应已接入网络");
                var storage = net.getComponent(com.refinedmods.refinedstorage.api.network.storage.StorageNetworkComponent.class);
                check(h, storage != null, "RS2 网络应包含 StorageNetworkComponent");
                long inserted = storage.insert(
                        new com.refinedmods.refinedstorage.common.support.resource.ItemResource(Items.IRON_INGOT),
                        100,
                        com.refinedmods.refinedstorage.api.core.Action.EXECUTE,
                        com.refinedmods.refinedstorage.api.storage.Actor.EMPTY);
                check(h, inserted == 100, "应向 RS2 网络存进 100 铁锭，实际 " + inserted);
            });
            h.runAfterDelay(40, () -> {
                long fromDrive = MiApi.inventory().view(level, drive, Direction.WEST).count(s -> s.is(Items.IRON_INGOT));
                long fromCtrl = MiApi.inventory().view(level, ctrl, Direction.UP).count(s -> s.is(Items.IRON_INGOT));
                check(h, fromDrive == 100 && fromCtrl == 100,
                        "驱动器 / 控制器上都应读到 100 铁锭，实际 " + fromDrive + " / " + fromCtrl);
                h.succeed();
            });
        }

        private static net.minecraft.world.level.block.Block block(String id) {
            return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
        }
    }
}
