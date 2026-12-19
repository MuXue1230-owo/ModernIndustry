package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.energy.EnergyBuffer;
import io.github.muxue1230.mi.logistics.port.PortBlockEntity;
import io.github.muxue1230.mi.machines.MiPower;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * 能源口（多方块框架 6.1）：电能口按电压等级分型号，机械轴口另外记录转速。
 * 内部是焦耳缓冲，供能方（发电机、传动轴、创造模式能源）往里送，设施逻辑按需取用。
 * 供能方超过 1 秒没有补充时，机械轴口视为停转。
 */
public class EnergyPortBlockEntity extends PortBlockEntity implements EnergyEndpoint {
    private static final int STALE_TICKS = 20;
    private final EnergyBuffer buffer;
    private double rpm;
    private long lastSupply = Long.MIN_VALUE / 2;
    private long lastReset = Long.MIN_VALUE;
    private double loadTorque;
    private long loadSetAt = Long.MIN_VALUE / 2;
    private long motoringWanted;
    private long motoringReceived;
    private long motoringSetAt = Long.MIN_VALUE / 2;

    /** 逆功率：发电机要从电网吸 joules（每次设施 tick 设定；超过 1 秒没设定视为不吸）。 */
    public void setMotoring(long joules) {
        if (level == null) return;
        motoringWanted = Math.max(0, joules);
        motoringSetAt = level.getGameTime();
    }

    /** 取走电网倒送进来的能量。 */
    public long takeMotoring() {
        long n = motoringReceived;
        motoringReceived = 0;
        return n;
    }

    @Override
    public long motoringDemand() {
        if (!isProducer() || level == null || level.getGameTime() - motoringSetAt > 20) return 0;
        return Math.max(0, motoringWanted - motoringReceived);
    }

    @Override
    public long acceptMotoring(long joules) {
        long n = Math.min(joules, motoringDemand());
        motoringReceived += n;
        return n;
    }

    /** 设施逻辑设定本口的负载扭矩 N·m（运行时每次 tick 设定；超过 2 秒没设定视为空载）。 */
    public void setLoadTorque(double torque) {
        if (level == null) return;
        loadTorque = torque;
        loadSetAt = level.getGameTime();
    }

    @Override
    public double loadTorque() {
        if (level == null || level.getGameTime() - loadSetAt > 40) return 0;
        return loadTorque;
    }

    public EnergyPortBlockEntity(BlockPos pos, BlockState state) {
        super(MiPower.ENERGY_PORT_BLOCK_ENTITY.get(), pos, state);
        EnergyPortBlock b = (EnergyPortBlock) state.getBlock();
        long capacity = b.capacity();
        this.buffer = new EnergyBuffer(b.medium(), b.tier(), capacity, capacity, capacity);
    }

    @Override
    public EnergyMedium medium() {
        return buffer.medium();
    }

    @Override
    public @Nullable VoltageTier tier() {
        return buffer.tier();
    }

    public EnergyBuffer buffer() {
        return buffer;
    }

    /** 当前转速 rpm（机械轴口；供能方断开超过 1 秒为 0）。 */
    @Override
    public double rpm() {
        if (level == null || level.getGameTime() - lastSupply > STALE_TICKS) return 0;
        return rpm;
    }

    /** 设施产出的能源口（发电机、汽轮机轴）。 */
    @Override
    public boolean isProducer() {
        return role() == io.github.muxue1230.mi.api.multiblock.PortRole.PRODUCE;
    }

    /** 外部供能（电网、传动轴、创造模式能源）：只有已成型的取用口接收。@return 实际接收的 J */
    public long supply(long joules, double rpm) {
        if (isProducer() || !isFormed() || level == null) return 0;
        resetIfNewTick();
        this.rpm = rpm;
        this.lastSupply = level.getGameTime();
        long n = buffer.insert(joules, false);
        if (n > 0) setChanged();
        return n;
    }

    /** 设施往产出口放能量（发电）。@return 实际放入的 J */
    public long produce(long joules, double rpm) {
        if (level == null) return 0;
        resetIfNewTick();
        this.rpm = rpm;
        this.lastSupply = level.getGameTime();
        long n = buffer.insert(joules, false);
        if (n > 0) setChanged();
        if (level instanceof ServerLevel sl) LineNetworks.get(sl).pump(worldPosition, medium());
        return n;
    }

