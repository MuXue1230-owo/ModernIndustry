package io.github.muxue1230.mi.machines.blueprint;

import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcHardware;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/** Debits last for one synchronous placement only. Never persist an inventory, a reservation or an item copy. */
final class FactoryStock {
    private final ServerLevel level;
    private final BlockPos pos;
    private final RandomizableContainerBlockEntity box;

    private FactoryStock(ServerLevel level, BlockPos pos, RandomizableContainerBlockEntity box) {
        this.level = level;
        this.pos = pos;
        this.box = box;
    }

    static @Nullable FactoryStock open(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        if (!FactoryPlan.accessible(level, player, pos)) return null;
        if (!(level.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity box)
                || !(box instanceof BarrelBlockEntity || box instanceof ChestBlockEntity)
                || box.getLootTable() != null || !box.canOpen(player)) return null;
        return new FactoryStock(level, pos, box);
    }

    private boolean present() {
        return !box.isRemoved() && level.isLoaded(pos) && level.getBlockEntity(pos) == box;
    }

    private static boolean plain(ItemStack stack) {
        return !stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, new ItemStack(stack.getItem()));
    }

    Map<Item, Integer> counts() {
        var result = new LinkedHashMap<Item, Integer>();
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack stack = box.getItem(i);
            if (plain(stack)) result.merge(stack.getItem(), stack.getCount(), Integer::sum);
        }
        return result;
    }

    record Parts(int cpu, int ram, int blank) {
        static final Parts NONE = new Parts(0, 0, 0);
    }

    Parts parts() {
        int cpu = 0, ram = 0, blank = 0;
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack stack = box.getItem(i);
            if (!plain(stack)) continue;
            if (PlcHardware.modelOf(stack) != null) cpu += stack.getCount();
            else if (PlcHardware.ramOf(stack) != null) ram += stack.getCount();
            else if (stack.getItem() instanceof PlcRomItem && !PlcRomItem.hasProgram(stack) && !PlcRomItem.rescue(stack))
                blank += stack.getCount();
        }
        return new Parts(cpu, ram, blank);
    }

    @Nullable Debit take(Predicate<ItemStack> accepts) {
        if (!present()) return null;
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack stack = box.getItem(i);
            if (!plain(stack) || !accepts.test(stack)) continue;
            ItemStack paid = box.removeItem(i, 1);
            if (paid.isEmpty()) continue;
            box.setChanged();
            return new Debit(i, paid);
        }
        return null;
    }

    boolean commission(PlcBlockEntity plc) {
        if (!plc.isEmpty() || plc.pendingProgram().isEmpty()) return false;
        try (var cpu = take(s -> PlcHardware.modelOf(s) != null);
             var ram = take(s -> PlcHardware.ramOf(s) != null);
             var rom = take(s -> s.getItem() instanceof PlcRomItem && !PlcRomItem.hasProgram(s) && !PlcRomItem.rescue(s))) {
            if (cpu == null || ram == null || rom == null
                    || !plc.installFactoryKit(cpu.paid, ram.paid, rom.paid)) return false;
            cpu.commit();
            ram.commit();
            rom.commit();
            return true;
        }
    }

    final class Debit implements AutoCloseable {
        private final int originalSlot;
        private final ItemStack paid;
        private boolean closed;

        private Debit(int slot, ItemStack paid) {
            this.originalSlot = slot;
            this.paid = paid;
        }

        void commit() { closed = true; }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            if (present()) {
                for (int n = 0; n < box.getContainerSize(); n++) {
                    int slot = (originalSlot + n) % box.getContainerSize();
                    var dest = box.getItem(slot);
                    if (dest.isEmpty()) box.setItem(slot, paid);
                    else if (ItemStack.isSameItemSameComponents(dest, paid)
                            && dest.getCount() < Math.min(dest.getMaxStackSize(), box.getMaxStackSize())) dest.grow(1);
                    else continue;
                    box.setChanged();
                    return;
                }
            }
            // A synchronous place event can break or refill the chest. The paid item was already removed.
            Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 1.25, pos.getZ() + 0.5, paid);
        }
    }
}
