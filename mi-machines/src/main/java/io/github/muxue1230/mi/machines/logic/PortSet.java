package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.multiblock.PortInfo;
import io.github.muxue1230.mi.api.multiblock.PortRole;
import io.github.muxue1230.mi.api.multiblock.PortType;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.logistics.fluid.TemperedTank;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.PortBlockEntity;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 一次 tick 中结构的端口方块实体，按类型和角色分组。只在结构成型且全部区块已加载时使用，
 * 所以直接取方块实体是安全的。
 */
final class PortSet {
    final List<ItemPortBlockEntity> itemIn = new ArrayList<>();
    final List<ItemPortBlockEntity> itemOut = new ArrayList<>();
    final List<ItemPortBlockEntity> itemByproduct = new ArrayList<>();
    final List<FluidPortBlockEntity> fluidIn = new ArrayList<>();
    final List<FluidPortBlockEntity> fluidOut = new ArrayList<>();
    final List<FluidPortBlockEntity> fluidByproduct = new ArrayList<>();
    final List<EnergyPortBlockEntity> energy = new ArrayList<>();
    /** 设施自带存储里的虚拟端口：参与取料和出料，但不自动往外推。 */
    private final java.util.Set<PortBlockEntity> internal = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    static PortSet of(StructureContext ctx) {
        PortSet s = new PortSet();
        ServerLevel level = ctx.level();
        for (PortInfo p : ctx.ports()) {
            var be = level.getBlockEntity(p.pos());
            if (be instanceof EnergyPortBlockEntity ep && !ep.isProducer()) {
                s.energy.add(ep);
            } else if (p.type().equals(PortType.ITEM) && be instanceof ItemPortBlockEntity ip) {
                switch (p.role()) {
                    case INPUT, CATALYST -> s.itemIn.add(ip);
                    case OUTPUT -> s.itemOut.add(ip);
                    case BYPRODUCT -> s.itemByproduct.add(ip);
                    default -> {}
                }
            } else if (p.type().equals(PortType.FLUID) && be instanceof FluidPortBlockEntity fp) {
                switch (p.role()) {
                    case INPUT, CATALYST -> s.fluidIn.add(fp);
                    case OUTPUT -> s.fluidOut.add(fp);
                    case BYPRODUCT -> s.fluidByproduct.add(fp);
                    default -> {}
                }
            }
        }
        FacilityStorage fs = FacilityStorage.of(level, ctx.controllerPos());
        if (fs != null) {
            // 进料：真实端口和内部存储都取；出料：先真实端口，放不下再进内部存储（列表靠后）
            if (fs.itemIn() != null) {
                s.itemIn.add(fs.itemIn());
                s.itemOut.add(fs.itemOut());
                s.internal.add(fs.itemIn());
                s.internal.add(fs.itemOut());
            }
            // 流体：自带罐只在结构里没有任何流体口时接收产物（存满就停，取不出来）
            if (s.fluidIn.isEmpty() && s.fluidOut.isEmpty() && s.fluidByproduct.isEmpty()) {
                s.fluidOut.addAll(fs.fluidOut());
                s.internal.addAll(fs.fluidOut());
            }
        }
        return s;
    }

    List<ItemPortBlockEntity> itemTargets(boolean byproduct) {
        return byproduct && !itemByproduct.isEmpty() ? itemByproduct : itemOut;
    }

    boolean outputsFit(List<ItemStack> main, List<ItemStack> by) {
        if (!itemByproduct.isEmpty()) return itemsFit(itemOut, main) && itemsFit(itemByproduct, by);
        if (by.isEmpty()) return itemsFit(itemOut, main);
        List<ItemStack> all = new ArrayList<>(main);
        all.addAll(by);
        return itemsFit(itemOut, all);
    }

    List<FluidPortBlockEntity> fluidTargets(boolean byproduct) {
        return byproduct && !fluidByproduct.isEmpty() ? fluidByproduct : fluidOut;
    }

    int countItems(Predicate<ItemStack> filter) {
        int n = 0;
        for (ItemPortBlockEntity p : itemIn) n += p.count(filter);
        return n;
    }

    int extractItems(Predicate<ItemStack> filter, int amount) {
        return extractItems(filter, amount, null);
    }

    int extractItems(Predicate<ItemStack> filter, int amount, @org.jetbrains.annotations.Nullable ProductionLot lot) {
        int left = amount;
        for (ItemPortBlockEntity p : itemIn) {
            if (left <= 0) break;
            left -= p.extract(filter, left, lot == null ? null : lot::sample);
        }
        return amount - left;
    }

