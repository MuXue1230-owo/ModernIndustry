package io.github.muxue1230.mi.machines.gui;

import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.multiblock.PortInfo;
import io.github.muxue1230.mi.api.multiblock.StructureState;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.multiblock.match.MatchError;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Locale;

/** 汇总设施界面要显示的状态，打成 NBT 发给客户端。 */
public final class FacilitySync {
    private FacilitySync() {}

    /** 数据点里的配方 id 换成产物名（界面宽度有限，玩家也看不懂 id）。 */
    static String readable(ControllerBlockEntity be, String value) {
        net.minecraft.resources.ResourceLocation id = value.indexOf(':') > 0 ? net.minecraft.resources.ResourceLocation.tryParse(value) : null;
        if (id == null || be.getLevel() == null) return value;
        var holder = be.getLevel().getRecipeManager().byKey(id);
        if (holder.isEmpty() || !(holder.get().value() instanceof io.github.muxue1230.mi.process.ProcessRecipe r)) return value;
        if (!r.itemOutputs().isEmpty()) return r.itemOutputs().getFirst().stack().getHoverName().getString();
        if (!r.fluidOutputs().isEmpty()) return io.github.muxue1230.mi.platform.MiPlatform.get().fluidName(r.fluidOutputs().getFirst().fluid()).getString();
        return value;
    }

    // Only the summary consumes a row. The full inspection travels with it for the hover details.
    // A network monitor still receives the individual machine data points.
    private static void inspectionRow(ListTag rows, CompoundTag source, String prefix) {
        if (source.getLong(prefix + "checked") == 0) return;
        String key = prefix + "yield";
        double percent = source.getDouble(key);
        CompoundTag row = new CompoundTag();
        row.putString("k", key);
        row.putString("v", String.format(Locale.ROOT, "%.1f%%", percent));
        row.putDouble("n", percent);
        var details = new CompoundTag();
        for (String name : source.getAllKeys()) {
            if (name.startsWith(prefix)) details.put(name.substring(prefix.length()), source.get(name));
        }
        row.put("inspection", details);
        rows.add(0, row);
    }

    public static CompoundTag build(ControllerBlockEntity be) {
        CompoundTag tag = new CompoundTag();
        tag.putString("state", be.state().getSerializedName());
        tag.putString("status", be.machine().status().getSerializedName());
        tag.putString("reason", be.machine().reason().translationKey());
        var registries = be.getLevel().registryAccess();
        if (be.state() != StructureState.FORMED) {
            ListTag errors = new ListTag();
            int n = 0;
            for (MatchError e : be.lastErrors()) {
                if (n++ >= 6) break;
                errors.add(StringTag.valueOf(Component.Serializer.toJson(e.describe(), registries)));
            }
            tag.put("errors", errors);
            return tag;
        }
        ListTag dp = new ListTag();
        CompoundTag inspection = new CompoundTag();
        if (be.logic() != null) {
            be.logic().writeDataPoints(new DataPointSink() {
                private void add(String name, String text, double value) {
                    if (name.startsWith("quality_") || name.startsWith("smelter_quality_")
                            || name.equals("press_checked") || name.equals("press_accepted")
                            || name.equals("press_yield") || name.equals("press_defect")) {
                        if (Double.isNaN(value)) inspection.putString(name, text);
                        else inspection.putDouble(name, value);
                        return;
                    }
                    CompoundTag t = new CompoundTag();
                    t.putString("k", name);
                    t.putString("v", text);
                    t.putDouble("n", value);
                    dp.add(t);
                }

                @Override public void put(String name, long value) { add(name, Long.toString(value), value); }
                @Override public void put(String name, double value) { add(name, String.format(Locale.ROOT, "%.2f", value), value); }
                @Override public void put(String name, boolean value) { add(name, value ? "✔" : "✘", value ? 1 : 0); }
                @Override public void put(String name, String value) { if (!value.isEmpty()) add(name, readable(be, value), Double.NaN); }
            });
            if (be.logic() instanceof GuiProgress gp) tag.putDouble("progress", gp.guiProgress());
        }
        inspectionRow(dp, inspection, "smelter_quality_");
        inspectionRow(dp, inspection, "press_");
        inspectionRow(dp, inspection, "quality_");
        tag.put("dp", dp);
        ListTag fluids = new ListTag();
        ListTag energy = new ListTag();
        for (PortInfo p : be.context().ports()) {
            BlockEntity pbe = be.getLevel().getBlockEntity(p.pos());
            if (pbe instanceof FluidPortBlockEntity fp) {
                CompoundTag t = new CompoundTag();
                t.putString("role", p.role().getSerializedName());
                t.putString("block", pbe.getBlockState().getBlock().getDescriptionId());
                if (!fp.tank().isEmpty()) {
                    t.putString("fluid", BuiltInRegistries.FLUID.getKey(fp.tank().fluid()).toString());
                    t.putLong("amount", fp.tank().amount());
                    t.putInt("temp", fp.tank().temperature());
                    t.putLong("pressure", fp.tank().content().pressure());
                }
                t.putLong("cap", fp.tank().capacity());
                fluids.add(t);
            } else if (pbe instanceof EnergyPortBlockEntity ep) {
                CompoundTag t = new CompoundTag();
                t.putString("role", p.role().getSerializedName());
                t.putString("block", pbe.getBlockState().getBlock().getDescriptionId());
                t.putString("medium", ep.medium().id().toString());
                t.putLong("stored", ep.buffer().stored());
                t.putLong("cap", ep.buffer().capacity());
                t.putDouble("rpm", ep.rpm());
                energy.add(t);
            }
        }
        var fs = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(be.getLevel(), be.getBlockPos());
        if (fs != null) {
            // 有流体口时只列出有东西的内部罐，免得界面被空罐挤满
            boolean noPorts = fluids.isEmpty();
            for (FluidPortBlockEntity fp : fs.fluidIn()) if (noPorts || !fp.tank().isEmpty()) fluids.add(internalTank(fp, "input"));
            for (FluidPortBlockEntity fp : fs.fluidOut()) if (noPorts || !fp.tank().isEmpty()) fluids.add(internalTank(fp, "output"));
        }
        tag.put("fluids", fluids);
        tag.put("energy", energy);
        return tag;
    }

    private static CompoundTag internalTank(FluidPortBlockEntity fp, String role) {
        CompoundTag t = new CompoundTag();
        t.putString("role", role);
        t.putString("block", "mi.gui.internal_tank." + role);
        if (!fp.tank().isEmpty()) {
            t.putString("fluid", BuiltInRegistries.FLUID.getKey(fp.tank().fluid()).toString());
            t.putLong("amount", fp.tank().amount());
            t.putInt("temp", fp.tank().temperature());
            t.putLong("pressure", fp.tank().content().pressure());
        }
        t.putLong("cap", fp.tank().capacity());
        return t;
    }
}
