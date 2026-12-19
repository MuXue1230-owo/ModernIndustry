package io.github.muxue1230.mi.neoforge.compat.viewer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.multiblock.ModuleBlock;
import io.github.muxue1230.mi.api.multiblock.PortBlock;
import io.github.muxue1230.mi.api.multiblock.StructureKind;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.core.config.MiClientConfig;
import io.github.muxue1230.mi.multiblock.StructureRegistry;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.multiblock.definition.BlockMatcher;
import io.github.muxue1230.mi.multiblock.definition.Cell;
import io.github.muxue1230.mi.multiblock.definition.SegmentDefinition;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinition;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinitionParser;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * JEI 与原生 EMI 插件共用的配方与多方块结构展示工具（不含任何 JEI/EMI 类引用）。
 */
public final class ViewerData {
    public static final int PROCESS_W = 176;
    public static final int PROCESS_COLS = 3;
    public static final int STRUCT_W = 176;
    public static final int STRUCT_H = 166;
    public static final int STRUCT_MAT_Y = 128;
    public static final int STRUCT_VIEW_Y = 20;
    public static final int STRUCT_VIEW_BOTTOM = STRUCT_MAT_Y - 13;
    public static final int BTN_Y = 9;
    public static final int BTN_PREV_X = STRUCT_W - 64;
    public static final int BTN_NEXT_X = STRUCT_W - 52;
    public static final int BTN_ALL_X = STRUCT_W - 40;
    public static final int BTN_W = 11;
    public static final int BTN_ALL_W = 18;

    /** 合并设施与非多方块设备：结构定义里没写 process 参数的在这里补上。 */
    private static final Map<String, List<String>> EXTRA_CATALYSTS = Map.ofEntries(
            Map.entry("copper_smelter", List.of("copper_zinc_plant_controller")),
            Map.entry("acid_plant", List.of("copper_zinc_plant_controller")),
            Map.entry("electrolysis", List.of("copper_zinc_plant_controller")),
            Map.entry("distillation", List.of("petrochemical_plant_controller")),
            Map.entry("cracking", List.of("petrochemical_plant_controller")),
            Map.entry("polymerization", List.of("petrochemical_plant_controller")),
            Map.entry("assembly", List.of("assembly_station_controller", "hand_assembly_bench")),
            Map.entry("hand_crusher", List.of("hand_crusher")),
            Map.entry("rolling_line", List.of("caster_controller", "rolling_stand_controller", "flying_shear_controller", "coiler_controller")),
            Map.entry("oil_pump", List.of("oil_pump_controller")),
            Map.entry("seawater_intake", List.of("seawater_intake_controller")));

    private static List<StructureDefinition> builtInStructures;

    private ViewerData() {}

    /** 客户端获取结构定义：单人直接用已加载的，连专用服时读模组自带定义文件。 */
    public static Collection<StructureDefinition> allStructures() {
        Collection<StructureDefinition> loaded = StructureRegistry.INSTANCE.all();
        if (!loaded.isEmpty()) return loaded;
        if (builtInStructures == null) builtInStructures = readBuiltInStructures();
        return builtInStructures;
    }

    /** 展示在查看器里的正式结构列表（排除 prototype）。 */
    public static List<StructureDefinition> displayStructures() {
        return allStructures().stream()
                .filter(d -> !d.id().getPath().startsWith("prototype"))
                .sorted(Comparator.comparing(d -> d.id().toString()))
                .toList();
    }

