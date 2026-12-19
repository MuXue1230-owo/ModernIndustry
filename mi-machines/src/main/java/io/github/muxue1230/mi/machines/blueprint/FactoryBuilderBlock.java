package io.github.muxue1230.mi.machines.blueprint;

import io.github.muxue1230.mi.core.config.MiConfigurable;
import io.github.muxue1230.mi.core.gui.GuiDevice;
import io.github.muxue1230.mi.core.gui.GuiDevices;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.multiblock.blueprint.BlueprintPayload;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class FactoryBuilderBlock extends Block implements EntityBlock {
    public FactoryBuilderBlock(Properties props) { super(props); }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Builder(pos, state); }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (world, pos, s, be) -> {
            if (world instanceof ServerLevel server && be instanceof Builder builder) builder.tick(server);
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        return GuiDevices.tryOpen(level, pos, player) ? InteractionResult.CONSUME : InteractionResult.PASS;
    }

    /** No transferable inventory or operator identity. Load, pause and cancellation all end between paid blocks. */
    public static final class Builder extends BlockEntity implements GuiDevice {
        public static final int PREVIEW = 1, ROTATE = 2, MIRROR = 3, ASSEMBLE = 4, START = 5, PAUSE = 6,
                PAGE = 7, CLEAR = 8, PREFIX = 9;
        private static final int PAGE_SIZE = 4;
        private FactoryPlan plan;
        private Rotation rotation = Rotation.NONE;
        private boolean mirror;
        private boolean assemble;
        private String prefix = "";
        private int cursor, placed, programmed, pending;
        private String status = "empty";
        private BlockPos issue;
        private int page;
        private List<Material> materials = List.of();
        private FactoryStock.Parts parts = FactoryStock.Parts.NONE;
        private int kits, images;
        private ServerPlayer operator;
        private boolean placing;

        public record Material(Item item, int needed, int available) {
            public int missing() { return Math.max(0, needed - available); }
        }

        public Builder(BlockPos pos, BlockState state) {
            super(MiControl.FACTORY_BUILDER_ENTITY.get(), pos, state);
        }

        public boolean building() { return operator != null; }
        public int progress() { return cursor; }
        public String status() { return status; }
        public int placed() { return placed; }
        public int programmed() { return programmed; }
        public int pending() { return pending; }
        public List<Material> materials() { return materials; }

        private static String prefix(String label) {
            String clean = label.strip();
            return clean.substring(0, clean.offsetByCodePoints(0, Math.min(24, clean.codePointCount(0, clean.length()))));
        }

        private boolean authorized(ServerPlayer player) {
            return !isRemoved() && level instanceof ServerLevel sl && player.isAlive() && !player.isRemoved()
                    && FactoryPlan.accessible(sl, player, worldPosition) && sl.getBlockEntity(worldPosition) == this;
        }

        public boolean loadPlan(ServerPlayer player, FactoryPlan survey, String group) {
            if (building() || placing || !authorized(player)) return false;
            plan = survey;
            rotation = Rotation.NONE;
            mirror = assemble = false;
            prefix = prefix(group);
            cursor = placed = programmed = pending = page = 0;
            inspect(player);
            return true;
        }

        private BlockPos at(FactoryPlan.Cell cell) {
            return plan.at(worldPosition.south(), cell, rotation, mirror);
        }

        private void stop(String reason, @Nullable BlockPos where) {
            operator = null;
            status = reason;
            issue = where;
            setChanged();
        }

        /** Read-only material and placement pass. Existing matching blocks are never configured or charged. */
        private boolean inspect(ServerPlayer player) {
            ServerLevel world = player.serverLevel();
            FactoryStock box = FactoryStock.open(player, worldPosition.below());
            Map<Item, Integer> stock = box == null ? Map.of() : box.counts();
            Map<Item, Integer> need = new LinkedHashMap<>();
            var ghosts = new ArrayList<BlueprintPayload.Ghost>();
            BlockPos obstacle = null;
            int done = cursor;
            kits = images = 0;
            parts = box == null ? FactoryStock.Parts.NONE : box.parts();
            for (int i = cursor; i < plan.cells().size(); i++) {
                var cell = plan.cells().get(i);
                var target = at(cell);
                var wanted = cell.oriented(rotation, mirror);
                boolean canSee = FactoryPlan.accessible(world, player, target);
                if (canSee && FactoryPlan.matches(world.getBlockState(target), wanted)) {
                    done++;
                    continue;
                }
                boolean blocked = !canSee || !world.isEmptyBlock(target);
                if (blocked && obstacle == null) obstacle = target;
                need.merge(wanted.getBlock().asItem(), 1, Integer::sum);
                if (cell.needsImage()) images++;
                else if (cell.hasSource()) kits++;
                ghosts.add(new BlueprintPayload.Ghost(target, Block.getId(wanted), blocked,
                        BuiltInRegistries.BLOCK.getKey(wanted.getBlock()).toString()));
            }
            MiPlatform.get().sendToPlayer(player, new BlueprintPayload(worldPosition, -1, plan.cells().size(), done, ghosts));
            materials = need.entrySet().stream().map(e -> new Material(e.getKey(), e.getValue(), stock.getOrDefault(e.getKey(), 0)))
                    .sorted(java.util.Comparator.comparingInt(Material::missing).reversed()).toList();
            page = 0;
            if (obstacle != null) stop("blocked", obstacle);
            else if (need.isEmpty()) {
                if (cursor > 0) cursor = plan.cells().size();
                stop("done", null);
            } else if (box == null) stop("box", null);
            else if (materials.stream().anyMatch(m -> m.missing() != 0)) stop("missing", null);
            else stop("ready", null);
            return status.equals("ready");
        }

        @Override
        public boolean guiText(ServerPlayer player, int id, String text) {
            if (id != PREFIX || plan == null || !authorized(player) || building() || placing || cursor != 0) return false;
            prefix = prefix(text);
            setChanged();
            return true;
        }

        @Override
        public boolean guiButton(ServerPlayer player, int id) {
            if (plan == null || !authorized(player) || placing) return false;
            if (id == PAUSE && building()) {
                stop("paused", null);
                return true;
            }
            if (building()) return false;
            if (id == CLEAR) {
                plan = null;
                cursor = placed = programmed = pending = 0;
                materials = List.of();
                stop("empty", null);
                MiPlatform.get().sendToPlayer(player, BlueprintPayload.clear());
                return true;
            }
            if (id == PAGE) {
                page = (page + 1) % Math.max(1, Math.ceilDiv(materials.size(), PAGE_SIZE));
                return true;
            }
            if (id == START) {
                if (cursor >= plan.cells().size() || !inspect(player)) return false;
                operator = player;
                status = "building";
                setChanged();
                return true;
            }
            if (id != PREVIEW) {
                if (cursor != 0) return false;
                switch (id) {
                    case ROTATE -> rotation = rotation.getRotated(Rotation.CLOCKWISE_90);
                    case MIRROR -> mirror = !mirror;
                    case ASSEMBLE -> assemble = !assemble;
                    default -> { return false; }
                }
            }
            inspect(player);
            return true;
        }

        private void tick(ServerLevel world) {
            if (operator == null || plan == null || placing) return;
            if (!authorized(operator)) {
                stop("paused", null);
                return;
            }
            // Bound even a run of thousands of already-built cells.
            for (int checks = 0; checks < 32 && cursor < plan.cells().size(); checks++) {
                var cell = plan.cells().get(cursor);
                var pos = at(cell);
                var state = cell.oriented(rotation, mirror);
                if (!FactoryPlan.accessible(world, operator, pos)) {
                    stop("inaccessible", pos);
                    return;
                }
                if (FactoryPlan.matches(world.getBlockState(pos), state)) {
                    cursor++;
                    setChanged();
                    continue;
                }
                if (!world.isEmptyBlock(pos) || !world.isUnobstructed(state, pos, CollisionContext.empty())) {
                    stop("blocked", pos);
                    return;
                }
                var stock = FactoryStock.open(operator, worldPosition.below());
                if (stock == null) {
                    stop("box", null);
                    return;
                }
                placing = true;
                try (var payment = stock.take(s -> s.is(state.getBlock().asItem()))) {
                    if (payment == null) {
                        stop("missing", pos);
                        return;
                    }
                    var config = cell.configuration(rotation, mirror, prefix);
                    if (!MiPlatform.get().placeFactoryBlock(operator, pos, state)) {
                        stop("denied", pos);
                        return;
                    }
                    payment.commit();
                    cursor++;
                    placed++;
                    setChanged();
                    if (!world.isLoaded(pos) || !world.getBlockState(pos).is(state.getBlock())) {
                        stop("changed", pos);
                        return;
                    }
                    var be = world.getBlockEntity(pos);
                    if (!config.isEmpty()) {
                        if (!(be instanceof MiConfigurable cfg) || !BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType())
                                .toString().equals(config.getString("id"))) {
                            stop("invalid", pos);
                            return;
                        }
                        cfg.readConfig(config, world.registryAccess());
                        be.setChanged();
                    }
                    if (be instanceof PlcBlockEntity plc && (!plc.pendingProgram().isEmpty() || cell.needsImage())) {
                        plc.setRunning(false);
                        if (assemble && authorized(operator) && stock.commission(plc)) programmed++;
                        else pending++;
                    }
                } catch (RuntimeException ex) {
                    com.mojang.logging.LogUtils.getLogger().warn("Factory construction stopped at {}", pos, ex);
                    stop("invalid", pos);
                    return;
                } finally {
                    placing = false;
                }
                break;
            }
            if (cursor == plan.cells().size()) {
                MiPlatform.get().sendToPlayer(operator, BlueprintPayload.clear());
                stop("done", null);
                materials = List.of();
            }
        }

        private static Component tr(String key, Object... args) {
            return Component.translatable("mi.factory." + key, args);
        }

        @Override
        public void writeGui(GuiWriter out) {
            if (plan == null) {
                out.line(tr(status)).line(tr("setup")).line(tr("origin"));
                return;
            }
            out.reserveHeight(124);
            boolean complete = status.equals("done");
            boolean canEdit = cursor == 0 && !building();
            if (canEdit || !building() && !materials.isEmpty()) out.tab(tr("work"));
            out.line(FactoryBlueprintItem.description(plan));
            out.line(issue == null ? tr(status) : tr(status).copy().append(" " + issue.toShortString()));
            int progress = complete ? plan.cells().size() : cursor;
            out.bar(tr("progress"), (double) progress / plan.cells().size(), 0xff468e85,
                    Component.literal(progress + "/" + plan.cells().size()));
            if (building()) {
                out.line(tr("result", placed, programmed, pending));
                out.button(PAUSE, tr("pause"));
                return;
            }
            out.line(canEdit ? tr("origin") : tr("result", placed, programmed, pending));
            if (cursor < plan.cells().size()) {
                out.button(PREVIEW, tr("inspect"));
                if (!complete) out.button(START, tr(cursor == 0 ? "start" : "resume"));
            }
            out.button(CLEAR, tr("clear"));
            if (canEdit) {
                out.tab(tr("layout"));
                out.button(ROTATE, tr("rotate", rotation.ordinal() * 90));
                out.button(MIRROR, tr(mirror ? "mirrored" : "mirror"));
                out.button(ASSEMBLE, tr(assemble ? "kit" : "shell"));
                out.line(tr("confirm_prefix"));
                out.editor(PREFIX, prefix, false, tr("prefix"));
                if (assemble) out.line(tr("kit_hint"));
            }
            if (!materials.isEmpty()) {
                out.tab(tr("materials"));
                out.line(tr("have_need"));
                for (int i = page * PAGE_SIZE; i < Math.min(materials.size(), (page + 1) * PAGE_SIZE); i++) {
                    var row = materials.get(i);
                    var text = Component.literal(row.available + "/" + row.needed + "  ")
                            .append(Component.translatable(row.item.getDescriptionId()));
                    out.line(row.missing() == 0 ? text : text.withStyle(ChatFormatting.RED));
                }
                if (materials.size() > PAGE_SIZE)
                    out.button(PAGE, tr("page", page + 1, Math.ceilDiv(materials.size(), PAGE_SIZE)));
                if (assemble && kits > 0) {
                    out.line(tr("kits", kits));
                    out.line(Component.literal("CPU " + parts.cpu() + " · RAM " + parts.ram() + " · ROM " + parts.blank()));
                }
                if (images > 0) out.line(tr("images", images));
            }
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider reg) {
            super.saveAdditional(tag, reg);
            if (plan == null) return;
            tag.put(FactoryPlan.KEY, plan.save());
            tag.putInt("orientation", rotation.ordinal());
            tag.putBoolean("mirror", mirror);
            tag.putBoolean("assemble", assemble);
            tag.putString("prefix", prefix);
            tag.putInt("cursor", cursor);
            tag.putInt("placed", placed);
            tag.putInt("programmed", programmed);
            tag.putInt("pending", pending);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider reg) {
            super.loadAdditional(tag, reg);
            operator = null;
            plan = null;
            materials = List.of();
            parts = FactoryStock.Parts.NONE;
            kits = images = 0;
            cursor = placed = programmed = pending = page = 0;
            status = "empty";
            issue = null;
            if (!tag.contains(FactoryPlan.KEY)) return;
            try {
                plan = FactoryPlan.load(tag.getCompound(FactoryPlan.KEY));
                rotation = Rotation.values()[Math.clamp(tag.getInt("orientation"), 0, 3)];
                mirror = tag.getBoolean("mirror");
                assemble = tag.getBoolean("assemble");
                prefix = prefix(tag.getString("prefix"));
                cursor = Math.clamp(tag.getInt("cursor"), 0, plan.cells().size());
                placed = Math.clamp(tag.getInt("placed"), 0, cursor);
                programmed = Math.clamp(tag.getInt("programmed"), 0, placed);
                pending = Math.clamp(tag.getInt("pending"), 0, placed - programmed);
                status = cursor == plan.cells().size() ? "done" : "paused";
            } catch (FactoryPlan.Invalid invalid) {
                status = "invalid";
            }
        }
    }
}
