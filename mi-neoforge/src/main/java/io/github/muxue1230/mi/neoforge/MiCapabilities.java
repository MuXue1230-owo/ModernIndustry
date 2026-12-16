package io.github.muxue1230.mi.neoforge;

import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/** 把 MI 端口暴露为 NeoForge 能力（多方块框架 6.1）。 */
final class MiCapabilities {
    private MiCapabilities() {}

    static void register(IEventBus modBus) {
        modBus.addListener(RegisterCapabilitiesEvent.class, MiCapabilities::onRegister);
    }

    private static void onRegister(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, io.github.muxue1230.mi.machines.MiPower.GRID_TIE_CONVERTER_BLOCK_ENTITY.get(),
                (be, side) -> new ConverterEnergy(be));
        io.github.muxue1230.mi.machines.power.GridTieConverterBlock.external = MiCapabilities::pushFe;
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, MiLogistics.ITEM_PORT_BLOCK_ENTITY.get(),
                (be, side) -> new PortItemHandler(be));
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, MiLogistics.FLUID_PORT_BLOCK_ENTITY.get(),
                (be, side) -> new PortFluidHandler(be));
        // 现代工业流体的桶：倒出时带上桶里记着的温度、压力、纯度
        for (NeoForgeFluids.Handle fh : NeoForgeFluids.all()) {
            if (fh.bucket() != null) event.registerItem(Capabilities.FluidHandler.ITEM, (stack, ctx) -> new BucketState(stack), fh.bucket());
        }
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, io.github.muxue1230.mi.machines.env.MiEnvironment.VENT_BLOCK_ENTITY.get(),
                (be, side) -> new VentFluidHandler(be));
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, io.github.muxue1230.mi.machines.MiTransport.CONVEYOR_BLOCK_ENTITY.get(),
                ConveyorItemHandler::new);
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, io.github.muxue1230.mi.machines.MiTransport.BENCH_BLOCK_ENTITY.get(),
                (be, side) -> side == null ? new net.neoforged.neoforge.items.wrapper.InvWrapper(be)
                        : new net.neoforged.neoforge.items.wrapper.SidedInvWrapper(be, side));
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, io.github.muxue1230.mi.machines.MiControl.MAINTENANCE_PORT_BLOCK_ENTITY.get(),
                (be, side) -> new MaintenanceItemHandler(be));
    }

    /** 并网变流器的 FE 一面：并入模式只收、送出模式只放（不收）。 */
    record ConverterEnergy(io.github.muxue1230.mi.machines.power.GridTieConverterBlock.ConverterBlockEntity c)
            implements net.neoforged.neoforge.energy.IEnergyStorage {
        @Override public int receiveEnergy(int max, boolean simulate) { return c.receiveExternal(max, simulate); }
        @Override public int extractEnergy(int max, boolean simulate) { return c.extractExternal(max, simulate); }
        @Override public int getEnergyStored() { return (int) Math.min(Integer.MAX_VALUE, c.unitsStored()); }
        @Override public int getMaxEnergyStored() { return (int) Math.min(Integer.MAX_VALUE, c.unitsCapacity()); }
        @Override public boolean canExtract() { return c.exporting(); }
        @Override public boolean canReceive() { return !c.exporting(); }
    }

    /** 送出模式：把变流器里的能量折成 FE 推给相邻的外部设备（不推给别的变流器）。@return 用掉的焦耳（由变流器扣缓冲） */
    private static long pushFe(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos, long joules) {
        double perUnit = io.github.muxue1230.mi.machines.power.GridTieConverterBlock.joulesPerUnit
                / (1 - io.github.muxue1230.mi.machines.power.GridTieConverterBlock.loss);
        long left = joules;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            long units = (long) (left / perUnit);
            if (units <= 0) break;
            if (level.getBlockEntity(pos.relative(d)) instanceof io.github.muxue1230.mi.machines.power.GridTieConverterBlock.ConverterBlockEntity) continue;
            var cap = level.getCapability(Capabilities.EnergyStorage.BLOCK, pos.relative(d), d.getOpposite());
            if (cap == null || !cap.canReceive()) continue;
            int n = cap.receiveEnergy((int) Math.min(Integer.MAX_VALUE, units), false);
            left -= Math.min(left, (long) Math.ceil(n * perUnit));
        }
        return joules - left;
    }

    /** 传送带的 IItemHandler：一格，从出口以外的面放入。 */
    record ConveyorItemHandler(io.github.muxue1230.mi.machines.transport.ConveyorBlock.ConveyorBlockEntity belt,
                               net.minecraft.core.Direction side) implements IItemHandler {
        @Override public int getSlots() { return 1; }
        @Override public ItemStack getStackInSlot(int slot) { return belt.stack(); }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return belt.insert(stack, side, simulate); }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) { return belt.extract(amount, simulate); }
        @Override public int getSlotLimit(int slot) { return io.github.muxue1230.mi.machines.transport.ConveyorBlock.MAX_STACK; }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return true; }
    }

    /** 物品口的 IItemHandler：外部放入 / 取出走 {@link ItemPortBlockEntity} 的对外契约（成型、角色、限速）。 */
    record PortItemHandler(ItemPortBlockEntity port) implements IItemHandler {
        @Override
        public int getSlots() {
            return ItemPortBlockEntity.SIZE;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return port.getItem(slot);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return port.insert(stack, simulate);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            ItemStack in = port.getItem(slot);
            if (in.isEmpty()) return ItemStack.EMPTY;
            return port.extract(s -> s == in, Math.min(amount, in.getCount()), simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            return 64;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return port.isInput() && port.isFormed();
        }
    }

    /** 维护口的 IItemHandler：0..3 备件槽只进（按设施耗损件过滤），4..5 旧件槽只出。 */
    record MaintenanceItemHandler(io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity port) implements IItemHandler {
        @Override public int getSlots() { return io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity.SIZE; }
        @Override public ItemStack getStackInSlot(int slot) { return port.getItem(slot); }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (slot < 0 || slot >= io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity.SPARE_SLOTS) return stack;
            return port.insertExternal(stack, simulate);
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return port.extractExternal(slot, amount, simulate);
        }
        @Override public int getSlotLimit(int slot) { return 64; }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot >= 0 && slot < io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity.SPARE_SLOTS && port.acceptsSpare(stack);
        }
    }

    /** 烟囱、排污口：只能注入，不能抽出。 */
    record VentFluidHandler(io.github.muxue1230.mi.machines.env.VentBlock.VentBlockEntity vent) implements IFluidHandler {
        @Override public int getTanks() { return 1; }
        @Override public FluidStack getFluidInTank(int tank) { return FluidStack.EMPTY; }
        @Override public int getTankCapacity(int tank) { return (int) io.github.muxue1230.mi.machines.env.VentBlock.MAX_MB_PER_TICK; }
        @Override public boolean isFluidValid(int tank, FluidStack stack) { return vent.accepts(stack.getFluid()); }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            if (resource.isEmpty()) return 0;
            return (int) vent.receive(new TemperedFluid(resource.getFluid(), resource.getAmount(), Temperature.AMBIENT), action.simulate());
        }

        @Override public FluidStack drain(FluidStack resource, FluidAction action) { return FluidStack.EMPTY; }
        @Override public FluidStack drain(int maxDrain, FluidAction action) { return FluidStack.EMPTY; }
    }

    /** 桶的流体包装：桶上的状态组件抄到倒出来的 FluidStack 上。 */
    static final class BucketState extends net.neoforged.neoforge.fluids.capability.wrappers.FluidBucketWrapper {
        BucketState(ItemStack container) {
            super(container);
        }

        @Override
        public FluidStack getFluid() {
            FluidStack s = super.getFluid();
            if (!s.isEmpty()) FluidItemState.copy(container, s);
            return s;
        }
    }

    /** 流体口的 IFluidHandler：外部注入时读取温度、压力、纯度组件（没有的取默认），抽出时把偏离常态的状态写成组件。 */
    record PortFluidHandler(FluidPortBlockEntity port) implements IFluidHandler {
        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            TemperedFluid c = port.tank().content();
            return c.isEmpty() ? FluidStack.EMPTY : FluidItemState.toStack(c, (int) Math.min(Integer.MAX_VALUE, c.amount()));
        }

        @Override
        public int getTankCapacity(int tank) {
            return (int) port.tank().capacity();
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return port.isInput() && port.tank().accepts(stack.getFluid());
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            if (resource.isEmpty()) return 0;
            return (int) port.fillExternal(FluidItemState.fromStack(resource), action.simulate());
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            if (resource.isEmpty() || port.tank().fluid() != resource.getFluid()) return FluidStack.EMPTY;
            return drain(resource.getAmount(), action);
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            TemperedFluid out = port.drainExternal(maxDrain, action.simulate());
            return out.isEmpty() ? FluidStack.EMPTY : FluidItemState.toStack(out, (int) out.amount());
        }
    }
}
