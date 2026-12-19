package io.github.muxue1230.mi.neoforge;

import io.github.muxue1230.mi.core.config.MiConfigurable;
import io.github.muxue1230.mi.core.gui.GuiDevices;
import io.github.muxue1230.mi.logistics.port.PortBlockEntity;
import io.github.muxue1230.mi.machines.control.ConfigCopierItem;
import io.github.muxue1230.mi.multiblock.block.ControllerBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.multiblock.world.StructureInstance;
import io.github.muxue1230.mi.multiblock.world.StructureWorld;
import io.github.muxue1230.mi.multiblock.world.StructureWorlds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * 右键已成型多方块的任意成员 = 右键它的控制器：
 * <ul>
 *   <li>扳手右键结构里任意一格（包括控制器、还没成型的结构、模块化结构新加的段）：成型 / 重新成型，失败时在聊天栏报错；
 *       控制器自己认得扳手的（变电站跳闸后合闸、换流站切换方向）先做那件事。自带扳手操作的方块
 *       （断路器、齿轮箱、阀门和 {@code mi:wrench_interactive} 标签里的方块）照旧做它们自己的事；</li>
 *   <li>空手右键：打开设施控制面板；</li>
 *   <li>潜行空手右键：端口打开端口自己的界面，其他成员在聊天栏报状态（与潜行右键控制器相同）；</li>
 *   <li>手持物品：只有控制器认得的物品（耗损部件的替换件等）被拦下热替换，其余照常（放方块、用工具）。</li>
 * </ul>
 * 除扳手外，未成型的方块不受影响。
 */
public final class MemberInteraction {
    private MemberInteraction() {}

    static void onRightClick(PlayerInteractEvent.RightClickBlock e) {
        // 两端都跳过设备的打开界面、设过滤等默认动作，仍由正常物品交互检查权限并调用 useOn。
        if (e.getItemStack().getItem() instanceof io.github.muxue1230.mi.machines.blueprint.FactoryBlueprintItem
                && (e.getEntity().isShiftKeyDown() || e.getLevel().getBlockEntity(e.getPos())
                    instanceof io.github.muxue1230.mi.machines.blueprint.FactoryBuilderBlock.Builder)) {
            e.setUseBlock(TriState.FALSE);
            return;
        }
        if (e.getItemStack().getItem() instanceof ConfigCopierItem && e.getLevel().getBlockEntity(e.getPos()) instanceof MiConfigurable) {
            e.setUseBlock(TriState.FALSE);
            return;
        }
        if (!(e.getEntity() instanceof ServerPlayer player) || !(e.getLevel() instanceof ServerLevel level)) return;
        if (handle(level, player, e.getPos(), e.getHand(), e.getItemStack())) {
            e.setCanceled(true);
            e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
        }
    }

    /** @return true = 已处理，原本的方块交互不再进行 */
    public static boolean handle(ServerLevel level, ServerPlayer player, BlockPos pos, InteractionHand hand, ItemStack stack) {
        if (stack.is(io.github.muxue1230.mi.multiblock.MiMultiblock.WRENCH.get()) && !player.isShiftKeyDown()) {
            return wrench(level, player, pos, stack);
        }
        if (level.getBlockState(pos).getBlock() instanceof ControllerBlock) return false;
        StructureWorld world = StructureWorlds.getIfPresent(level);
        if (world == null) return false;
        StructureInstance inst = world.structureAt(pos);
        if (inst == null) return false;
        ControllerBlockEntity be = inst.controller();
        if (be == null || be.isRemoved()) return false;
        if (!stack.isEmpty()) {
            return !player.isShiftKeyDown() && be.useItem(player, stack);
        }
        // 空手：只处理一次（副手空手的第二次事件忽略）
        if (hand != InteractionHand.MAIN_HAND) return false;
        if (player.isShiftKeyDown()) {
            if (level.getBlockEntity(pos) instanceof PortBlockEntity port) {
                if (!GuiDevices.open(player, port)) player.displayClientMessage(port.describe(), false);
            } else {
                be.reportStatus(player);
            }
        } else if (ControllerBlockEntity.menuOpener != null) {
            ControllerBlockEntity.menuOpener.accept(player, be);
        } else {
            be.reportStatus(player);
        }
        return true;
    }

    /** 方块自带扳手操作：交给方块自己。 */
    public static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> WRENCH_INTERACTIVE =
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK, io.github.muxue1230.mi.api.MiConstants.id("wrench_interactive"));

    static boolean hasOwnWrenchAction(net.minecraft.world.level.block.state.BlockState state) {
        var b = state.getBlock();
        return b instanceof io.github.muxue1230.mi.machines.power.BreakerBlock
                || b instanceof io.github.muxue1230.mi.machines.power.GearboxBlock
                || b instanceof io.github.muxue1230.mi.logistics.pipe.ValveBlock
                || state.is(WRENCH_INTERACTIVE);
    }

    /**
     * 扳手右键 pos：找到它所属（或可能所属）的结构并成型。
     * @return true = 已处理；false = pos 不在任何结构附近，或方块自带扳手操作，照常交给方块和扳手本身
     */
    static boolean wrench(ServerLevel level, ServerPlayer player, BlockPos pos, ItemStack stack) {
        var state = level.getBlockState(pos);
        if (state.getBlock() instanceof ControllerBlock) {
            if (!(level.getBlockEntity(pos) instanceof ControllerBlockEntity be)) return false;
            if (!be.useItem(player, stack)) be.tryForm(player, true);
            return true;
        }
        if (hasOwnWrenchAction(state)) return false;
        StructureWorld world = StructureWorlds.getIfPresent(level);
        if (world == null) return false;
        StructureInstance inst = world.structureAt(pos);
        if (inst != null && inst.controller() != null && !inst.controller().isRemoved()) {
            ControllerBlockEntity be = inst.controller();
            if (!be.useItem(player, stack)) be.tryForm(player, true);
            return true;
        }
        java.util.List<BlockPos> near = world.controllersNear(pos);
        ControllerBlockEntity nearestUnformed = null;
        for (BlockPos c : near) {
            if (!(level.getBlockEntity(c) instanceof ControllerBlockEntity be) || be.isRemoved()) continue;
            boolean formed = be.state() == io.github.muxue1230.mi.api.multiblock.StructureState.FORMED;
            if (!formed && nearestUnformed == null) nearestUnformed = be;
            // 只成型真的包含这一格的结构：已成型的邻居不会因为点了旁边的方块被重新成型
            if (be.wouldInclude(pos)) {
                be.tryForm(player, true);
                return true;
            }
        }
        if (nearestUnformed != null) {
            // 附近没有能成型的结构：最近的未成型控制器报它缺什么
            nearestUnformed.tryForm(player, true);
            return true;
        }
        return false;
    }
}
