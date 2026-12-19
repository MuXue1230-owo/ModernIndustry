package io.github.muxue1230.mi.neoforge.compat.create;

import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.core.gui.GuiDevice;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import io.github.muxue1230.mi.machines.power.EnergyEndpoint;
import io.github.muxue1230.mi.machines.power.EnergyEndpoints;
import io.github.muxue1230.mi.machines.power.LineNetworks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * 动力耦合器（主规格 4.5）：Create 网络里的「应力 × 转速」（SU）与现代工业轴功按固定比例（默认 1 SU = 4 W）互换。
 * <ul>
 * <li>送出（现代工业 → Create）：背面从现代工业轴网取功，正面作为 Create 的动力源，转速跟随现代工业轴（上限 256 rpm），
 * 能提供的应力按缓冲里的功率算；Create 网络实际用掉多少应力，就从现代工业那边扣多少功、加多少负载扭矩。</li>
 * <li>并入（Create → 现代工业）：正面在 Create 网络里占一份固定应力，背面按 Create 的转速往现代工业轴网送对应的功；
 * Create 网络过载时不送。</li>
 * </ul>
 */
public class PowerCouplerBlockEntity extends GeneratingKineticBlockEntity implements EnergyEndpoints.Sided, GuiDevice, io.github.muxue1230.mi.core.config.MiConfigurable {
    private static final double MAX_RPM = 256;
    private boolean export = true;
    /** 缓冲的轴功 J（最多 1 秒的额定功率）。 */
    private long stored;
    private double miRpm;
    private long lastMiInput = -100;
    /** 送出：当前向 Create 报的总应力容量（SU）；按需更新，避免每 tick 重算 Create 网络。 */
    private float offeredSu;
    private double drawnWatts, sentWatts;

    public PowerCouplerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public PowerCouplerBlockEntity(BlockPos pos, BlockState state) {
        this(CreateCompat.POWER_COUPLER_BLOCK_ENTITY.get(), pos, state);
    }

    private long bufferCapacity() {
        return (long) (CreateCompat.maxCapacitySu * CreateCompat.wattsPerSu);
    }

    private Direction facing() {
        return getBlockState().getValue(PowerCouplerBlock.FACING);
    }

    public boolean exporting() {
        return export;
    }

    // ---- 现代工业一侧（背面）----

    private final EnergyEndpoint miInput = new EnergyEndpoint() {
        @Override public EnergyMedium medium() { return EnergyMedium.MECHANICAL; }
        @Override public @Nullable VoltageTier tier() { return null; }
        @Override public boolean isProducer() { return false; }
        @Override public long available() { return 0; }
        @Override public long extract(long joules) { return 0; }
        @Override public long demand() { return export ? bufferCapacity() - stored : 0; }
        @Override public double loadTorque() {
            double w = EnergyEndpoint.radPerSecond(miRpm);
            return export && w > 0 ? drawnWatts / w : 0;
        }
        @Override public long accept(long joules, double rpm) {
            if (!export) return 0;
            long n = Math.max(0, Math.min(joules, bufferCapacity() - stored));
            stored += n;
            if (rpm > 0) {
                miRpm = rpm;
                if (level != null) lastMiInput = level.getGameTime();
            }
            if (n > 0) setChanged();
            return n;
        }
    };

    private final EnergyEndpoint miOutput = new EnergyEndpoint() {
        @Override public EnergyMedium medium() { return EnergyMedium.MECHANICAL; }
        @Override public @Nullable VoltageTier tier() { return null; }
        @Override public boolean isProducer() { return !export; }
        @Override public long available() { return export ? 0 : stored; }
        @Override public long extract(long joules) {
            long n = Math.max(0, Math.min(joules, available()));
            stored -= n;
            if (n > 0) setChanged();
            return n;
        }
        @Override public double rpm() { return export ? 0 : Math.abs(getSpeed()); }
        @Override public long ratedPower() { return (long) importWatts(); }
        @Override public double maxTorque() {
            double w = EnergyEndpoint.radPerSecond(Math.abs(getSpeed()));
            return w > 0 ? importWatts() / w : 0;
        }
        @Override public long demand() { return 0; }
        @Override public long accept(long joules, double rpm) { return 0; }
    };

