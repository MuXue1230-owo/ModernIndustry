package io.github.muxue1230.mi.neoforge.compat.mekanism;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.neoforge.FluidItemState;
import mekanism.api.Action;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 通用机械（Mekanism）适配器（C0）。只有装了 Mekanism 且没在 mi-common.toml 里关掉时才会加载。
 * <ul>
 * <li>仅依赖公开的 {@code mekanism.api} 包与 NeoForge 标准 {@link BlockCapability}（不引用 Mekanism 内部实现类）；</li>
 * <li>化学品互通：对照表数据驱动（{@code data/mi/compat/mekanism_chemicals.json}，整合包可在 {@code data/&lt;ns&gt;/compat/mekanism_chemicals.json} 中追加、覆盖或置空删除），
 * 仅放行默认状态（常温、常压、工业级纯度）的流体（D7）；</li>
 * <li>电能经并网变流器（Mekanism 也是 1 FE = 2.5 J，两边焦耳一致）；</li>
 * <li>材料靠 c: 标签与产物统一数据表（{@code data/mi/compat/unification.json}）；配方与平衡数值见 {@code tools/gen_compat.py}。</li>
 * </ul>
 */
public final class MekanismCompat {
    private static final String RESOURCE_PATH = "compat/mekanism_chemicals.json";

    /**
     * Mekanism 化学品方块能力（与 Mekanism 注册的 {@code mekanism:chemical_handler} 为同一个 interned 实例，
     * 无需引用 Mekanism 内部 Capabilities 类）。
     */
    public static final BlockCapability<IChemicalHandler, @Nullable Direction> CHEMICAL_CAP =
            BlockCapability.createSided(ResourceLocation.fromNamespaceAndPath(MekanismAPI.MEKANISM_MODID, "chemical_handler"),
                    IChemicalHandler.class);

    private static volatile Map<String, String> chemToFluid = Map.of();
    private static volatile Map<String, String> fluidToChem = Map.of();

    static {
        loadBuiltIn();
    }

    private MekanismCompat() {}

    public static void init(IEventBus modBus) {
        loadBuiltIn();
        modBus.addListener(RegisterCapabilitiesEvent.class, MekanismCompat::onRegister);
        NeoForge.EVENT_BUS.addListener(MekanismCompat::onAddReloadListener);
    }

    private static void onRegister(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(CHEMICAL_CAP, MiLogistics.FLUID_PORT_BLOCK_ENTITY.get(),
                (be, side) -> new FluidChemicalHandler(be, side));
    }

    private static void onAddReloadListener(AddReloadListenerEvent event) {
        event.addListener(new ReloadListener());
    }

    /** 当前生效的 Mekanism 化学品 ID → 现代工业流体 ID 只读视图。 */
    public static Map<String, String> chemicals() {
        return chemToFluid;
    }

    /** 加载内置的 {@code data/mi/compat/mekanism_chemicals.json}（找不到文件时回退默认 7 项）。 */
    public static void loadBuiltIn() {
        Map<String, String> map = new LinkedHashMap<>();
        var modFile = ModList.get() == null ? null : ModList.get().getModFileById(MiConstants.MOD_ID);
        if (modFile != null) {
            Path path = modFile.getFile().findResource("data", MiConstants.MOD_ID, "compat", "mekanism_chemicals.json");
            if (Files.isRegularFile(path)) {
                try (Reader r = Files.newBufferedReader(path)) {
                    JsonElement el = JsonParser.parseReader(r);
                    if (el.isJsonObject()) parseInto(el.getAsJsonObject(), map);
                } catch (IOException | RuntimeException e) {
                    MiCore.LOGGER.warn("读取内置 Mekanism 化学品对照表失败：{}", e.getMessage());
                }
            }
        }
        if (map.isEmpty()) {
            map.put("mekanism:hydrogen", "mi:hydrogen");
            map.put("mekanism:chlorine", "mi:chlorine");
            map.put("mekanism:sulfur_dioxide", "mi:sulfur_dioxide");
            map.put("mekanism:sulfuric_acid", "mi:sulfuric_acid");
            map.put("mekanism:ethene", "mi:ethylene");
            map.put("mekanism:brine", "mi:brine");
            map.put("mekanism:steam", "mi:low_pressure_steam");
        }
        reload(map);
    }

    /** 原子替换当前生效的对照表（数据包重载或测试使用）。 */
    public static void reload(Map<String, String> mappings) {
        Map<String, String> forward = new LinkedHashMap<>();
        Map<String, String> reverse = new LinkedHashMap<>();
        for (var e : mappings.entrySet()) {
            String chem = e.getKey();
            String fluid = e.getValue();
            if (chem == null || chem.isEmpty() || fluid == null || fluid.isEmpty()) continue;
            if (ResourceLocation.tryParse(chem) == null || ResourceLocation.tryParse(fluid) == null) continue;
            forward.put(chem, fluid);
            reverse.putIfAbsent(fluid, chem);
        }
        chemToFluid = Collections.unmodifiableMap(forward);
        fluidToChem = Collections.unmodifiableMap(reverse);
    }

