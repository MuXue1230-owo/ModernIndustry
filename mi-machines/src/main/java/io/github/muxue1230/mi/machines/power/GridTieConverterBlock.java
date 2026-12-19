package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.core.gui.GuiDevice;
import io.github.muxue1230.mi.core.gui.GuiDevices;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * 并网变流器（主规格 4.5）：MI 电网与外部能量单位（NeoForge 版是 FE）双向有损转换，外部能量不直接进入 MI 的电压体系。
 * 一面接 MI 电缆（电压等级可选），其余面接外部模组的线缆或机器；界面里切换方向：
 * 「并入」外部能量 → MI 电网，「送出」MI 电网 → 外部能量。额定功率 = 所选电压等级的回路容量，缓冲 1 秒。
 */
public class GridTieConverterBlock extends Block implements EntityBlock {
    /** 外部能量接口（平台层设置）：把 J 换算成外部单位推给相邻设备。 */
    public interface External {
        /** 往相邻的外部设备推送最多 joules 焦耳的能量（已扣损耗前），返回实际用掉的焦耳。 */
        long push(ServerLevel level, BlockPos pos, long joules);
    }

    /** 每单位外部能量合多少焦耳（FE：默认 2.5 J，与 Mekanism 的换算一致）。由配置设置。 */
    public static double joulesPerUnit = 2.5;
    /** 每次转换的损耗比例（默认 5%）。 */
    public static double loss = 0.05;
    public static @Nullable External external;