    @Override
    public @Nullable EnergyEndpoint endpoint(EnergyMedium medium, Direction side) {
        if (!io.github.muxue1230.mi.neoforge.compat.MiCompat.active("create")) return null;
        if (!medium.equals(EnergyMedium.MECHANICAL) || side != facing().getOpposite()) return null;
        return export ? miInput : miOutput;
    }

    /** 并入时 Create 那边按当前转速交出的功率 W。 */
    private double importWatts() {
        if (export || overStressed || !io.github.muxue1230.mi.neoforge.compat.MiCompat.active("create")) return 0;
        return CreateCompat.impactPerRpm * Math.abs(getSpeed()) * CreateCompat.wattsPerSu;
    }

    public double miRpm() {
        return level != null && level.getGameTime() - lastMiInput <= 40 ? miRpm : 0;
    }

    // ---- Create 一侧（正面）----

    @Override
    public float getGeneratedSpeed() {
        if (!export || !io.github.muxue1230.mi.neoforge.compat.MiCompat.active("create")) return 0;
        return (float) Math.min(MAX_RPM, Math.round(miRpm()));
    }

    @Override
    public float calculateAddedStressCapacity() {
        if (!io.github.muxue1230.mi.neoforge.compat.MiCompat.active("create")) {
            lastCapacityProvided = 0;
            return 0;
        }
        float speed = Math.abs(getGeneratedSpeed());
        float perRpm = export && speed > 0 ? offeredSu / speed : 0;
        lastCapacityProvided = perRpm;
        return perRpm;
    }

