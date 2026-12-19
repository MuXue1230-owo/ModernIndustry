package io.github.muxue1230.mi.machines.blueprint;

import io.github.muxue1230.mi.core.config.MiConfigurable;
import io.github.muxue1230.mi.core.nbt.LongTextNbt;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.world.GradedOreBlock;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.List;

/** A survey contains local geometry and configuration only. No link back to its source world. */
public record FactoryPlan(int width, int height, int depth, List<Cell> cells) {
    public static final int MAX_EDGE = 64, MAX_VOLUME = 32768, MAX_BLOCKS = 2048, MAX_BYTES = 1_048_576;
    static final String KEY = "mi_factory_plan";

    public static final class Invalid extends IllegalArgumentException {
        public final String reason;
        public final BlockPos pos;

        Invalid(String reason, BlockPos pos) {
            super(reason + (pos == null ? "" : " " + pos.toShortString()));
            this.reason = reason;
            this.pos = pos;
        }
    }

    public FactoryPlan {
        bounds(width, height, depth);
        if (cells.isEmpty() || cells.size() > MAX_BLOCKS) throw new Invalid("count", null);
        cells = List.copyOf(cells);
        int previous = -1;
        for (Cell cell : cells) {
            if (cell.index <= previous || cell.index >= width * height * depth) throw new Invalid("invalid", null);
            previous = cell.index;
        }
    }

    public record Cell(int index, BlockState state, CompoundTag settings) {
        public Cell {
            state = clean(state);
            settings = settings.copy();
            if (!settings.isEmpty() && (!settings.getBoolean(MiConfigurable.CONFIG_ONLY_KEY)
                    || !settings.contains("id", Tag.TAG_STRING))) throw new Invalid("invalid", null);
        }

        @Override public CompoundTag settings() { return settings.copy(); }

        boolean hasSource() { return LongTextNbt.contains(settings, "program"); }
        boolean needsImage() { return settings.contains("required_rom"); }

        public BlockState oriented(Rotation rotation, boolean mirror) {
            BlockState result = state;
            for (var prop : List.of(BlockStateProperties.FACING, BlockStateProperties.HORIZONTAL_FACING)) {
                if (result.hasProperty(prop)) {
                    result = result.setValue(prop, orient(result.getValue(prop), rotation, mirror));
                }
            }
            for (var prop : List.of(BlockStateProperties.AXIS, BlockStateProperties.HORIZONTAL_AXIS)) {
                if (!result.hasProperty(prop)) continue;
                var forward = Direction.fromAxisAndDirection(result.getValue(prop), Direction.AxisDirection.POSITIVE);
                result = result.setValue(prop, rotation.rotate(forward).getAxis());
            }
            return result;
        }

        public CompoundTag configuration(Rotation rotation, boolean mirror, String prefix) {
            var result = settings.copy();
            var face = Direction.byName(result.getString("drain_face"));
            if (face != null) result.putString("drain_face", orient(face, rotation, mirror).getName());
            // The default destination of a declared binding is its alias, even when no override was saved.
            if (!prefix.isEmpty() && LongTextNbt.contains(result, "program")) {
                var labels = result.getCompound("bindings");
                for (var spec : ProgramText.parse(LongTextNbt.read(result, "program")).binds()) {
                    if (!labels.contains(spec.alias())) labels.putString(spec.alias(), spec.alias());
                }
                if (!labels.isEmpty()) result.put("bindings", labels);
            }
            return MiConfigurable.withLabelPrefix(result, prefix);
        }

        private static Direction orient(Direction dir, Rotation rotation, boolean mirror) {
            return rotation.rotate(mirror ? Mirror.FRONT_BACK.mirror(dir) : dir);
        }
    }

    private static void bounds(int x, int y, int z) {
        if (x <= 0 || x > MAX_EDGE || y <= 0 || y > MAX_EDGE || z <= 0 || z > MAX_EDGE
                || x * y * z > MAX_VOLUME) throw new Invalid("size", null);
    }

    /** All eight orientations start at the north-west bottom corner; no negative offset can reach the builder. */
    public BlockPos at(BlockPos anchor, Cell cell, Rotation rotation, boolean mirror) {
        int x = cell.index % width, z = cell.index / width % depth, y = cell.index / width / depth;
        if (mirror) x = width - x - 1;
        return switch (rotation) {
            case NONE -> anchor.offset(x, y, z);
            case CLOCKWISE_90 -> anchor.offset(depth - 1 - z, y, x);
            case CLOCKWISE_180 -> anchor.offset(width - 1 - x, y, depth - 1 - z);
            case COUNTERCLOCKWISE_90 -> anchor.offset(z, y, width - 1 - x);
        };
    }