    public GridTieConverterBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ConverterBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        return super.useWithoutItem(state, level, pos, player, hit);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof ConverterBlockEntity c) c.tick(sl);
        };
    }

    public static class ConverterBlockEntity extends BlockEntity implements EnergyEndpoint, GuiDevice, io.github.muxue1230.mi.core.config.MiConfigurable {
        private VoltageTier tier = VoltageTier.LV;
        /** true = 送出（MI → 外部）；false = 并入（外部 → MI）。 */
        private boolean export;
        /** MI 侧接直流（true）还是交流（false，跟网：所接系统里没有构网电源时不输出）。主规格 4.6。 */
        private boolean dc;
        private long stored;
        private long movedLastSecond, movedAcc;
        private int clock;
        /** 本 tick 外部一侧还能进 / 出多少焦耳：额定功率 = 所选电压等级的回路容量（LV 32 kW……）。 */
        private long budget;

        public ConverterBlockEntity(BlockPos pos, BlockState state) {
            super(io.github.muxue1230.mi.machines.MiPower.GRID_TIE_CONVERTER_BLOCK_ENTITY.get(), pos, state);
            budget = perTick();
        }

        public long capacity() {
            return tier.lineCapacity();
        }

        public boolean exporting() {
            return export;
        }

        public long stored() {
            return stored;
        }

        /** 每 tick 额定能量：回路容量（W）/ 20。 */
        public long perTick() {
            return Math.max(1, capacity() / 20);
        }

        void tick(ServerLevel level) {
            budget = perTick();
            if (export) {
                if (external != null && stored > 0) {
                    long used = external.push(level, worldPosition, Math.min(stored, budget));
                    if (used > 0) {
                        stored -= used;
                        budget -= used;
                        movedAcc += used;
                        setChanged();
                    }
                }
            } else if (stored > 0) {
                movedAcc += EnergyEndpoints.feedAdjacent(level, worldPosition, this);
                LineNetworks.get(level).pump(worldPosition, EnergyMedium.ELECTRIC);
            }
            if (++clock >= 20) {
                clock = 0;
                movedLastSecond = movedAcc;
                movedAcc = 0;
            }
        }

        // ---- 外部能量一侧（平台层的能量能力调用）----

        /** 外部设备送来 units 个单位能量；@return 接收的单位数 */
        public int receiveExternal(int units, boolean simulate) {
            if (export || units <= 0) return 0;
            long room = Math.min(capacity() - stored, budget);
            long perUnit = Math.max(1, Math.round(joulesPerUnit * (1 - loss) * 1000));  // 毫焦，避免小数
            long accept = Math.max(0, Math.min(units, room * 1000 / perUnit));
            if (!simulate && accept > 0) {
                long j = accept * perUnit / 1000;
                stored += j;
                budget -= j;
                movedAcc += j;
                setChanged();
            }
            return (int) accept;
        }

        /** 外部设备取走最多 units 个单位能量；@return 取走的单位数 */
        public int extractExternal(int units, boolean simulate) {
            if (!export || units <= 0) return 0;
            long byBudget = (long) (budget * (1 - loss) / joulesPerUnit);
            long n = Math.max(0, Math.min(Math.min(units, unitsAvailable()), byBudget));
            if (!simulate && n > 0) {
                long j = joulesFor(n);
                stored -= j;
                budget -= j;
                movedAcc += j;
                setChanged();
            }
            return (int) n;
        }

        /** 缓冲里的焦耳折合成外部单位（扣损耗）。 */
        public long unitsAvailable() {
            return export ? (long) (stored * (1 - loss) / joulesPerUnit) : 0;
        }

        /** 送出 n 个外部单位要消耗的焦耳。 */
        public long joulesFor(long units) {
            return Math.min(stored, (long) Math.ceil(units * joulesPerUnit / (1 - loss)));
        }

        public long unitsStored() {
            return (long) (stored / joulesPerUnit);
        }

        public long unitsCapacity() {
            return (long) (capacity() / joulesPerUnit);
        }

        // ---- MI 电网一侧 ----

        @Override public EnergyMedium medium() { return EnergyMedium.ELECTRIC; }
        @Override public @Nullable VoltageTier tier() { return tier; }
        @Override public boolean isProducer() { return !export; }
        @Override public long available() { return export ? 0 : stored; }

        @Override
        public long extract(long joules) {
            long n = Math.max(0, Math.min(joules, available()));
            if (n > 0) {
                stored -= n;
                setChanged();
            }
            return n;
        }

        @Override public long demand() { return export ? capacity() - stored : 0; }

        public boolean dc() {
            return dc;
        }

        @Override
        public io.github.muxue1230.mi.api.energy.CurrentType currentType() {
            return dc ? io.github.muxue1230.mi.api.energy.CurrentType.DC : io.github.muxue1230.mi.api.energy.CurrentType.AC;
        }

        /** 交流侧只能跟网。 */
        @Override
        public boolean gridForming() {
            return false;
        }

        /** 送出时：直流侧接到交流上，电力电子器件承受反向电压 → 过流；交流侧接到直流上，整流桥直通 → 照常。 */
        @Override
        public WrongCurrent wrongCurrent() {
            return dc ? WrongCurrent.OVERCURRENT : WrongCurrent.NONE;
        }

        @Override
        public void burnOut() {
            if (level instanceof ServerLevel sl) sl.destroyBlock(worldPosition, false);
        }

        @Override
        public long accept(long joules, double rpm) {
            long n = Math.max(0, Math.min(joules, demand()));
            if (n > 0) {
                stored += n;
                setChanged();
            }
            return n;
        }

        // ---- 界面 ----

        @Override
        public void writeGui(GuiWriter out) {
            out.value(Component.translatable("mi.grid_tie.tier"), tier.name());
            out.value(Component.translatable("mi.grid_tie.mode"), Component.translatable(export ? "mi.grid_tie.export" : "mi.grid_tie.import"));
            out.value(Component.translatable("mi.grid_tie.current"), Component.translatable("mi.current." + currentType().getSerializedName()));
            if (level instanceof ServerLevel sl && !currentType().compatibleWith(LineNetworks.get(sl).adjacentType(worldPosition, this))) {
                out.line(Component.translatable("mi.current.mismatch").withStyle(net.minecraft.ChatFormatting.RED));
            }
            out.bar(Component.translatable("mi.gui.electric"), capacity() == 0 ? 0 : (double) stored / capacity(), 0xFFE8C43A,
                    Component.literal(stored + " / " + capacity() + " J"));
            out.value(Component.translatable("mi.grid_tie.rate"), String.format("%.1f kW", movedLastSecond / 1000.0));
            out.value(Component.translatable("mi.grid_tie.ratio"), String.format("1 FE = %.2f J, %d%%", joulesPerUnit, Math.round(loss * 100)));
            out.button(1, Component.translatable("mi.grid_tie.cycle_tier"));
            out.button(2, Component.translatable(export ? "mi.grid_tie.to_import" : "mi.grid_tie.to_export"));
            out.button(3, Component.translatable(dc ? "mi.grid_tie.to_ac" : "mi.grid_tie.to_dc"));
        }

        @Override
        public boolean guiButton(ServerPlayer player, int id) {
            if (id == 1) {
                VoltageTier[] tiers = {VoltageTier.LV, VoltageTier.MV, VoltageTier.HV};
                int i = java.util.Arrays.asList(tiers).indexOf(tier);
                tier = tiers[(i + 1) % tiers.length];
                stored = Math.min(stored, capacity());
            } else if (id == 2) {
                export = !export;
            } else if (id == 3) {
                dc = !dc;
            } else {
                return false;
            }
            setChanged();
            if (level instanceof ServerLevel sl) LineNetworks.get(sl).invalidate(worldPosition);
            return true;
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putString("tier", tier.name());
            tag.putBoolean("export", export);
            tag.putBoolean("dc", dc);
            tag.putLong("stored", stored);
        }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("tier", tier.name());
            tag.putBoolean("export", export);
            tag.putBoolean("dc", dc);
        }

        @Override
        public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
            tier = switch (tag.getString("tier")) {
                case "LV" -> VoltageTier.LV;
                case "MV" -> VoltageTier.MV;
                case "HV" -> VoltageTier.HV;
                default -> tier;
            };
            stored = Math.min(stored, capacity());
            if (tag.contains("export")) export = tag.getBoolean("export");
            if (tag.contains("dc")) dc = tag.getBoolean("dc");
            setChanged();
            if (level instanceof ServerLevel sl) LineNetworks.get(sl).invalidate(worldPosition);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.getBoolean(io.github.muxue1230.mi.core.config.MiConfigurable.CONFIG_ONLY_KEY)) {
                readConfig(tag, registries);
                return;
            }
            try {
                tier = VoltageTier.valueOf(tag.getString("tier"));
            } catch (IllegalArgumentException e) {
                tier = VoltageTier.LV;
            }
            export = tag.getBoolean("export");
            dc = tag.getBoolean("dc");
            stored = tag.getLong("stored");
        }
    }
}