    // ---------------- 线路网络端 ----------------

    @Override
    public long available() {
        return isProducer() ? buffer.stored() : 0;
    }

    @Override
    public long extract(long joules) {
        return isProducer() ? draw(joules) : 0;
    }

    @Override
    public long demand() {
        return isProducer() || !isFormed() ? 0 : buffer.capacity() - buffer.stored();
    }

    @Override
    public long accept(long joules, double rpm) {
        return supply(joules, rpm);
    }

    /** 接到了更高电压的线路上（MVP 没有断路器）：端口损毁，按配置决定是否爆炸。 */
    @Override
    public void overvoltage() {
        if (!(level instanceof ServerLevel sl)) return;
        BlockPos pos = worldPosition;
        // 贴着过压保护器：拒收高压电，端口完好
        for (Direction d : Direction.values()) {
            if (sl.getBlockState(pos.relative(d)).is(io.github.muxue1230.mi.machines.MiControl.OVERVOLTAGE_PROTECTOR.get())) return;
        }
        io.github.muxue1230.mi.machines.effect.MachineEffects.burst(sl, pos, true);
        sl.destroyBlock(pos, false);
        if (io.github.muxue1230.mi.core.config.MiServerConfig.overvoltageExplosion) {
            sl.explode(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    io.github.muxue1230.mi.core.config.MiServerConfig.overvoltageExplosionPower, net.minecraft.world.level.Level.ExplosionInteraction.BLOCK);
        }
    }

    // ---------------- 交直流（主规格 4.6）----------------
    // 设施在结构定义的 parameters 里声明：current_in / current_out（ac / dc / any，默认 ac），
    // electrochemical（取用口接交流时只发热不产出），grid（产出口：forming 构网 / following 跟网 / passive 变压器出线，默认 forming）

    private long mismatchAt = Long.MIN_VALUE / 2;

    private net.minecraft.nbt.CompoundTag params() {
        if (level instanceof ServerLevel sl) {
            var inst = structure(sl);
            if (inst != null) return inst.definition().parameters();
        }
        return new net.minecraft.nbt.CompoundTag();
    }

    /** 所属设施的逻辑（未成型时 null）。 */
    public io.github.muxue1230.mi.api.multiblock.@org.jetbrains.annotations.Nullable StructureLogic structureLogic() {
        if (level instanceof ServerLevel sl) {
            var inst = structure(sl);
            if (inst != null) return inst.controller().logic();
        }
        return null;
    }

    @Override
    public @org.jetbrains.annotations.Nullable PhaseSource phaseSource() {
        return isProducer() && medium().equals(EnergyMedium.ELECTRIC) && structureLogic() instanceof PhaseSource ps ? ps : null;
    }

    private @org.jetbrains.annotations.Nullable CurrentTyped typedLogic() {
        if (level instanceof ServerLevel sl) {
            var inst = structure(sl);
            if (inst != null && inst.controller().logic() instanceof CurrentTyped t) return t;
        }
        return null;
    }

    @Override
    public io.github.muxue1230.mi.api.energy.CurrentType currentType() {
        if (!medium().equals(EnergyMedium.ELECTRIC)) return io.github.muxue1230.mi.api.energy.CurrentType.ANY;
        CurrentTyped t = typedLogic();
        if (t != null) return isProducer() ? t.currentOut() : t.currentIn();
        var p = params();
        String key = isProducer() ? "current_out" : "current_in";
        return io.github.muxue1230.mi.api.energy.CurrentType.byName(p.getString(key), io.github.muxue1230.mi.api.energy.CurrentType.AC);
    }

    @Override
    public boolean gridForming() {
        CurrentTyped t = typedLogic();
        if (t != null) return t.outputFormsGrid();
        return !"following".equals(params().getString("grid"));
    }

    @Override
    public WrongCurrent wrongCurrent() {
        if (currentType() == io.github.muxue1230.mi.api.energy.CurrentType.ANY) return WrongCurrent.NONE;
        var p = params();
        if (!isProducer() && p.getBoolean("electrochemical")) return WrongCurrent.NO_OUTPUT;
        if (!isProducer() && p.getBoolean("rectifier_input")) return WrongCurrent.NONE;
        CurrentTyped t = typedLogic();
        if (!isProducer() && t != null && t.inputTolerant()) return WrongCurrent.NONE;
        return WrongCurrent.OVERCURRENT;
    }

