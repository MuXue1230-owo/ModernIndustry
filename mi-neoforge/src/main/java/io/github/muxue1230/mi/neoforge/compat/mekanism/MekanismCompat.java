package io.github.muxue1230.mi.neoforge.compat.mekanism;

import io.github.muxue1230.mi.logistics.MiLogistics;
import mekanism.api.Action;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 通用机械（Mekanism）适配器（C0）。只有装了 Mekanism 且没在 mi-common.toml 里关掉时才会加载。
 * <ul>
 * <li>化学品互通：现代工业的流体口同时提供 Mekanism 的化学品能力，下表里的 Mekanism 化学品与现代工业的气体 / 液体按 1 mB = 1 mB 互换，
 * 加压管道可以直接从流体口抽、往流体口灌；</li>
 * <li>电能经并网变流器（Mekanism 也是 1 FE = 2.5 J，两边焦耳一致）；</li>
 * <li>材料靠 c: 标签统一；配方与平衡数值见 tools/gen_compat.py。</li>
 * </ul>
 */
public final class MekanismCompat {
    /** Mekanism 化学品 → 现代工业流体。 */
    public static final Map<String, String> CHEMICALS = new LinkedHashMap<>();

    static {
        CHEMICALS.put("mekanism:hydrogen", "mi:hydrogen");
        CHEMICALS.put("mekanism:chlorine", "mi:chlorine");
        CHEMICALS.put("mekanism:sulfur_dioxide", "mi:sulfur_dioxide");
        CHEMICALS.put("mekanism:sulfuric_acid", "mi:sulfuric_acid");
        CHEMICALS.put("mekanism:ethene", "mi:ethylene");
        CHEMICALS.put("mekanism:brine", "mi:brine");
        CHEMICALS.put("mekanism:steam", "mi:low_pressure_steam");
    }

    private MekanismCompat() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(RegisterCapabilitiesEvent.class, MekanismCompat::onRegister);
    }

    private static void onRegister(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(mekanism.common.capabilities.Capabilities.CHEMICAL.block(), MiLogistics.FLUID_PORT_BLOCK_ENTITY.get(),
                (be, side) -> new FluidChemicalHandler(be, side));
    }

    public static @Nullable Fluid fluidFor(Chemical chemical) {
        ResourceLocation id = MekanismAPI.CHEMICAL_REGISTRY.getKey(chemical);
        String fluid = id == null ? null : CHEMICALS.get(id.toString());
        if (fluid == null) return null;
        Fluid f = BuiltInRegistries.FLUID.get(ResourceLocation.parse(fluid));
        return f == Fluids.EMPTY ? null : f;
    }

    public static @Nullable Chemical chemicalFor(Fluid fluid) {
        String id = BuiltInRegistries.FLUID.getKey(fluid).toString();
        for (var e : CHEMICALS.entrySet()) {
            if (e.getValue().equals(id)) {
                Chemical c = MekanismAPI.CHEMICAL_REGISTRY.get(ResourceLocation.parse(e.getKey()));
                return c == MekanismAPI.EMPTY_CHEMICAL ? null : c;
            }
        }
        return null;
    }

    /** 把流体口的流体能力包装成化学品能力：只对照表里的那几种起作用，其余流体对 Mekanism 不可见。 */
    record FluidChemicalHandler(BlockEntity be, @Nullable Direction side) implements IChemicalHandler {
        private @Nullable IFluidHandler fluids() {
            if (be.getLevel() == null) return null;
            return be.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, be.getBlockPos(), be.getBlockState(), be, side);
        }

        @Override
        public int getChemicalTanks() {
            IFluidHandler f = fluids();
            return f == null ? 0 : f.getTanks();
        }

        @Override
        public ChemicalStack getChemicalInTank(int tank) {
            IFluidHandler f = fluids();
            if (f == null) return ChemicalStack.EMPTY;
            FluidStack s = f.getFluidInTank(tank);
            if (s.isEmpty() || !io.github.muxue1230.mi.neoforge.FluidItemState.isDefaultState(s)) return ChemicalStack.EMPTY;
            Chemical c = chemicalFor(s.getFluid());
            return c == null ? ChemicalStack.EMPTY : new ChemicalStack(c, s.getAmount());
        }

        @Override
        public void setChemicalInTank(int tank, ChemicalStack stack) {
            // 流体口的内容只能经填充 / 抽取改变
        }

        @Override
        public long getChemicalTankCapacity(int tank) {
            IFluidHandler f = fluids();
            return f == null ? 0 : f.getTankCapacity(tank);
        }

        @Override
        public boolean isValid(int tank, ChemicalStack stack) {
            IFluidHandler f = fluids();
            Fluid fluid = stack.isEmpty() ? null : fluidFor(stack.getChemical());
            if (f == null || fluid == null) return false;
            FluidStack cur = f.getFluidInTank(tank);
            if (!cur.isEmpty() && !io.github.muxue1230.mi.neoforge.FluidItemState.isDefaultState(cur)) return false;
            return f.isFluidValid(tank, new FluidStack(fluid, 1));
        }

        @Override
        public ChemicalStack insertChemical(int tank, ChemicalStack stack, Action action) {
            IFluidHandler f = fluids();
            Fluid fluid = stack.isEmpty() ? null : fluidFor(stack.getChemical());
            if (f == null || fluid == null) return stack;
            FluidStack cur = f.getFluidInTank(tank);
            if (!cur.isEmpty() && !io.github.muxue1230.mi.neoforge.FluidItemState.isDefaultState(cur)) return stack;
            int amount = (int) Math.min(Integer.MAX_VALUE, stack.getAmount());
            int filled = f.fill(new FluidStack(fluid, amount), action.execute() ? IFluidHandler.FluidAction.EXECUTE : IFluidHandler.FluidAction.SIMULATE);
            return filled >= stack.getAmount() ? ChemicalStack.EMPTY : stack.copyWithAmount(stack.getAmount() - filled);
        }

        @Override
        public ChemicalStack extractChemical(int tank, long amount, Action action) {
            IFluidHandler f = fluids();
            if (f == null || amount <= 0) return ChemicalStack.EMPTY;
            FluidStack in = f.getFluidInTank(tank);
            if (in.isEmpty() || !io.github.muxue1230.mi.neoforge.FluidItemState.isDefaultState(in)) return ChemicalStack.EMPTY;
            Chemical c = chemicalFor(in.getFluid());
            if (c == null) return ChemicalStack.EMPTY;
            FluidStack drained = f.drain(in.copyWithAmount((int) Math.min(Integer.MAX_VALUE, amount)),
                    action.execute() ? IFluidHandler.FluidAction.EXECUTE : IFluidHandler.FluidAction.SIMULATE);
            return drained.isEmpty() ? ChemicalStack.EMPTY : new ChemicalStack(c, drained.getAmount());
        }
    }
}