    long countFluid(Fluid fluid, Predicate<Integer> temperatureOk) {
        long n = 0;
        for (FluidPortBlockEntity p : fluidIn) {
            TemperedTank t = p.tank();
            if (!t.isEmpty() && t.fluid() == fluid && temperatureOk.test(t.temperature())) n += t.amount();
        }
        return n;
    }

    /** 配方的一项流体原料：温度、纯度都在范围内的才算。 */
    long countFluid(io.github.muxue1230.mi.process.ProcessRecipe.FluidInput in) {
        long n = 0;
        for (FluidPortBlockEntity p : fluidIn) {
            TemperedTank t = p.tank();
            if (!t.isEmpty() && in.matches(t.fluid()) && in.accepts(t.temperature(), t.content().purity())) n += t.amount();
        }
        return n;
    }

    /** 进料口里有这种流体、但纯度低于配方下限（用于给出「纯度不够」的原因）。 */
    boolean hasFluidBelowPurity(io.github.muxue1230.mi.process.ProcessRecipe.FluidInput in) {
        if (in.minPurity().isEmpty()) return false;
        for (FluidPortBlockEntity p : fluidIn) {
            TemperedTank t = p.tank();
            if (!t.isEmpty() && in.matches(t.fluid()) && !t.content().purity().atLeast(in.minPurity().get())) return true;
        }
        return false;
    }

    /** 按配方的一项流体原料取料：只取温度、纯度都在范围内的端口。 */
    TemperedFluid extractFluid(io.github.muxue1230.mi.process.ProcessRecipe.FluidInput in, long amount) {
        return extractFluid(in, amount, null);
    }

    TemperedFluid extractFluid(io.github.muxue1230.mi.process.ProcessRecipe.FluidInput in, long amount,
                               @org.jetbrains.annotations.Nullable ProductionLot lot) {
        TemperedFluid out = TemperedFluid.EMPTY;
        long left = amount;
        for (FluidPortBlockEntity p : fluidIn) {
            if (left <= 0) break;
            TemperedTank t = p.tank();
            if (t.isEmpty() || !in.matches(t.fluid()) || !in.accepts(t.temperature(), t.content().purity())) continue;
            TemperedFluid got = t.drain(t.fluid(), left, false);
            if (lot != null) lot.sample(got);
            left -= got.amount();
            out = out.mix(got);
        }
        return out;
    }

    /** @return 取出的流体（多个端口的按体积混合温度） */
    TemperedFluid extractFluid(Fluid fluid, long amount, Predicate<Integer> temperatureOk) {
        return drainFrom(fluidIn, fluid, amount, temperatureOk);
    }

    /** 自烧燃料：先取进料口，再取本设施自己产出、还没送走的副产 / 产品（例如裂解炉烧自产燃料气）。 */
    TemperedFluid extractFuel(Fluid fluid, long amount) {
        TemperedFluid out = drainFrom(fluidIn, fluid, amount, t -> true);
        if (out.amount() < amount) out = out.mix(drainFrom(fluidByproduct, fluid, amount - out.amount(), t -> true));
        return out;
    }

    private static TemperedFluid drainFrom(List<FluidPortBlockEntity> ports, Fluid fluid, long amount, Predicate<Integer> temperatureOk) {
        TemperedFluid out = TemperedFluid.EMPTY;
        long left = amount;
        for (FluidPortBlockEntity p : ports) {
            if (left <= 0) break;
            TemperedTank t = p.tank();
            if (t.isEmpty() || t.fluid() != fluid || !temperatureOk.test(t.temperature())) continue;
            TemperedFluid got = t.drain(fluid, left, false);
            left -= got.amount();
            out = out.mix(got);
        }
        return out;
    }

    void autoPush() {
        for (PortBlockEntity p : itemOut) if (!internal.contains(p)) p.autoPush();
        for (PortBlockEntity p : itemByproduct) p.autoPush();
        for (PortBlockEntity p : fluidOut) if (!internal.contains(p)) p.autoPush();
        for (PortBlockEntity p : fluidByproduct) p.autoPush();
    }

    // ---------------- 出料模拟 ----------------

    /** 模拟把一组物品放进出料口：在缓冲副本上操作，不改动端口。 */
    static boolean itemsFit(List<ItemPortBlockEntity> targets, List<ItemStack> stacks) {
        List<ItemStack> slots = new ArrayList<>();
        for (ItemPortBlockEntity p : targets) for (ItemStack s : p.items()) slots.add(s.copy());
        for (ItemStack stack : stacks) {
            ItemStack left = stack.copy();
            for (ItemStack cur : slots) {
                if (left.isEmpty()) break;
                if (!cur.isEmpty() && ItemStack.isSameItemSameComponents(cur, left)) {
                    int n = Math.min(cur.getMaxStackSize() - cur.getCount(), left.getCount());
                    if (n > 0) {
                        cur.grow(n);
                        left.shrink(n);
                    }
                }
            }
            for (int i = 0; i < slots.size() && !left.isEmpty(); i++) {
                if (slots.get(i).isEmpty()) {
                    int n = Math.min(left.getMaxStackSize(), left.getCount());
                    slots.set(i, left.copyWithCount(n));
                    left.shrink(n);
                }
            }
            if (!left.isEmpty()) return false;
        }
        return true;
    }

