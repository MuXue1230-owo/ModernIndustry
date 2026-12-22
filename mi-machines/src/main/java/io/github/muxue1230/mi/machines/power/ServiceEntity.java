package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.core.gui.GuiDevice;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Locale;
import java.util.Objects;

/** Shared state of an installed component. No per-tick block-entity ticker is required on a line. */
public abstract class ServiceEntity extends BlockEntity implements GuiDevice {
    protected final ServiceUnit service;

    protected ServiceEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        this.service = new ServiceUnit(Objects.requireNonNull(ServiceProfile.design(state.getBlock())));
    }

    public ServiceUnit service() { return service; }
    protected long now() { return level == null ? 0 : level.getGameTime(); }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        service.save(tag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("service") || level == null || !level.isClientSide) service.load(tag);
    }

    public double takeHeat(double requested) {
        double drawn = service.takeHeat(now(), requested);
        if (drawn > 0) setChanged();
        return drawn;
    }

    protected static String format(String pattern, Object... values) {
        return String.format(Locale.ROOT, pattern, values);
    }

    protected static Component field(String name) { return Component.translatable("mi.service." + name); }

    @Override
    public void writeGui(GuiWriter out) {
        if (!ServiceProfile.enabled()) return;
        long tick = now();
        var r = service.rating();
        var hint = field("use." + service.design().role().name().toLowerCase(Locale.ROOT));
        if (r == null) {
            out.line(field("standard"));
            out.line(hint);
            return;
        }
        out.value(field("stock"), service.label().copy().append(" " + service.grade() + "/8"));
        if (getBlockState().getBlock() instanceof LineBlock line) {
            if (line.tier() != null) {
                out.value(field("resistance"), format("%.4f mΩ", 1000 * service.resistance(line.ohmPerBlock(), tick)));
                out.value(field("current"), format("%.2f A", service.lastCurrent(tick)));
            }
            if (line.isShaft()) out.value(field("torque"), format("%.0f N·m", service.torque(0, tick)));
            if (service.design().role() == ServiceProfile.Role.PIPE) {
                out.value(field("limit"), format("%.1f kW", service.throughput(tick) * service.design().watts() / 1000));
            }
            out.value(field("flow"), format("%.1f W", service.lastPower(tick)));
            if (level instanceof ServerLevel sl) {
                var net = LineNetworks.get(sl).cachedNetAt(worldPosition);
                out.value(field("line_loss"), format("%.2f W", net == null ? 0 : net.lossWatts()));
            }
        } else {
            out.value(field("efficiency"), format("%.1f%%", service.efficiency(1, tick) * 100));
        }
        out.value(field("loss"), format("%.2f W", service.lastLoss(tick)));
        out.value(field("temperature"), format("%.2f °C", service.temperature(tick)));
        if (service.fitted()) {
            out.value(field("life"), format("%.2f%%", service.remaining() * 100));
            out.value(field("hours"), format("%.2f h", service.ratedHours()));
        }
        if (service.unavailable(tick)) out.line(field(service.remaining() <= 0 ? "worn" : "tripped"));
        out.line(hint);
    }
}