    static void parseInto(JsonObject obj, Map<String, String> out) {
        for (var e : obj.entrySet()) {
            if (e.getKey().startsWith("_")) continue;
            if (e.getValue().isJsonNull()) {
                out.remove(e.getKey());
            } else if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isString()) {
                String val = e.getValue().getAsString().trim();
                if (val.isEmpty()) {
                    out.remove(e.getKey());
                } else {
                    out.put(e.getKey(), val);
                }
            }
        }
    }

    public static @Nullable Fluid fluidFor(Chemical chemical) {
        ResourceLocation id = MekanismAPI.CHEMICAL_REGISTRY.getKey(chemical);
        String fluid = id == null ? null : chemToFluid.get(id.toString());
        if (fluid == null) return null;
        Fluid f = BuiltInRegistries.FLUID.get(ResourceLocation.parse(fluid));
        return f == Fluids.EMPTY ? null : f;
    }

    public static @Nullable Holder<Chemical> chemicalHolderFor(Fluid fluid) {
        ResourceLocation fluidKey = BuiltInRegistries.FLUID.getKey(fluid);
        String chemId = fluidToChem.get(fluidKey.toString());
        if (chemId == null) return null;
        var opt = MekanismAPI.CHEMICAL_REGISTRY.getHolder(ResourceLocation.parse(chemId));
        if (opt.isEmpty() || opt.get().is(MekanismAPI.EMPTY_CHEMICAL_KEY)) return null;
        return opt.get();
    }

    public static @Nullable Chemical chemicalFor(Fluid fluid) {
        Holder<Chemical> holder = chemicalHolderFor(fluid);
        return holder == null ? null : holder.value();
    }

    private static final class ReloadListener extends SimplePreparableReloadListener<Map<String, String>> {
        @Override
        protected Map<String, String> prepare(ResourceManager manager, ProfilerFiller profiler) {
            Map<String, String> out = new LinkedHashMap<>();
            ResourceLocation primary = MiConstants.id(RESOURCE_PATH);
            for (Resource res : manager.getResourceStack(primary)) {
                readResource(primary, res, out);
            }
            for (var entry : manager.listResourceStacks("compat",
                    rl -> rl.getPath().equals(RESOURCE_PATH) && !rl.equals(primary)).entrySet()) {
                for (Resource res : entry.getValue()) {
                    readResource(entry.getKey(), res, out);
                }
            }
            return out;
        }

        @Override
        protected void apply(Map<String, String> mappings, ResourceManager manager, ProfilerFiller profiler) {
            MekanismCompat.reload(mappings);
            MiCore.LOGGER.info("Mekanism 化学品对照表已重载：{} 条映射", chemToFluid.size());
        }

        private static void readResource(ResourceLocation id, Resource res, Map<String, String> out) {
            try (Reader r = res.openAsReader()) {
                JsonElement el = JsonParser.parseReader(r);
                if (el.isJsonObject()) parseInto(el.getAsJsonObject(), out);
            } catch (IOException | RuntimeException e) {
                MiCore.LOGGER.warn("读取 Mekanism 化学品对照表 {} 失败：{}", id, e.getMessage());
            }
        }
    }

    /** 把流体口的流体能力包装成化学品能力：只对照表里的那几种起作用，且仅放行默认状态流体（D7）。 */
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
            if (s.isEmpty() || !FluidItemState.isDefaultState(s)) return ChemicalStack.EMPTY;
            Holder<Chemical> c = chemicalHolderFor(s.getFluid());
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
            if (!cur.isEmpty() && !FluidItemState.isDefaultState(cur)) return false;
            return f.isFluidValid(tank, new FluidStack(fluid, 1));
        }

        @Override
        public ChemicalStack insertChemical(int tank, ChemicalStack stack, Action action) {
            IFluidHandler f = fluids();
            Fluid fluid = stack.isEmpty() ? null : fluidFor(stack.getChemical());
            if (f == null || fluid == null) return stack;
            FluidStack cur = f.getFluidInTank(tank);
            if (!cur.isEmpty() && !FluidItemState.isDefaultState(cur)) return stack;
            int amount = (int) Math.min(Integer.MAX_VALUE, stack.getAmount());
            int filled = f.fill(new FluidStack(fluid, amount),
                    action.execute() ? IFluidHandler.FluidAction.EXECUTE : IFluidHandler.FluidAction.SIMULATE);
            return filled >= stack.getAmount() ? ChemicalStack.EMPTY : stack.copyWithAmount(stack.getAmount() - filled);
        }

        @Override
        public ChemicalStack extractChemical(int tank, long amount, Action action) {
            IFluidHandler f = fluids();
            if (f == null || amount <= 0) return ChemicalStack.EMPTY;
            FluidStack in = f.getFluidInTank(tank);
            if (in.isEmpty() || !FluidItemState.isDefaultState(in)) return ChemicalStack.EMPTY;
            Holder<Chemical> c = chemicalHolderFor(in.getFluid());
            if (c == null) return ChemicalStack.EMPTY;
            FluidStack drained = f.drain(in.copyWithAmount((int) Math.min(Integer.MAX_VALUE, amount)),
                    action.execute() ? IFluidHandler.FluidAction.EXECUTE : IFluidHandler.FluidAction.SIMULATE);
            return drained.isEmpty() ? ChemicalStack.EMPTY : new ChemicalStack(c, drained.getAmount());
        }
    }
}