    public static boolean accessible(ServerLevel level, ServerPlayer player, BlockPos pos) {
        return !player.isSpectator() && player.mayBuild() && player.serverLevel() == level
                && !level.isOutsideBuildHeight(pos) && level.isLoaded(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.mayInteract(player, pos);
    }

    public static FactoryPlan survey(ServerLevel level, ServerPlayer player, BlockPos first, BlockPos last) {
        BlockPos min = new BlockPos(Math.min(first.getX(), last.getX()), Math.min(first.getY(), last.getY()),
                Math.min(first.getZ(), last.getZ()));
        int w = Math.abs(last.getX() - first.getX()) + 1, h = Math.abs(last.getY() - first.getY()) + 1,
                d = Math.abs(last.getZ() - first.getZ()) + 1;
        bounds(w, h, d);
        var result = new ArrayList<Cell>();
        int bytes = 0;
        for (int i = 0; i < w * h * d; i++) {
            var pos = min.offset(i % w, i / w / d, i / w % d);
            if (!accessible(level, player, pos)) throw new Invalid("inaccessible", pos);
            var state = level.getBlockState(pos);
            if (state.isAir()) continue;
            if (!supported(state)) throw new Invalid("unsupported", pos);
            if (result.size() >= MAX_BLOCKS) throw new Invalid("count", pos);
            var cfg = MiConfigurable.exportSafe(level.getBlockEntity(pos), level.registryAccess());
            bytes += cfg.sizeInBytes();
            if (bytes > MAX_BYTES) throw new Invalid("large", pos);
            result.add(new Cell(i, state, cfg));
        }
        return new FactoryPlan(w, h, d, result);
    }

    private static boolean supported(BlockState state) {
        Block block = state.getBlock();
        if (!(block.asItem() instanceof BlockItem item) || item.getBlock() != block
                || !state.getFluidState().isEmpty() || state.getDestroySpeed(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,
                BlockPos.ZERO) < 0) return false;
        return switch (BuiltInRegistries.BLOCK.getKey(block).getNamespace()) {
            case "mi" -> !(block instanceof FactoryBuilderBlock || block instanceof GradedOreBlock)
                    && block != MiPower.CREATIVE_GENERATOR.get();
            case "minecraft" -> block.getClass() == Block.class || block == Blocks.GLASS || block == Blocks.BARREL
                    || block == Blocks.CHEST || block == Blocks.CRAFTING_TABLE;
            default -> false;
        };
    }

    /** Whitelist geometry. Runtime block properties (lit, active, formed, powered, grade, corrosion) are reset. */
    private static BlockState clean(BlockState from) {
        if (!supported(from)) throw new Invalid("unsupported", null);
        BlockState out = from.getBlock().defaultBlockState();
        for (var prop : List.of(BlockStateProperties.FACING, BlockStateProperties.HORIZONTAL_FACING)) {
            if (from.hasProperty(prop)) out = out.setValue(prop, from.getValue(prop));
        }
        for (var prop : List.of(BlockStateProperties.AXIS, BlockStateProperties.HORIZONTAL_AXIS)) {
            if (from.hasProperty(prop)) out = out.setValue(prop, from.getValue(prop));
        }
        return out;
    }

    public static boolean matches(BlockState installed, BlockState wanted) {
        return installed.is(wanted.getBlock()) && supported(installed) && clean(installed) == wanted;
    }

    public CompoundTag save() {
        var root = new CompoundTag();
        root.putInt("version", 1);
        root.putInt("width", width);
        root.putInt("height", height);
        root.putInt("depth", depth);
        ListTag data = new ListTag();
        for (var cell : cells) {
            var e = new CompoundTag();
            e.putInt("i", cell.index);
            e.putString("block", BuiltInRegistries.BLOCK.getKey(cell.state.getBlock()).toString());
            for (var prop : cell.state.getProperties()) {
                if (prop.getName().equals("facing") || prop.getName().equals("axis"))
                    e.putString(prop.getName(), cell.state.getValue(prop).toString());
            }
            if (!cell.settings.isEmpty()) e.put("settings", cell.settings.copy());
            data.add(e);
        }
        root.put("cells", data);
        if (root.sizeInBytes() > MAX_BYTES) throw new Invalid("large", null);
        return root;
    }

    public static FactoryPlan load(CompoundTag root) {
        if (root.getInt("version") != 1 || root.sizeInBytes() > MAX_BYTES) throw new Invalid("invalid", null);
        int w = root.getInt("width"), h = root.getInt("height"), d = root.getInt("depth");
        bounds(w, h, d);
        var list = root.getList("cells", Tag.TAG_COMPOUND);
        if (list.isEmpty() || list.size() > MAX_BLOCKS) throw new Invalid("count", null);
        var cells = new ArrayList<Cell>(list.size());
        for (var raw : list) {
            var tag = (CompoundTag) raw;
            var key = ResourceLocation.tryParse(tag.getString("block"));
            if (key == null || !tag.contains("i", Tag.TAG_INT)) throw new Invalid("invalid", null);
            Block block = BuiltInRegistries.BLOCK.getOptional(key).orElseThrow(() -> new Invalid("invalid", null));
            BlockState state = block.defaultBlockState();
            for (String name : List.of("facing", "axis")) {
                var property = block.getStateDefinition().getProperty(name);
                if (property != null) state = decode(state, property, tag.getString(name));
            }
            cells.add(new Cell(tag.getInt("i"), state, tag.getCompound("settings")));
        }
        return new FactoryPlan(w, h, d, cells);
    }

    private static <T extends Comparable<T>> BlockState decode(BlockState state,
            net.minecraft.world.level.block.state.properties.Property<T> property, String value) {
        T parsed = property.getValue(value).orElseThrow(() -> new Invalid("invalid", null));
        return state.setValue(property, parsed);
    }
}