    private static List<StructureDefinition> readBuiltInStructures() {
        List<StructureDefinition> out = new ArrayList<>();
        var file = ModList.get().getModFileById(MiConstants.MOD_ID);
        if (file == null) return out;
        Path dir = file.getFile().findResource("data", MiConstants.MOD_ID, "mi", "structure");
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String name = p.getFileName().toString();
                ResourceLocation id = MiConstants.id(name.substring(0, name.length() - 5));
                try (Reader r = Files.newBufferedReader(p)) {
                    JsonObject json = JsonParser.parseReader(r).getAsJsonObject();
                    var kind = StructureDefinitionParser.kind(json);
                    if (kind == StructureKind.COMPOSITE || kind == StructureKind.SPATIAL) continue;
                    out.add(StructureDefinitionParser.parse(id, json));
                } catch (IOException | RuntimeException e) {
                    MiCore.LOGGER.warn("配方查看器：读取结构 {} 失败：{}", id, e.getMessage());
                }
            }
        } catch (IOException e) {
            MiCore.LOGGER.warn("配方查看器：列出结构定义失败：{}", e.getMessage());
        }
        return out;
    }

    public static List<ItemLike> catalysts(ResourceLocation process) {
        Set<ItemLike> out = new LinkedHashSet<>();
        for (StructureDefinition def : allStructures()) {
            if (def.parameters().getString("process").equals(process.toString())) out.add(def.controller());
        }
        if (process.getNamespace().equals(MiConstants.MOD_ID)) {
            for (String id : EXTRA_CATALYSTS.getOrDefault(process.getPath(), List.of())) {
                Block b = BuiltInRegistries.BLOCK.get(MiConstants.id(id));
                if (b != Blocks.AIR) out.add(b);
            }
        }
        return List.copyOf(out);
    }

    public static ResourceLocation processCategoryId(ResourceLocation process) {
        return ResourceLocation.fromNamespaceAndPath(process.getNamespace(), "process/" + process.getPath());
    }

    public static Component processTitle(ResourceLocation process) {
        return Component.translatableWithFallback("mi.process." + process.getPath(), process.getPath());
    }

    public static int rowsFor(int n) {
        return Math.max(1, (n + PROCESS_COLS - 1) / PROCESS_COLS);
    }

    public static int inputCount(ProcessRecipe r) {
        int parts = 0;
        for (ProcessRecipe.Operation op : r.operations()) if (op.part().isPresent()) parts++;
        return r.itemInputs().size() + r.fluidInputs().size() + parts;
    }

    public static int outputCount(ProcessRecipe r) {
        return r.itemOutputs().size() + r.fluidOutputs().size();
    }

    public static List<ItemStack> stacks(ProcessRecipe.ItemInput in) {
        return Arrays.stream(in.ingredient().getItems()).map(s -> s.copyWithCount(in.count())).toList();
    }

    public static String fmtC(int t) {
        return MiClientConfig.temperature(Temperature.toCelsius(t), 0);
    }

    public static String power(long w) {
        if (w >= 1_000_000) return String.format(Locale.ROOT, "%.2f MW", w / 1e6);
        if (w >= 1_000) return String.format(Locale.ROOT, "%.1f kW", w / 1e3);
        return w + " W";
    }

    public static List<Component> fluidTooltips(@Nullable Integer min, @Nullable Integer max, @Nullable Integer out, long pressure) {
        List<Component> tips = new ArrayList<>();
        if (min != null) tips.add(Component.translatable("mi.jei.min_temp", fmtC(min)).withStyle(ChatFormatting.GOLD));
        if (max != null) tips.add(Component.translatable("mi.jei.max_temp", fmtC(max)).withStyle(ChatFormatting.GOLD));
        if (out != null) tips.add(Component.translatable("mi.jei.out_temp", fmtC(out)).withStyle(ChatFormatting.GOLD));
        if (pressure > Units.ATMOSPHERE_PA) {
            tips.add(Component.literal(MiClientConfig.pressure(Units.toBar(pressure))).withStyle(ChatFormatting.GRAY));
        }
        return tips;
    }

    /** 工艺配方下方的说明行（JEI 与 EMI 共用）。 */
    public static List<Component> infoLines(ProcessRecipe r) {
        List<Component> lines = new ArrayList<>();
        Component time = Component.translatable("mi.jei.duration", String.format(Locale.ROOT, "%.1f", r.duration() / 20.0));
        if (!r.operations().isEmpty()) {
            List<String> ops = new ArrayList<>();
            for (ProcessRecipe.Operation op : r.operations()) {
                ops.add(Component.translatableWithFallback("mi.operation." + op.operation().getPath(), op.operation().getPath()).getString());
            }
            lines.add(Component.translatable("mi.jei.operations", String.join(" → ", ops)));
        } else {
            lines.add(time);
        }
        for (ProcessRecipe.EnergyUse e : r.energy()) {
            lines.add(Component.translatable("mi.jei.energy",
                    Component.translatableWithFallback("mi.energy_medium." + e.medium().id().getPath(), e.medium().id().getPath()),
                    power(e.power())));
        }
        var c = r.conditions();
        if (c.minTemperature().isPresent() || c.maxTemperature().isPresent()) {
            String lo = c.minTemperature().map(ViewerData::fmtC).orElse("");
            String hi = c.maxTemperature().map(ViewerData::fmtC).orElse("");
            lines.add(Component.translatable("mi.jei.temperature", lo.isEmpty() ? "≤ " + hi : hi.isEmpty() ? "≥ " + lo : lo + " – " + hi));
        }
        if (c.minPressure().isPresent() || c.maxPressure().isPresent()) {
            String lo = c.minPressure().map(p -> MiClientConfig.pressure(Units.toBar(p))).orElse("");
            String hi = c.maxPressure().map(p -> MiClientConfig.pressure(Units.toBar(p))).orElse("");
            lines.add(Component.translatable("mi.jei.pressure", lo.isEmpty() ? "≤ " + hi : hi.isEmpty() ? "≥ " + lo : lo + " – " + hi));
        }
        c.capabilities().forEach((k, v) -> lines.add(Component.translatable("mi.jei.capability",
                Component.translatableWithFallback("mi.capability." + k.getPath(), k.getPath()), v)));
        if (c.cleanliness() > 0) lines.add(Component.translatable("mi.jei.cleanliness", c.cleanliness()));
        c.minInputPurity().ifPresent(p -> lines.add(Component.translatable("mi.jei.min_purity",
                Component.translatable("mi.purity." + p.getSerializedName()))));
        r.outputPurity().ifPresent(p -> lines.add(Component.translatable("mi.jei.out_purity",
                Component.translatable("mi.purity." + p.getSerializedName()))));
        if (r.heat() > 0) lines.add(Component.translatable("mi.jei.heat", String.format(Locale.ROOT, "%.0f kJ", r.heat() / 1000.0)));
        return lines;
    }

    // ---- 多方块 3D 结构预览（JEI 与 EMI 共用） ----

    public record MaterialEntry(char key, int count, List<ItemStack> stacks, BlockMatcher matcher) {}

    public static final class StructureView {
        public final List<List<Cell>> layers;
        public final int minX, minY, minZ, w, h, d;
        public final Map<Character, List<ItemStack>> display;
        public float yaw = 225, pitch = 30, zoom = 1;
        public int layer = -1;
        public boolean touched;

        StructureView(List<List<Cell>> layers, int minX, int minY, int minZ, int w, int h, int d, Map<Character, List<ItemStack>> display) {
            this.layers = layers;
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.w = w;
            this.h = h;
            this.d = d;
            this.display = display;
        }

        public boolean handleLayerClick(double x, double y) {
            if (y < BTN_Y || y >= BTN_Y + 10) return false;
            int n = layers.size();
            if (x >= BTN_PREV_X && x < BTN_PREV_X + BTN_W) layer = layer < 0 ? n - 1 : Math.max(0, layer - 1);
            else if (x >= BTN_NEXT_X && x < BTN_NEXT_X + BTN_W) layer = layer < 0 ? 0 : (layer + 1 >= n ? -1 : layer + 1);
            else if (x >= BTN_ALL_X && x < BTN_ALL_X + BTN_ALL_W) layer = -1;
            else return false;
            Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
            return true;
        }

        public void drag(double dx, double dy) {
            touched = true;
            yaw += (float) dx * 2.5f;
            pitch = Mth.clamp(pitch + (float) dy * 2.5f, -89, 89);
        }

        public void zoomBy(double scrollY) {
            zoom = Mth.clamp(zoom * (float) Math.pow(1.15, scrollY), 0.4f, 4f);
        }
    }

    public static StructureView buildStructureView(StructureDefinition def) {
        List<Cell> cells = def.layout(def.defaultSegmentCounts());
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (Cell c : cells) {
            minX = Math.min(minX, c.x()); maxX = Math.max(maxX, c.x());
            minY = Math.min(minY, c.y()); maxY = Math.max(maxY, c.y());
            minZ = Math.min(minZ, c.z()); maxZ = Math.max(maxZ, c.z());
        }
        List<List<Cell>> layers = new ArrayList<>();
        for (int y = minY; y <= maxY; y++) layers.add(new ArrayList<>());
        Map<Character, List<ItemStack>> display = new LinkedHashMap<>();
        for (Cell c : cells) {
            layers.get(c.y() - minY).add(c);
            display.computeIfAbsent(c.key(), k -> stacksOf(c.matcher()));
        }
        return new StructureView(layers, minX, minY, minZ, maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1, display);
    }

    public static List<MaterialEntry> materials(StructureView v) {
        Map<Character, Integer> counts = new LinkedHashMap<>();
        Map<Character, BlockMatcher> matchers = new LinkedHashMap<>();
        for (List<Cell> layer : v.layers) {
            for (Cell c : layer) {
                if (c.matcher() instanceof BlockMatcher.Controller || v.display.get(c.key()).isEmpty()) continue;
                counts.merge(c.key(), 1, Integer::sum);
                matchers.putIfAbsent(c.key(), c.matcher());
            }
        }
        List<MaterialEntry> out = new ArrayList<>();
        counts.entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<Character, Integer> e) -> -e.getValue()))
                .limit(18)
                .forEach(e -> {
                    List<ItemStack> stacks = v.display.get(e.getKey()).stream().map(s -> s.copyWithCount(e.getValue())).toList();
                    out.add(new MaterialEntry(e.getKey(), e.getValue(), stacks, matchers.getOrDefault(e.getKey(), new BlockMatcher.Any())));
                });
        return out;
    }

    public static List<ItemStack> stacksOf(BlockMatcher m) {
        Set<Block> blocks = new LinkedHashSet<>();
        collect(m, blocks);
        List<ItemStack> out = new ArrayList<>();
        for (Block b : blocks) {
            ItemStack s = new ItemStack(b);
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private static void collect(BlockMatcher m, Set<Block> out) {
        switch (m) {
            case BlockMatcher.Controller c -> out.add(c.block());
            case BlockMatcher.BlockIs b -> out.add(b.block());
            case BlockMatcher.StateIs s -> out.add(s.block());
            case BlockMatcher.TagIs t -> BuiltInRegistries.BLOCK.getTag(t.tag()).ifPresent(set -> {
                for (Holder<Block> h : set) out.add(h.value());
            });
            case BlockMatcher.Port p -> {
                collect(p.orElse(), out);
                for (Block b : BuiltInRegistries.BLOCK) {
                    if (b instanceof PortBlock pb && p.types().contains(pb.portType(b.defaultBlockState()))) out.add(b);
                }
            }
            case BlockMatcher.Slot s -> {
                collect(s.orElse(), out);
                for (Block b : BuiltInRegistries.BLOCK) {
                    if (b instanceof ModuleBlock mb && s.moduleTypes().contains(mb.moduleType(b.defaultBlockState()))) out.add(b);
                }
            }
            case BlockMatcher.AnyOf a -> a.options().forEach(o -> collect(o, out));
            default -> {}
        }
    }

    public static void drawStructure(StructureDefinition def, StructureView v, GuiGraphics g, double mouseX, double mouseY) {
        Font font = Minecraft.getInstance().font;
        g.drawString(font, font.plainSubstrByWidth(Component.translatable(ControllerBlockEntity.structureNameKey(def.id())).getString(), STRUCT_W - 22),
                0, 0, 0xFF404040, false);
        Component layerText = v.layer < 0 ? Component.translatable("mi.jei.layer_all", v.layers.size())
                : Component.translatable("mi.jei.layer", v.layer + 1, v.layers.size());
        g.drawString(font, layerText, 0, 10, 0xFF707070, false);
        drawButton(g, font, BTN_PREV_X, BTN_W, "<", mouseX, mouseY);
        drawButton(g, font, BTN_NEXT_X, BTN_W, ">", mouseX, mouseY);
        drawButton(g, font, BTN_ALL_X, BTN_ALL_W, "∀", mouseX, mouseY);
        g.fill(0, STRUCT_VIEW_Y, STRUCT_W, STRUCT_VIEW_BOTTOM, 0x30000000);
        render3d(g, v);
        g.drawString(font, Component.translatable("mi.jei.drag_hint"), 2, STRUCT_VIEW_BOTTOM - 9, 0x80FFFFFF, false);
        if (def.isModular()) {
            List<String> segs = new ArrayList<>();
            for (SegmentDefinition s : def.segments()) segs.add(s.name() + " " + s.min() + "–" + s.max());
            g.drawString(font, font.plainSubstrByWidth(Component.translatable("mi.jei.segments", String.join(", ", segs)).getString(), STRUCT_W),
                    0, STRUCT_MAT_Y - 11, 0xFF707070, false);
        }
    }

    private static void drawButton(GuiGraphics g, Font font, int x, int w, String label, double mx, double my) {
        boolean hover = mx >= x && mx < x + w && my >= BTN_Y && my < BTN_Y + 10;
        g.fill(x, BTN_Y, x + w, BTN_Y + 10, 0xFF373737);
        g.fill(x, BTN_Y, x + w - 1, BTN_Y + 9, hover ? 0xFFA8A8B8 : 0xFF8B8B8B);
        g.drawCenteredString(font, label, x + w / 2, BTN_Y + 1, 0xFFFFFFFF);
    }

    private static @Nullable BlockState stateOf(StructureView v, Cell c) {
        List<ItemStack> stacks = v.display.get(c.key());
        if (stacks.isEmpty()) return null;
        ItemStack st = stacks.get((int) ((System.currentTimeMillis() / 1000) % stacks.size()));
        Block block = Block.byItem(st.getItem());
        if (block == Blocks.AIR) return null;
        BlockState state = block.defaultBlockState();
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        }
        return state;
    }

    public static void render3d(GuiGraphics g, StructureView v) {
        var mc = Minecraft.getInstance();
        if (!v.touched) v.yaw = 225 + (System.currentTimeMillis() % 36000) / 100f;
        int top = v.layer < 0 ? v.layers.size() - 1 : v.layer;
        float diag = (float) Math.sqrt(v.w * v.w + v.d * v.d + v.h * v.h);
        float scale = Math.min(STRUCT_W, STRUCT_VIEW_BOTTOM - STRUCT_VIEW_Y) / Math.max(1, diag) * v.zoom;
        var m = g.pose().last().pose();
        int ox = (int) m.m30(), oy = (int) m.m31();
        g.flush();
        g.enableScissor(ox, oy + STRUCT_VIEW_Y, ox + STRUCT_W, oy + STRUCT_VIEW_BOTTOM);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(STRUCT_W / 2f, (STRUCT_VIEW_Y + STRUCT_VIEW_BOTTOM) / 2f, 200);
        pose.scale(scale, -scale, scale);
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(v.pitch));
        pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(v.yaw));
        pose.translate(-v.w / 2f, -v.h / 2f, -v.d / 2f);
        com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
        var dispatcher = mc.getBlockRenderer();
        var buffers = g.bufferSource();
        var rand = RandomSource.create(42);
        for (int li = 0; li <= top; li++) {
            for (Cell c : v.layers.get(li)) {
                var state = stateOf(v, c);
                if (state == null) continue;
                pose.pushPose();
                pose.translate(c.x() - v.minX, c.y() - v.minY, c.z() - v.minZ);
                var model = dispatcher.getBlockModel(state);
                for (var rt : model.getRenderTypes(state, rand, net.neoforged.neoforge.client.model.data.ModelData.EMPTY)) {
                    dispatcher.getModelRenderer().renderModel(pose.last(),
                            buffers.getBuffer(net.neoforged.neoforge.client.RenderTypeHelper.getEntityRenderType(rt, false)),
                            state, model, 1f, 1f, 1f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT,
                            net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,
                            net.neoforged.neoforge.client.model.data.ModelData.EMPTY, rt);
                }
                pose.popPose();
            }
        }
        g.flush();
        pose.popPose();
        g.disableScissor();
        com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
    }
}