    @Override
    public void burnOut() {
        if (!(level instanceof ServerLevel sl)) return;
        io.github.muxue1230.mi.machines.effect.MachineEffects.burst(sl, worldPosition, true);
        sl.destroyBlock(worldPosition, false);
        if (io.github.muxue1230.mi.core.config.MiServerConfig.overvoltageExplosion) {
            sl.explode(null, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5,
                    io.github.muxue1230.mi.core.config.MiServerConfig.overvoltageExplosionPower, net.minecraft.world.level.Level.ExplosionInteraction.BLOCK);
        }
    }

    @Override
    public void setCurrentMismatch(boolean mismatch) {
        if (level != null && mismatch) mismatchAt = level.getGameTime();
    }

    /** 电流类型不匹配（最近 2 秒内电网报告过，或现查相邻电网的类型对不上）。 */
    public boolean currentMismatch() {
        if (level == null || !medium().equals(EnergyMedium.ELECTRIC)) return false;
        if (level.getGameTime() - mismatchAt < 40) return true;
        return level instanceof ServerLevel sl && !currentType().compatibleWith(LineNetworks.get(sl).adjacentType(worldPosition, this));
    }

    /** 设施取用能量，或电网从产出口取走能量。@return 实际取出的 J */
    public long draw(long joules) {
        resetIfNewTick();
        long n = buffer.extract(joules, false);
        if (n > 0) setChanged();
        return n;
    }

    /** 同一服务器刻内一次性取电，全额不足时保持原样。 */
    public boolean drawExact(long joules) {
        if (joules <= 0 || isProducer()) return false;
        resetIfNewTick();
        return buffer.extract(joules, true) == joules && draw(joules) == joules;
    }

    /** 缓冲的每 tick 进出上限按游戏刻重置。 */
    private void resetIfNewTick() {
        if (level != null && level.getGameTime() != lastReset) {
            lastReset = level.getGameTime();
            buffer.resetTick();
        }
    }

    @Override
    protected void writePortGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
        boolean shaft = medium().equals(EnergyMedium.MECHANICAL);
        out.bar(Component.translatable("mi.gui.buffer"), buffer.capacity() > 0 ? (double) buffer.stored() / buffer.capacity() : 0,
                shaft ? 0xFFB0703A : 0xFFE8C43A, Component.literal(String.format(Locale.ROOT, "%,d / %,d J", buffer.stored(), buffer.capacity())));
        if (shaft) out.value(Component.translatable("mi.gui.rpm"), String.format(Locale.ROOT, "%.0f", rpm()));
        else if (tier() != null) {
            out.value(Component.translatable("mi.gui.voltage"), tier().getSerializedName().toUpperCase(Locale.ROOT) + " " + tier().ratedVoltage() + " V");
            out.value(Component.translatable("mi.gui.current_type"), Component.translatable("mi.current." + currentType().getSerializedName()));
            if (currentMismatch()) out.line(Component.translatable("mi.current.mismatch").withStyle(net.minecraft.ChatFormatting.RED));
        }
    }

    @Override
    public boolean isEmpty() {
        return true; // 能源口不向外推送
    }

    @Override
    public Component describe() {
        EnergyPortBlock b = (EnergyPortBlock) getBlockState().getBlock();
        String extra = b.medium().equals(EnergyMedium.MECHANICAL)
                ? String.format(Locale.ROOT, ", %.0f rpm", rpm()) : "";
        return Component.translatable(getBlockState().getBlock().getDescriptionId()).append(" · ")
                .append(Component.translatable(isFormed() ? "mi.port.formed" : "mi.port.unformed"))
                .append(String.format(Locale.ROOT, ": %d / %d J%s", buffer.stored(), buffer.capacity(), extra));
    }

    @Override
    protected void pushToPort(PortBlockEntity target) {}

    @Override
    protected void pushToNeighbor(ServerLevel level, BlockPos target, Direction side) {}

    @Override
    public void onBroken() {}

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        buffer.save(tag);
        tag.putDouble("rpm", rpm);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        buffer.load(tag);
        rpm = tag.getDouble("rpm");
    }
}