    /** 模拟流体出料：每种流体放进已有同种流体或空的出料口（一个端口只放一种）。 */
    static boolean fluidsFit(List<FluidPortBlockEntity> targets, List<TemperedFluid> fluids) {
        int n = targets.size();
        Fluid[] kind = new Fluid[n];
        long[] space = new long[n];
        for (int i = 0; i < n; i++) {
            TemperedTank t = targets.get(i).tank();
            kind[i] = t.isEmpty() ? null : t.fluid();
            space[i] = t.space();
        }
        for (TemperedFluid f : fluids) {
            long left = f.amount();
            for (int pass = 0; pass < 2 && left > 0; pass++) {
                for (int i = 0; i < n && left > 0; i++) {
                    if (pass == 0 ? kind[i] != f.fluid() : kind[i] != null) continue;
                    long put = Math.min(left, space[i]);
                    if (put <= 0) continue;
                    kind[i] = f.fluid();
                    space[i] -= put;
                    left -= put;
                }
            }
            if (left > 0) return false;
        }
        return true;
    }

    static void insertFluid(List<FluidPortBlockEntity> targets, TemperedFluid f) {
        long left = f.amount();
        for (int pass = 0; pass < 2 && left > 0; pass++) {
            for (FluidPortBlockEntity p : targets) {
                if (left <= 0) break;
                TemperedTank t = p.tank();
                if (pass == 0 ? (t.isEmpty() || t.fluid() != f.fluid()) : !t.isEmpty()) continue;
                left -= t.fill(new TemperedFluid(f.fluid(), left, f.temperature(), f.pressure(), f.purity()), false);
            }
        }
    }

    static void insertItem(List<ItemPortBlockEntity> targets, ItemStack stack) {
        ItemStack left = stack;
        for (ItemPortBlockEntity p : targets) {
            if (left.isEmpty()) return;
            left = p.insertInternal(left, false);
        }
    }

    /** 某介质全部能源口当前存的能量 J。 */
    long storedEnergy(EnergyMedium medium) {
        long n = 0;
        for (EnergyPortBlockEntity p : energy) if (p.medium().equals(medium)) n += p.buffer().stored();
        return n;
    }

    /**
     * 按功率 watts 做 dt 个 tick，能源口的存量够做几个 tick：够就是 dt，不够按比例少做（电不够时设施变慢，而不是一直卡住）；
     * 0 表示一个 tick 也做不了。调度顺延让 dt 变大时，所需能量可能超过能源口缓冲的容量，按比例做才不会永远等不够。
     */
    int affordableTicks(EnergyMedium medium, long watts, int dt) {
        if (watts <= 0 || dt <= 0) return Math.max(0, dt);
        long stored = storedEnergy(medium);
        if (stored >= io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(watts, dt, 20)) return dt;
        return (int) Math.min(dt, stored * 20 / watts);
    }

    /** 从某介质的能源口取能量。@return 实际取出的 J */
    long drawEnergy(EnergyMedium medium, long joules) {
        long left = joules;
        for (EnergyPortBlockEntity p : energy) {
            if (left <= 0) break;
            if (p.medium().equals(medium)) left -= p.draw(left);
        }
        return joules - left;
    }

    /** 机械轴口的最高转速 rpm。 */
    /** 运行中的设施给机械轴口报负载扭矩。 */
    void setShaftLoad(double torque) {
        int n = 0;
        for (EnergyPortBlockEntity p : energy) if (p.medium().equals(EnergyMedium.MECHANICAL) && !p.isProducer()) n++;
        if (n == 0) return;
        for (EnergyPortBlockEntity p : energy) {
            if (p.medium().equals(EnergyMedium.MECHANICAL) && !p.isProducer()) p.setLoadTorque(torque / n);
        }
    }

    /** 进料流体的最高压力 Pa（至少一个大气压）。 */
    long inputPressure() {
        long p = io.github.muxue1230.mi.api.unit.Units.ATMOSPHERE_PA;
        for (FluidPortBlockEntity f : fluidIn) if (!f.tank().isEmpty()) p = Math.max(p, f.tank().content().pressure());
        return p;
    }

    double rpm() {
        double r = 0;
        for (EnergyPortBlockEntity p : energy) if (p.medium().equals(EnergyMedium.MECHANICAL)) r = Math.max(r, p.rpm());
        return r;
    }
}
