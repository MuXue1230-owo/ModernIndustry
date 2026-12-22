package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.CurrentType;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;

/**
 * 热网的热源（主规格能源补全）：往热管网络送热，供带热口的炉子、锅炉用。
 * <ul>
 *   <li>电加热器：MV 电，200 kW，电热转换 100%；</li>
 *   <li>燃烧加热器：烧煤 / 木炭 / 焦炭 / 烟煤（漏斗可送料），50 kW，热效率 85%。</li>
 * </ul>
 */
public class HeaterBlock extends ServiceBlock implements EntityBlock {
    public static final long ELECTRIC_POWER = 200_000;
    public static final long COMBUSTION_POWER = 50_000;
    public static final double COMBUSTION_EFFICIENCY = 0.85;
    /** 燃料热值 J（与小锅炉一致）。 */
    static Map<Item, Long> fuels() {
        return Map.of(Items.COAL, 4_000_000L, Items.CHARCOAL, 4_000_000L, Items.COAL_BLOCK, 36_000_000L,
                MiItems.COKE.get(), 5_000_000L, MiItems.BITUMINOUS_COAL.get(), 4_500_000L);
    }

    private final boolean electric;

    public HeaterBlock(Properties properties, boolean electric) {
        super(properties);
        this.electric = electric;
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.LIT, false));
    }

    public boolean electric() {
        return electric;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.LIT);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HeaterBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (be instanceof HeaterBlockEntity h) h.tick((ServerLevel) l);
        };
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof HeaterBlockEntity h) {
            net.minecraft.world.Containers.dropContents(level, pos, h.fuel);
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (electric || !fuels().containsKey(stack.getItem())) return super.useItemOn(stack, state, level, pos, player, hand, hit);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof HeaterBlockEntity h) {
            ItemStack slot = h.fuel.get(0);
            if (slot.isEmpty() || ItemStack.isSameItemSameComponents(slot, stack)) {
                int room = stack.getMaxStackSize() - slot.getCount();
                int n = Math.min(room, stack.getCount());
                if (n > 0) {
                    h.setItem(0, stack.copyWithCount(slot.getCount() + n));
                    stack.shrink(n);
                }
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (ServiceProfile.enabled()) return super.useWithoutItem(state, level, pos, player, hit);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof HeaterBlockEntity h) {
            player.displayClientMessage(Component.translatable(getDescriptionId()).append(String.format(Locale.ROOT,
                    ": %,d kJ", h.heat / 1000)).append(electric ? Component.empty() : Component.literal(" · ").append(h.fuel.get(0).getHoverName())
                    .append(" ×" + h.fuel.get(0).getCount())), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class HeaterBlockEntity extends ServiceEntity implements EnergyEndpoints.Multi, Container {
        private final NonNullList<ItemStack> fuel = NonNullList.withSize(1, ItemStack.EMPTY);
        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            if (ServiceProfile.enabled()) out.tab(field("device"));
            if (service.rating() != null) out.value(field("limit"), format("%.1f kW", service.design().watts() * service.throughput(now()) / 1000));
            out.value(field("heat"), format("%,d J", heat));
            if (!isElectric()) out.value(field("fuel"), fuel.get(0).getHoverName().copy().append(" ×" + fuel.get(0).getCount()));
            if (ServiceProfile.enabled()) {
                out.tab(field("service"));
                super.writeGui(out);
            }
        }

        /** 待送出的热 J。 */
        private long heat;
        /** 电加热器收到的电 J。 */
        private long electricity;
        /** 燃烧加热器正在烧的燃料剩余热值 J。 */
        private long burning;

        private final EnergyEndpoint heatEnd = new EnergyEndpoint() {
            @Override public EnergyMedium medium() { return EnergyMedium.HEAT; }
            @Override public @Nullable VoltageTier tier() { return null; }
            @Override public boolean isProducer() { return true; }
            @Override public long available() { return heat; }
            @Override public long extract(long joules) {
                long n = Math.min(joules, heat);
                heat -= n;
                if (n > 0) setChanged();
                return n;
            }
            @Override public long demand() { return 0; }
            @Override public long accept(long joules, double rpm) { return 0; }
        };
        private final EnergyEndpoint electricEnd = new EnergyEndpoint() {
            @Override public EnergyMedium medium() { return EnergyMedium.ELECTRIC; }
            @Override public VoltageTier tier() { return VoltageTier.MV; }
            @Override public CurrentType currentType() { return CurrentType.ANY; }
            @Override public boolean isProducer() { return false; }
            @Override public long available() { return 0; }
            @Override public long extract(long joules) { return 0; }
            @Override public long demand() { return service.unavailable(now()) ? 0 : Math.max(0, ELECTRIC_POWER - electricity); }
            @Override public long accept(long joules, double rpm) {
                long n = Math.min(joules, demand());
                electricity += n;
                if (n > 0) setChanged();
                return n;
            }
            @Override public void overvoltage() {
                if (level instanceof ServerLevel sl) sl.destroyBlock(worldPosition, false);
            }
        };

        public HeaterBlockEntity(BlockPos pos, BlockState state) {
            super(MiPower.HEATER_BLOCK_ENTITY.get(), pos, state);
        }

        private boolean isElectric() {
            return getBlockState().getBlock() instanceof HeaterBlock h && h.electric();
        }

        public long heat() {
            return heat;
        }

        @Override
        public @Nullable EnergyEndpoint endpoint(EnergyMedium medium) {
            if (medium.equals(EnergyMedium.HEAT)) return heatEnd;
            if (medium.equals(EnergyMedium.ELECTRIC) && isElectric()) return electricEnd;
            return null;
        }

        void tick(ServerLevel level) {
            long cap = (isElectric() ? ELECTRIC_POWER : COMBUSTION_POWER);
            long room = cap - heat;
            boolean lit = false;
            boolean fitted = service.rating() != null;
            if (fitted) service.work(now(), .05, 0, 0, 0);
            if (room > 0 && !service.unavailable(now())) {
                long step = (long) (cap * service.throughput(now()) / 20);
                if (isElectric()) {
                    long n = Math.min(Math.min(step, room), electricity);
                    electricity -= n;
                    heat += fitted ? service.convert(now(), n, service.efficiency(1, now())) : n;
                    lit = n > 0;
                } else {
                    if (burning <= 0) {
                        Long value = fuels().get(fuel.get(0).getItem());
                        if (value != null) {
                            fuel.get(0).shrink(1);
                            burning = Math.round(value * COMBUSTION_EFFICIENCY);
                            setChanged();
                        }
                    }
                    long n = Math.min(Math.min(step, room), burning);
                    burning -= n;
                    heat += fitted ? service.convert(now(), n, service.efficiency(1, now())) : n;
                    lit = n > 0;
                }
                if (lit) setChanged();
            } else if (!fitted) {
                lit = isElectric() ? electricity > 0 : burning > 0;
            }
            // 加热器是热网的产出端：自己不推，热网就没人求解，热量送不出去
            if (heat > 0) LineNetworks.get(level).pump(worldPosition, EnergyMedium.HEAT);
            BlockState s = getBlockState();
            if (s.getValue(BlockStateProperties.LIT) != lit) level.setBlock(worldPosition, s.setValue(BlockStateProperties.LIT, lit), 3);
        }

        // ---- 容器：燃烧加热器的燃料格（漏斗可送料）----
        @Override public int getContainerSize() { return isElectric() ? 0 : 1; }
        @Override public boolean isEmpty() { return fuel.get(0).isEmpty(); }
        @Override public ItemStack getItem(int slot) { return fuel.get(slot); }
        @Override public ItemStack removeItem(int slot, int amount) {
            ItemStack r = ContainerHelper.removeItem(fuel, slot, amount);
            if (!r.isEmpty()) setChanged();
            return r;
        }
        @Override public ItemStack removeItemNoUpdate(int slot) { return ContainerHelper.takeItem(fuel, slot); }
        @Override public void setItem(int slot, ItemStack stack) {
            fuel.set(slot, stack);
            setChanged();
        }
        @Override public boolean canPlaceItem(int slot, ItemStack stack) { return !isElectric() && fuels().containsKey(stack.getItem()); }
        @Override public boolean stillValid(Player player) { return Container.stillValidBlockEntity(this, player); }
        @Override public void clearContent() { fuel.clear(); }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            ContainerHelper.saveAllItems(tag, fuel, registries);
            tag.putLong("heat", heat);
            tag.putLong("electricity", electricity);
            tag.putLong("burning", burning);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            fuel.clear();
            ContainerHelper.loadAllItems(tag, fuel, registries);
            heat = tag.getLong("heat");
            electricity = tag.getLong("electricity");
            burning = tag.getLong("burning");
        }
    }
}
