package io.github.muxue1230.mi.neoforge;

import io.github.muxue1230.mi.platform.FluidHandle;
import io.github.muxue1230.mi.platform.FluidSpec;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 流体注册：每种流体 = 流体类型 + 源 + 流动；液体另有方块与桶。客户端外观见 MiNeoForgeClient。 */
final class NeoForgeFluids {
    private static final Map<String, Registers> REGISTERS = new HashMap<>();
    private static final List<Handle> ALL = new ArrayList<>();

    private NeoForgeFluids() {}

    static List<Handle> all() {
        return Collections.unmodifiableList(ALL);
    }

    private record Registers(DeferredRegister<FluidType> types, DeferredRegister<Fluid> fluids,
                             DeferredRegister<Block> blocks, DeferredRegister<Item> items) {
        static Registers create(String ns, IEventBus bus) {
            Registers r = new Registers(DeferredRegister.create(NeoForgeRegistries.Keys.FLUID_TYPES, ns),
                    DeferredRegister.create(Registries.FLUID, ns), DeferredRegister.create(Registries.BLOCK, ns),
                    DeferredRegister.create(Registries.ITEM, ns));
            r.types.register(bus);
            r.fluids.register(bus);
            r.blocks.register(bus);
            r.items.register(bus);
            return r;
        }
    }

    static FluidHandle register(String ns, FluidSpec spec, IEventBus bus) {
        Registers r = REGISTERS.computeIfAbsent(ns, n -> Registers.create(n, bus));
        String name = spec.name();
        DeferredHolder<FluidType, FluidType> type = r.types.register(name, () -> new FluidType(FluidType.Properties.create()
                .descriptionId("fluid_type." + ns + "." + name)
                .density(spec.density())
                .viscosity(spec.viscosity())
                .temperature(Math.max(0, spec.temperature() / 10))
                .lightLevel(spec.luminosity())
                .canSwim(!spec.gaseous() && spec.temperature() < 3732)
                .canDrown(!spec.gaseous())
                .canExtinguish(false)
                .canConvertToSource(false)
                .supportsBoating(false)
                .sound(SoundActions.BUCKET_FILL, spec.temperature() > 3732 ? SoundEvents.BUCKET_FILL_LAVA : SoundEvents.BUCKET_FILL)
                .sound(SoundActions.BUCKET_EMPTY, spec.temperature() > 3732 ? SoundEvents.BUCKET_EMPTY_LAVA : SoundEvents.BUCKET_EMPTY)) {
            /** 灌桶时把流体的温度、压力、纯度抄到桶上（主规格 5.2）。 */
            @Override
            public net.minecraft.world.item.ItemStack getBucket(net.neoforged.neoforge.fluids.FluidStack stack) {
                net.minecraft.world.item.ItemStack bucket = super.getBucket(stack);
                if (!bucket.isEmpty()) FluidItemState.copy(stack, bucket);
                return bucket;
            }
        });

        Handle h = new Handle(spec, ResourceLocation.fromNamespaceAndPath(ns, name));
        BaseFlowingFluid.Properties props = new BaseFlowingFluid.Properties(type, () -> h.source.get(), () -> h.flowing.get())
                .slopeFindDistance(spec.viscosity() > 3000 ? 2 : 4)
                .levelDecreasePerBlock(spec.viscosity() > 3000 ? 2 : 1)
                .tickRate(Math.max(5, spec.viscosity() / 200));
        if (spec.placeable()) {
            h.block = r.blocks.register(name, () -> new LiquidBlock((BaseFlowingFluid) h.source.get(), BlockBehaviour.Properties.of()
                    .mapColor(MapColor.FIRE).replaceable().noCollission().strength(100f).pushReaction(PushReaction.DESTROY)
                    .noLootTable().liquid().lightLevel(s -> spec.luminosity())));
            h.bucket = r.items.register(name + "_bucket", () -> new MiBucketItem(h.source.get(),
                    new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));
            props.block(() -> (LiquidBlock) h.block.get()).bucket(() -> h.bucket.get());
        }
        h.source = r.fluids.register(name, () -> new BaseFlowingFluid.Source(props));
        h.flowing = r.fluids.register("flowing_" + name, () -> new BaseFlowingFluid.Flowing(props));
        h.type = type;
        ALL.add(h);
        return h;
    }

    static final class Handle implements FluidHandle {
        private final FluidSpec spec;
        private final ResourceLocation id;
        DeferredHolder<FluidType, FluidType> type;
        DeferredHolder<Fluid, Fluid> source;
        DeferredHolder<Fluid, Fluid> flowing;
        @Nullable DeferredHolder<Block, Block> block;
        @Nullable DeferredHolder<Item, Item> bucket;

        Handle(FluidSpec spec, ResourceLocation id) {
            this.spec = spec;
            this.id = id;
        }

        FluidType type() {
            return type.get();
        }

        @Override public FluidSpec spec() { return spec; }
        @Override public ResourceLocation id() { return id; }
        @Override public Fluid get() { return source.get(); }
        @Override public Fluid flowing() { return flowing.get(); }
        @Override public @Nullable Block block() { return block == null ? null : block.get(); }
        @Override public @Nullable Item bucket() { return bucket == null ? null : bucket.get(); }
    }
}