    @Override
    public float calculateStressApplied() {
        if (!io.github.muxue1230.mi.neoforge.compat.MiCompat.active("create")) {
            lastStressApplied = 0;
            return 0;
        }
        float impact = export ? 0 : (float) CreateCompat.impactPerRpm;
        lastStressApplied = impact;
        return impact;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level instanceof ServerLevel sl)) return;
        if (!io.github.muxue1230.mi.neoforge.compat.MiCompat.active("create")) {
            if (offeredSu != 0 || getGeneratedSpeed() != 0) {
                offeredSu = 0;
                drawnWatts = 0;
                sentWatts = 0;
                updateGeneratedRotation();
            }
            return;
        }
        if (export) tickExport(sl);
        else tickImport(sl);
        LineNetworks.get(sl).pump(worldPosition, EnergyMedium.MECHANICAL);
    }

    private void tickExport(ServerLevel sl) {
        // 缓冲满了网络就不再往这里送能量，转速要直接从背面的轴网读，不然 2 秒后会当成停转
        BlockPos back = worldPosition.relative(facing().getOpposite());
        var bs = sl.getBlockState(back);
        var net = bs.getBlock() instanceof io.github.muxue1230.mi.machines.power.LineBlock line && line.connects(bs, facing())
                ? LineNetworks.get(sl).netAt(back) : null;
        if (net != null && net.lastRpm() > 0) {
            miRpm = net.lastRpm();
            lastMiInput = sl.getGameTime();
        }
        // Create 网络实际占用的应力里，按容量比例算我们这份
        float share = capacity > 0 ? Math.min(1f, offeredSu / capacity) : 0;
        double su = Math.min(stress, capacity) * share;
        long need = (long) Math.ceil(su * CreateCompat.wattsPerSu / 20);
        long used = Math.min(need, stored);
        stored -= used;
        drawnWatts = used * 20.0;
        // 能报给 Create 的容量：缓冲撑得住 1 秒才报满额，不然按缓冲里剩的报
        float target = (float) Math.min(CreateCompat.maxCapacitySu, stored / CreateCompat.wattsPerSu);
        if (miRpm() <= 0) target = 0;
        if (Math.abs(target - offeredSu) > Math.max(16, offeredSu * 0.1f)) {
            offeredSu = target;
            updateGeneratedRotation();
        }
        if (Math.round(miRpm()) != Math.round(getGeneratedSpeed()) || (getGeneratedSpeed() != getSpeed() && getGeneratedSpeed() != 0)) {
            updateGeneratedRotation();
        }
        if (used > 0) setChanged();
    }

    private void tickImport(ServerLevel sl) {
        long add = (long) (importWatts() / 20);
        long room = (long) (CreateCompat.maxCapacitySu * CreateCompat.wattsPerSu / 20) * 2 - stored;
        stored += Math.max(0, Math.min(add, room));
        long before = stored;
        Direction back = facing().getOpposite();
        EnergyEndpoint direct = EnergyEndpoints.find(sl, worldPosition.relative(back), EnergyMedium.MECHANICAL, facing());
        if (stored > 0 && direct != null && !direct.isProducer()) {
            long n = direct.accept(Math.min(stored, direct.demand()), Math.abs(getSpeed()));
            stored -= n;
        }
        sentWatts = (before - stored) * 20.0;
    }

    private void toggle() {
        export = !export;
        stored = 0;
        offeredSu = 0;
        updateGeneratedRotation();
        if (hasNetwork()) {
            getOrCreateNetwork().updateStressFor(this, calculateStressApplied());
            getOrCreateNetwork().updateCapacityFor(this, calculateAddedStressCapacity());
        }
        if (level instanceof ServerLevel sl) LineNetworks.get(sl).invalidate(worldPosition);
        setChanged();
        sendData();
    }

    // ---- 界面 ----

    @Override
    public void writeGui(GuiWriter out) {
        if (!io.github.muxue1230.mi.neoforge.compat.MiCompat.active("create")) {
            out.line(Component.translatable("mi.coupler.disabled"));
            return;
        }
        out.value(Component.translatable("mi.coupler.mode"), Component.translatable(export ? "mi.coupler.export" : "mi.coupler.import"));
        out.value(Component.translatable("mi.coupler.mi_rpm"), String.format(Locale.ROOT, "%.0f rpm", export ? miRpm() : Math.abs(getSpeed())));
        out.value(Component.translatable("mi.coupler.create_rpm"), String.format(Locale.ROOT, "%.0f rpm", Math.abs(getSpeed())));
        if (export) {
            out.value(Component.translatable("mi.coupler.offered"), String.format(Locale.ROOT, "%.0f SU", offeredSu));
            out.value(Component.translatable("mi.coupler.power"), String.format(Locale.ROOT, "%.1f kW", drawnWatts / 1000));
        } else {
            out.value(Component.translatable("mi.coupler.impact"), String.format(Locale.ROOT, "%.0f SU", CreateCompat.impactPerRpm * Math.abs(getSpeed())));
            out.value(Component.translatable("mi.coupler.power"), String.format(Locale.ROOT, "%.1f kW", sentWatts / 1000));
            if (overStressed) out.line(Component.translatable("mi.coupler.overstressed"));
        }
        out.value(Component.translatable("mi.grid_tie.ratio"), String.format(Locale.ROOT, "1 SU = %.1f W", CreateCompat.wattsPerSu));
        out.button(1, Component.translatable(export ? "mi.coupler.to_import" : "mi.coupler.to_export"));
    }

    @Override
    public boolean guiButton(ServerPlayer player, int id) {
        if (!io.github.muxue1230.mi.neoforge.compat.MiCompat.active("create")) return false;
        if (id != 1) return false;
        toggle();
        return true;
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putBoolean("export", export);
        tag.putLong("stored", stored);
        tag.putFloat("offered", offeredSu);
        tag.putDouble("miRpm", miRpm);
    }

    @Override
    public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("export", export);
    }

    @Override
    public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
        if (!tag.contains("export") || export == tag.getBoolean("export")) return;
        // 对运行中的设备沿用面板切向逻辑，刷新两侧的应力和网络。
        if (level instanceof ServerLevel) toggle();
        else export = tag.getBoolean("export");
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (!clientPacket && tag.getBoolean(io.github.muxue1230.mi.core.config.MiConfigurable.CONFIG_ONLY_KEY)) {
            readConfig(tag, registries);
            return;
        }
        export = !tag.contains("export") || tag.getBoolean("export");
        stored = tag.getLong("stored");
        offeredSu = tag.getFloat("offered");
        miRpm = tag.getDouble("miRpm");
    }
}
