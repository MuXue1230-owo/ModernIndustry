package io.github.muxue1230.mi.machines.env;

import io.github.muxue1230.mi.api.control.ControlPoint;
import io.github.muxue1230.mi.machines.control.DataLabels;
import io.github.muxue1230.mi.machines.control.DataNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * 环境监测仪（主规格 8.9）：读所在区块的大气、水体、土壤污染。右键看读数；贴着数据线缆、用命名牌起名后，
 * PLC 和网络监视器可以读字段 AIR、WATER、SOIL（污染点）、LEVEL（三项里最重的等级 0–3）、WIND（风向 0 北 1 东 2 南 3 西）。
 */
public class EnvironmentMonitorBlock extends Block implements EntityBlock {
    public EnvironmentMonitorBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MonitorBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        if (level instanceof ServerLevel sl) player.displayClientMessage(report(sl, pos), false);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** 一行读数：大气 / 水体 / 土壤，各带等级。 */
    public static Component report(ServerLevel level, BlockPos pos) {
        Pollution p = Pollution.get(level);
        int a = p.read(pos, PollutionMath.AIR), w = p.read(pos, PollutionMath.WATER), s = p.read(pos, PollutionMath.SOIL);
        return Component.translatable("mi.env.report", a, grade(a), w, grade(w), s, grade(s));
    }

    private static Component grade(int value) {
        return Component.translatable("mi.env.level." + PollutionMath.level(value));
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (DataLabels.nameTag(stack, level, pos, player)) return ItemInteractionResult.sidedSuccess(level.isClientSide);
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(state.getBlock())) DataNetwork.changed();
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!newState.is(state.getBlock())) DataNetwork.changed();
        super.onRemove(state, level, pos, newState, moving);
    }

    /** 污染条的颜色：无 / 轻度 / 中度 / 重度。 */
    static final int[] LEVEL_COLORS = {0xFF4CAF50, 0xFFE0C040, 0xFFE08030, 0xFFD03030};

    /** 污染条：满格 = 重度门槛。 */
    static void pollutionBar(io.github.muxue1230.mi.core.gui.GuiWriter out, String medium, int value) {
        int lv = PollutionMath.level(value);
        double frac = Math.min(1.0, value / (double) PollutionMath.LEVELS[PollutionMath.LEVELS.length - 1]);
        out.bar(Component.translatable("mi.gui.env." + medium), frac, LEVEL_COLORS[lv],
                Component.translatable("mi.gui.env.points", value, grade(value)));
    }

    public static class MonitorBlockEntity extends BlockEntity implements ControlPoint, io.github.muxue1230.mi.core.gui.GuiDevice, io.github.muxue1230.mi.core.config.MiConfigurable {
        private String label = "";

        public MonitorBlockEntity(BlockPos pos, BlockState state) {
            super(MiEnvironment.MONITOR_BLOCK_ENTITY.get(), pos, state);
        }

        @Override
        public String label() {
            return label;
        }

        @Override
        public void setLabel(String l) {
            label = l == null ? "" : l.trim();
            setChanged();
            DataNetwork.changed();
        }

        @Override
        public double readControl(String field) {
            if (!(level instanceof ServerLevel sl)) return Double.NaN;
            Pollution p = Pollution.get(sl);
            return switch (field) {
                case "AIR" -> p.read(worldPosition, PollutionMath.AIR);
                case "WATER" -> p.read(worldPosition, PollutionMath.WATER);
                case "SOIL" -> p.read(worldPosition, PollutionMath.SOIL);
                case "", "LEVEL" -> p.worstLevel(worldPosition);
                case "WIND" -> Pollution.windDirection(sl);
                default -> Double.NaN;
            };
        }

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            if (!(level instanceof ServerLevel sl)) return;
            Pollution p = Pollution.get(sl);
            pollutionBar(out, "air", p.read(worldPosition, PollutionMath.AIR));
            pollutionBar(out, "water", p.read(worldPosition, PollutionMath.WATER));
            pollutionBar(out, "soil", p.read(worldPosition, PollutionMath.SOIL));
            out.value(Component.translatable("mi.gui.env.worst"), grade(p.read(worldPosition, worstMedium(p))));
            out.value(Component.translatable("mi.gui.env.wind"), Component.translatable("mi.gui.env.wind." + Pollution.windDirection(sl)));
            out.line(Component.translatable("mi.gui.env.monitor_hint", label));
            out.editor(0, label, false, Component.translatable("mi.gui.label_hint"));
        }

        private int worstMedium(Pollution p) {
            int best = PollutionMath.AIR;
            for (int m = 0; m < PollutionMath.MEDIA; m++) if (p.read(worldPosition, m) > p.read(worldPosition, best)) best = m;
            return best;
        }

        @Override
        public boolean guiText(net.minecraft.server.level.ServerPlayer player, int id, String text) {
            if (id != 0) return false;
            setLabel(text);
            return true;
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            if (!label.isEmpty()) tag.putString("label", label);
        }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            if (!label.isEmpty()) tag.putString("label", label);
        }

        @Override
        public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
            if (tag.contains("label")) setLabel(tag.getString("label"));
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.getBoolean(io.github.muxue1230.mi.core.config.MiConfigurable.CONFIG_ONLY_KEY)) {
                readConfig(tag, registries);
                return;
            }
            label = tag.getString("label");
        }
    }
}
