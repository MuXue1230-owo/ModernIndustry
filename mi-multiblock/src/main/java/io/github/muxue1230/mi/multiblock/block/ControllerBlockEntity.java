package io.github.muxue1230.mi.multiblock.block;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.capability.CapabilitySet;
import io.github.muxue1230.mi.api.machine.MachineStatus;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.DropSink;
import io.github.muxue1230.mi.api.multiblock.PortInfo;
import io.github.muxue1230.mi.api.multiblock.PortRole;
import io.github.muxue1230.mi.api.multiblock.PortType;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
import io.github.muxue1230.mi.api.multiblock.StructureState;
import io.github.muxue1230.mi.api.multiblock.SuspendReason;
import io.github.muxue1230.mi.core.machine.MachineStateMachine;
import io.github.muxue1230.mi.multiblock.MiMultiblock;
import io.github.muxue1230.mi.multiblock.StructureApiImpl;
import io.github.muxue1230.mi.multiblock.StructureRegistry;
import io.github.muxue1230.mi.multiblock.Transform;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinition;
import io.github.muxue1230.mi.multiblock.match.MatchError;
import io.github.muxue1230.mi.multiblock.match.MatchResult;
import io.github.muxue1230.mi.multiblock.match.StructureMatcher;
import io.github.muxue1230.mi.multiblock.world.StructureInstance;
import io.github.muxue1230.mi.multiblock.world.StructureWorld;
import io.github.muxue1230.mi.multiblock.world.StructureWorlds;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 控制器方块实体：结构数据的唯一可信来源（多方块框架 8.1）。保存结构 ID、变换、段数、生命周期状态、
 * 机器状态和业务逻辑状态；成员位置不保存，由定义 + 变换 + 段数重新算出。
 */
public class ControllerBlockEntity extends BlockEntity implements io.github.muxue1230.mi.api.control.DataLabeled, io.github.muxue1230.mi.core.config.MiConfigurable {
    private @Nullable ResourceLocation definitionId;
    private StructureState state = StructureState.UNFORMED;
    private boolean mirror;
    private int[] segmentCounts = new int[0];
    private int instanceId;
    private int definitionHash;
    private @Nullable StructureLogic logic;
    private @Nullable CompoundTag pendingLogicTag;
    private @Nullable CompoundTag pendingConfigTag;

    /**
     * 设施自带的少量存储等附加数据（由上层模块提供，例如 mi-machines 的设施内部存储）：
     * 跟随控制器保存，控制器被破坏时把内容掉在原地。
     */
    public interface Attachment {
        void save(CompoundTag tag, HolderLookup.Provider registries);

        void load(CompoundTag tag, HolderLookup.Provider registries);

        /** 控制器被破坏：内容物掉落。 */
        void drop(Level level, BlockPos pos);
    }

    /** 上层模块注册的附加数据工厂；为空时控制器没有附加数据。 */
    public static java.util.function.@Nullable Function<ControllerBlockEntity, Attachment> attachmentFactory;
    private @Nullable Attachment attachment;
    private @Nullable CompoundTag pendingAttachmentTag;

    /** 附加数据（懒创建）；没有注册工厂时为 null。 */
    public @Nullable Attachment attachment() {
        if (attachment == null && attachmentFactory != null && level != null) {
            attachment = attachmentFactory.apply(this);
            if (attachment != null && pendingAttachmentTag != null) {
                attachment.load(pendingAttachmentTag, level.registryAccess());
                pendingAttachmentTag = null;
            }
        }
        return attachment;
    }

    /** 控制器方块被移除（不是换状态）：附加数据的内容物掉落。 */
    public void dropAttachment() {
        Attachment a = attachment();
        if (a != null && level != null) a.drop(level, worldPosition);
    }
    private final MachineStateMachine machine = new MachineStateMachine();
    private List<MatchError> lastErrors = List.of();
    private @Nullable StructureInstance instance;
    private final Context context = new Context();

    private String label = "";

    public ControllerBlockEntity(BlockPos pos, BlockState blockState) {
        super(MiMultiblock.CONTROLLER_BLOCK_ENTITY.get(), pos, blockState);
        machine.setListener((o, n, r) -> setChanged());
    }

    public StructureState state() {
        return state;
    }

    public MachineStateMachine machine() {
        return machine;
    }

    /** 当前（或上次成型时）的段数。 */
    public int[] segmentCounts() {
        return segmentCounts.clone();
    }

    public @Nullable ResourceLocation definitionId() {
        return definitionId;
    }

    public @Nullable StructureInstance instance() {
        return instance;
    }

    public @Nullable StructureLogic logic() {
        return logic;
    }

    /**
     * 玩家手持物品右键控制器：已成型时交给逻辑处理（更换磨损部件之类）。
     * @return 逻辑是否用掉了这次交互
     */
    public boolean useItem(net.minecraft.world.entity.player.Player player, net.minecraft.world.item.ItemStack stack) {
        if (stack.is(net.minecraft.world.item.Items.NAME_TAG) && stack.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME)) {
            setLabel(stack.getHoverName().getString());
            player.displayClientMessage(Component.translatable("mi.data.labeled", label), true);
            return true;
        }
        if (state != StructureState.FORMED || logic == null) return false;
        boolean used = logic.useItem(context, stack, player);
        if (used) setChanged();
        return used;
    }

    /** 数据网络里的名字：命名牌改过就用它，否则用结构名（例如 small_boiler）。 */
    /** 玩家用命名牌等起过名字。 */
    public boolean hasCustomLabel() {
        return !label.isEmpty();
    }

    @Override
    public String label() {
        if (!label.isEmpty()) return label;
        return definitionId != null ? definitionId.getPath() : "machine";
    }

    @Override
    public void setLabel(String label) {
        this.label = label == null ? "" : label.trim();
        setChanged();
    }

    public List<MatchError> lastErrors() {
        return lastErrors;
    }

    public StructureContext context() {
        return context;
    }

    public Direction facing() {
        return getBlockState().getValue(HorizontalDirectionalBlock.FACING);
    }

    public int tickInterval() {
        return logic == null ? 20 : logic.tickInterval();
    }

    private @Nullable StructureWorld world() {
        return level instanceof ServerLevel sl ? StructureWorlds.get(sl) : null;
    }

    // ---------------- 成型 ----------------

    /**
     * 尝试成型（放置时、扳手右击时）。已成型的结构再次用扳手成型时，会按当前方块重新匹配
     * （模块化结构就是这样加段的），工艺进度与库存保留。
     *
     * @param explicit 玩家主动用扳手触发：失败时报告错误
     * @return 是否成型
     */
    public boolean tryForm(@Nullable Player player, boolean explicit) {
        StructureWorld world = world();
        if (world == null) return false;
        List<StructureDefinition> candidates = new ArrayList<>(StructureRegistry.INSTANCE.forController(getBlockState().getBlock()));
        if (definitionId != null) candidates.sort(Comparator.comparing(d -> !d.id().equals(definitionId)));
        if (candidates.isEmpty()) {
            if (player != null && explicit) {
                player.displayClientMessage(Component.translatable("mi.multiblock.no_definition").withStyle(ChatFormatting.RED), false);
            }
            return false;
        }
        MatchResult best = null;
        for (StructureDefinition def : candidates) {
            MatchResult r = StructureMatcher.tryForm(level, worldPosition, facing(), def, world.index(), instanceId);
            if (r.success()) {
                form(world, r);
                if (player != null) {
                    player.displayClientMessage(Component.translatable("mi.multiblock.formed",
                            Component.translatable(structureNameKey(def.id()))).withStyle(ChatFormatting.GREEN), true);
                }
                return true;
            }
            if (best == null || r.errorCount() < best.errorCount()) best = r;
        }
        lastErrors = best.errors();
        if (player != null && explicit) reportErrors(player, best);
        watchSurroundings(world, candidates);
        return false;
    }

    /** 按现在世界里的方块匹配一次（不成型、不改任何状态）：能成型且 pos 是成员时为 true。扳手点结构里的一格时用。 */
    public boolean wouldInclude(BlockPos pos) {
        StructureWorld world = world();
        if (world == null) return false;
        for (StructureDefinition def : StructureRegistry.INSTANCE.forController(getBlockState().getBlock())) {
            MatchResult r = StructureMatcher.tryForm(level, worldPosition, facing(), def, world.index(), instanceId);
            if (r.success() && r.members().containsKey(pos.asLong())) return true;
        }
        return false;
    }

    /** 没成型：监听周围方块，玩家补齐结构后自动成型。 */
    private void watchSurroundings(StructureWorld world, List<StructureDefinition> candidates) {
        int r = 0;
        for (StructureDefinition d : candidates) r = Math.max(r, d.reach());
        if (r > 0) world.watch(worldPosition, r);
    }

    private void watchIfUnformed() {
        StructureWorld world = world();
        if (world == null || (state != StructureState.UNFORMED && state != StructureState.INVALIDATED)) return;
        watchSurroundings(world, StructureRegistry.INSTANCE.forController(getBlockState().getBlock()));
    }

    private void form(StructureWorld world, MatchResult r) {
        StructureDefinition def = r.definition();
        boolean sameDefinition = def.id().equals(definitionId);
        if (instance != null) world.unregister(instance);
        if (instanceId == 0) instanceId = world.index().allocateId();
        definitionId = def.id();
        definitionHash = def.hash();
        mirror = r.transform().mirror();
        segmentCounts = r.segmentCounts().clone();
        if (!sameDefinition) {
            logic = null;
            pendingLogicTag = null;
        }
        // An invalidated structure can reload without an active instance. Keep its saved work on repair.
        ensureLogic(def);
        world.unwatch(worldPosition);
        world.index().setMembers(instanceId, r.members().keySet());
        instance = new StructureInstance(instanceId, this, r, level.getGameTime());
        state = StructureState.FORMED;
        lastErrors = List.of();
        machine.clearFault(level.getGameTime());
        world.register(instance);
        world.visual(instance, true, false);
        logic.onFormed(context);
        applyPendingConfig();
        StructureApiImpl.INSTANCE.fireFormed((ServerLevel) level, worldPosition, def.id());
        io.github.muxue1230.mi.core.advancement.MiTriggers.structureFormed((ServerLevel) level, worldPosition, def.id());
        level.playSound(null, worldPosition, io.github.muxue1230.mi.core.registry.MiSounds.STRUCTURE_FORMED.get(),
                net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 1f);
        setChanged();
    }

    /** 局部复验或完整重验失败：注销索引、冻结库存与业务状态（不掉落），等玩家修复后重新成型。 */
    public void invalidate(StructureWorld world, StructureInstance inst, List<MatchError> errors) {
        if (instance != inst) return;
        world.visual(inst, false, false);
        world.unregister(inst);
        world.index().removeStructure(inst.id());
        state = StructureState.INVALIDATED;
        lastErrors = List.copyOf(errors);
        watchIfUnformed();
        if (logic != null) logic.onSuspended(context, SuspendReason.STRUCTURE_BROKEN);
        instance = null;
        StructureApiImpl.INSTANCE.fireInvalidated((ServerLevel) level, worldPosition, inst.definition().id());
        setChanged();
    }

    /** 控制器被破坏：库存按规则交给 DropSink（物品掉落，流体留在世界），结构拆除。 */
    public void dismantle() {
        StructureWorld world = world();
        if (world == null || state == StructureState.UNFORMED) return;
        ResourceLocation id = definitionId;
        List<BlockPos> footprint = new ArrayList<>();
        if (instance != null) {
            for (long p : instance.members().keySet()) footprint.add(BlockPos.of(p));
        }
        if (logic != null && level instanceof ServerLevel sl) {
            logic.onDismantled(context, new WorldDropSink(sl, world, worldPosition, footprint));
        }
        if (instance != null) {
            world.visual(instance, false, false);
            world.unregister(instance);
        }
        if (instanceId != 0) world.index().removeStructure(instanceId);
        instance = null;
        state = StructureState.UNFORMED;
        if (id != null && level instanceof ServerLevel sl) StructureApiImpl.INSTANCE.fireDismantled(sl, worldPosition, id);
    }

    // ---------------- 存档恢复与区块 ----------------

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (level instanceof ServerLevel sl && (state.holdsIndex() || state == StructureState.ORPHANED)) {
            // 区块正在加载，世界还不可访问：放到本 tick 末尾激活
            StructureWorlds.get(sl).queueActivation(this);
        } else if (level instanceof ServerLevel sl && state == StructureState.UNFORMED) {
            StructureWorlds.get(sl).defer(this::watchIfUnformed);
        }
    }

    /** 从存档恢复：以控制器为准修正索引，进入 SUSPENDED，等成员区块全部加载后恢复并做延迟一致性校验。 */
    public void activateFromSave(StructureWorld world) {
        if (instance != null || !state.holdsIndex() || definitionId == null) return;
        StructureDefinition def = StructureRegistry.INSTANCE.get(definitionId).orElse(null);
        if (def == null) {
            state = StructureState.ORPHANED;
            if (instanceId != 0) world.index().removeStructure(instanceId);
            setChanged();
            return;
        }
        if (instanceId == 0) instanceId = world.index().allocateId();
        ensureLogic(def);
        StructureInstance inst = new StructureInstance(instanceId, this, def, new Transform(facing(), mirror), segmentCounts, level.getGameTime());
        world.index().setMembers(instanceId, inst.members().keySet());
        instance = inst;
        world.register(inst);
        state = StructureState.SUSPENDED;
        inst.setSuspended(true);
        if (inst.allChunksLoaded()) resume(world, inst);
    }

    public void suspendForChunks(StructureWorld world, StructureInstance inst) {
        if (instance != inst || state != StructureState.FORMED) return;
        state = StructureState.SUSPENDED;
        inst.setSuspended(true);
        if (logic != null) logic.onSuspended(context, SuspendReason.CHUNK_UNLOADED);
        setChanged();
    }

    public void resume(StructureWorld world, StructureInstance inst) {
        if (instance != inst || state != StructureState.SUSPENDED) return;
        state = StructureState.FORMED;
        inst.setSuspended(false);
        inst.setNeedsFullCheck(true);
        // 挂起（区块未加载）的时间不能算作运行时间，否则恢复后第一次调度会补算最多 MAX_DT 的产量
        inst.restartClock(level.getGameTime());
        if (logic != null) {
            logic.onFormed(context);
            applyPendingConfig();
        }
        setChanged();
    }

    public void onDefinitionsReloaded(StructureWorld world, StructureInstance inst) {
        StructureDefinition def = StructureRegistry.INSTANCE.get(inst.definition().id()).orElse(null);
        if (def == null) {
            world.visual(inst, false, false);
            world.unregister(inst);
            world.index().removeStructure(inst.id());
            instance = null;
            state = StructureState.ORPHANED;
            setChanged();
            return;
        }
        if (def.hash() != definitionHash) {
            inst.setDefinition(def);
            inst.setNeedsFullCheck(true);
        }
    }

    public void onVerified(StructureDefinition def) {
        if (definitionHash != def.hash()) {
            definitionHash = def.hash();
            setChanged();
        }
        if (instance != null) {
            StructureWorld world = world();
            if (world != null) world.visual(instance, true, instance.active());
        }
    }

    private void ensureLogic(StructureDefinition def) {
        if (logic == null) {
            logic = StructureApiImpl.INSTANCE.createLogic(def);
            if (pendingLogicTag != null && level != null) logic.load(pendingLogicTag, level.registryAccess());
            pendingLogicTag = null;
        }
    }

    @Override
    public void setRemoved() {
        if (level instanceof ServerLevel sl) {
            StructureWorld w = StructureWorlds.getIfPresent(sl);
            if (w != null) w.unwatch(worldPosition);
        }
        // 方块被破坏时 onRemove 已经拆除；这里处理控制器区块卸载：只移出运行时，索引保留在存档中
        if (instance != null && level instanceof ServerLevel sl) {
            StructureWorld world = StructureWorlds.getIfPresent(sl);
            if (world != null) world.unregister(instance);
            instance = null;
        }
        super.setRemoved();
    }

    // ---------------- 运行 ----------------

    public void tickLogic(StructureInstance inst, int dt) {
        if (logic == null || instance != inst) return;
        if (machine.status() == MachineStatus.OFF || machine.status() == MachineStatus.FAULT) {
            logic.tickWhenStopped(context, dt);
            return;
        }
        logic.tick(context, dt);
    }

    // ---------------- 玩家反馈 ----------------

    /** 打开设施界面（由设施模块设置）；为空时右键只在聊天栏报状态。 */
    public static java.util.function.@Nullable BiConsumer<net.minecraft.server.level.ServerPlayer, ControllerBlockEntity> menuOpener;

    public void reportStatus(Player player) {
        Component name = definitionId != null ? Component.translatable(structureNameKey(definitionId))
                : Component.translatable("mi.multiblock.unknown");
        player.displayClientMessage(Component.translatable("mi.multiblock.status", name,
                Component.translatable("mi.structure_state." + state.getSerializedName()),
                Component.translatable("mi.machine_status." + machine.status().getSerializedName()),
                Component.translatable(machine.reason().translationKey())), false);
        if (logic != null && state == StructureState.FORMED) {
            List<Component> lines = new ArrayList<>();
            logic.writeDataPoints(new io.github.muxue1230.mi.api.machine.DataPointSink() {
                private void add(String name, String value) {
                    lines.add(Component.translatable("mi.datapoint." + name).append("：" + value).withStyle(ChatFormatting.GRAY));
                }
                @Override public void put(String name, long value) { add(name, Long.toString(value)); }
                @Override public void put(String name, double value) { add(name, String.format(java.util.Locale.ROOT, "%.2f", value)); }
                @Override public void put(String name, boolean value) { add(name, Boolean.toString(value)); }
                @Override public void put(String name, String value) { if (!value.isEmpty()) add(name, value); }
            });
            lines.forEach(l -> player.displayClientMessage(l, false));
        }
        if (!lastErrors.isEmpty() && state != StructureState.FORMED) {
            for (int i = 0; i < Math.min(5, lastErrors.size()); i++) {
                player.displayClientMessage(lastErrors.get(i).describe().copy().withStyle(ChatFormatting.GRAY), false);
            }
        }
    }

    private void reportErrors(Player player, MatchResult r) {
        player.displayClientMessage(Component.translatable("mi.multiblock.form_failed",
                Component.translatable(structureNameKey(r.definition().id())), r.errorCount()).withStyle(ChatFormatting.RED), false);
        for (int i = 0; i < Math.min(5, r.errors().size()); i++) {
            player.displayClientMessage(r.errors().get(i).describe().copy().withStyle(ChatFormatting.GRAY), false);
        }
    }

    public static String structureNameKey(ResourceLocation id) {
        return "mi.structure." + id.getNamespace() + "." + id.getPath().replace('/', '.');
    }

    // ---------------- 存档 ----------------

    /** 控制器存档在 {@link io.github.muxue1230.mi.core.data.DataMigrations} 里的数据类别。 */
    public static final String MIGRATION_KIND = "controller";

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt(MiConstants.DATA_VERSION_KEY, MiConstants.DATA_VERSION);
        tag.putString("state", state.getSerializedName());
        if (definitionId != null) tag.putString("structure", definitionId.toString());
        tag.putBoolean("mirror", mirror);
        tag.putIntArray("segments", segmentCounts);
        tag.putInt("instance_id", instanceId);
        if (!label.isEmpty()) tag.putString("label", label);
        tag.putInt("definition_hash", definitionHash);
        tag.put("machine", machine.save());
        if (logic != null) {
            CompoundTag lt = new CompoundTag();
            logic.save(lt, registries);
            tag.put("logic", lt);
        } else if (pendingLogicTag != null) {
            tag.put("logic", pendingLogicTag);
        }
        if (attachment != null) {
            CompoundTag at = new CompoundTag();
            attachment.save(at, registries);
            tag.put("attachment", at);
        } else if (pendingAttachmentTag != null) {
            tag.put("attachment", pendingAttachmentTag);
        }
        if (pendingConfigTag != null && !pendingConfigTag.isEmpty()) {
            tag.put("pending_config", pendingConfigTag.copy());
        }
    }

    @Override
    public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
        if (!label.isEmpty()) tag.putString("label", label);
        StructureLogic exporter = logic;
        if (exporter == null && pendingConfigTag != null) {
            // 未成型的暂存数据可能来自外部模板。重新经过对应逻辑白名单，不能原样转发任意 NBT。
            var candidates = StructureRegistry.INSTANCE.forController(getBlockState().getBlock());
            var def = candidates.size() == 1 ? candidates.getFirst()
                    : candidates.stream().filter(d -> d.id().equals(definitionId)).findFirst().orElse(null);
            if (def == null) return;
            exporter = StructureApiImpl.INSTANCE.createLogic(def);
            exporter.readConfig(pendingConfigTag, registries);
        }
        if (exporter != null) {
            CompoundTag cfg = new CompoundTag();
            exporter.writeConfig(cfg, registries);
            if (!cfg.isEmpty()) tag.put("logic_cfg", cfg);
        }
    }

    private void applyPendingConfig() {
        if (pendingConfigTag == null || logic == null || level == null) return;
        logic.readConfig(pendingConfigTag, level.registryAccess());
        pendingConfigTag = null;
        setChanged();
    }

    @Override
    public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("label")) label = tag.getString("label").trim();
        if (tag.contains("logic_cfg", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            CompoundTag cfg = tag.getCompound("logic_cfg");
            if (logic != null) {
                logic.readConfig(cfg, registries);
                pendingConfigTag = null;
            } else {
                pendingConfigTag = cfg.copy();
            }
        }
        setChanged();
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.getBoolean(io.github.muxue1230.mi.core.config.MiConfigurable.CONFIG_ONLY_KEY)) {
            readConfig(tag, registries);
            return;
        }
        // 数据版本迁移链（DataMigrations，kind = "controller"）：旧存档先迁到当前版本再读
        io.github.muxue1230.mi.core.data.DataMigrations.migrate(MIGRATION_KIND, tag);
        StructureState loaded = StructureState.CODEC.byName(tag.getString("state"));
        state = loaded != null ? loaded : StructureState.UNFORMED;
        if (state == StructureState.FORMING) state = StructureState.UNFORMED;
        definitionId = tag.contains("structure") ? ResourceLocation.tryParse(tag.getString("structure")) : null;
        mirror = tag.getBoolean("mirror");
        label = tag.getString("label");
        segmentCounts = tag.getIntArray("segments");
        instanceId = tag.getInt("instance_id");
        definitionHash = tag.getInt("definition_hash");
        machine.load(tag.getCompound("machine"));
        if (tag.contains("logic")) {
            if (logic != null) logic.load(tag.getCompound("logic"), registries);
            else pendingLogicTag = tag.getCompound("logic");
        }
        if (tag.contains("attachment")) {
            if (attachment != null) attachment.load(tag.getCompound("attachment"), registries);
            else pendingAttachmentTag = tag.getCompound("attachment");
        }
        pendingConfigTag = tag.contains("pending_config", net.minecraft.nbt.Tag.TAG_COMPOUND)
                ? tag.getCompound("pending_config").copy() : null;
    }

    // ---------------- StructureContext ----------------

    private final class Context implements StructureContext {
        @Override public ServerLevel level() { return (ServerLevel) level; }

        @Override
        public int memberCount(net.minecraft.world.level.block.Block block) {
            if (instance == null || level == null) return 0;
            int n = 0;
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            for (long p : instance.members().keySet()) {
                if (level.getBlockState(m.set(p)).is(block)) n++;
            }
            return n;
        }
        @Override public BlockPos controllerPos() { return worldPosition; }
        @Override public ResourceLocation structureId() { return definitionId; }

        @Override
        public int segmentCount() {
            int n = 0;
            for (int c : segmentCounts) n += c;
            return n;
        }

        @Override
        public CapabilitySet capabilities() {
            return instance != null ? instance.capabilities() : CapabilitySet.EMPTY;
        }

        @Override
        public CompoundTag parameters() {
            return instance != null ? instance.definition().parameters() : new CompoundTag();
        }

        @Override
        public List<PortInfo> ports() {
            return instance != null ? instance.ports() : List.of();
        }

        @Override
        public List<PortInfo> ports(PortType type, PortRole role) {
            List<PortInfo> out = new ArrayList<>();
            for (PortInfo p : ports()) if (p.type().equals(type) && p.role() == role) out.add(p);
            return out;
        }

        @Override public long gameTime() { return level.getGameTime(); }
        @Override public MachineStatus status() { return machine.status(); }
        @Override public ReasonCode reason() { return machine.reason(); }

        @Override
        public void running() {
            machine.running(gameTime());
            if (instance != null) instance.setIdle(false);
        }

        @Override
        public void idle() {
            machine.idle(gameTime());
            if (instance != null) instance.setIdle(true);
        }

        @Override
        public void blocked(ReasonCode reason) {
            machine.blocked(reason, gameTime());
        }

        @Override
        public void fault(ReasonCode reason) {
            machine.fault(reason, gameTime());
        }

        @Override
        public void clearFault() {
            machine.clearFault(gameTime());
            if (instance != null) instance.setIdle(false);
        }

        @Override
        public void turnOff(ReasonCode reason) {
            machine.turnOff(reason, gameTime());
            setActive(false);
            if (instance != null) instance.setIdle(false);
        }

        @Override
        public void turnOn() {
            if (machine.status() == MachineStatus.OFF) {
                machine.turnOn(gameTime());
                if (instance != null) instance.setIdle(false);
            }
        }

        @Override
        public void setActive(boolean active) {
            if (instance == null || instance.active() == active) return;
            StructureWorld world = world();
            if (world != null) world.visual(instance, true, active);
        }

        @Override
        public void markDirty() {
            setChanged();
        }
    }

    /** 拆除时的库存去向：物品立即掉落；流体在本 tick 末尾放进结构占地范围内的空气格。 */
    private record WorldDropSink(ServerLevel level, StructureWorld world, BlockPos controller, List<BlockPos> footprint)
            implements DropSink {
        @Override
        public void item(ItemStack stack) {
            Containers.dropItemStack(level, controller.getX() + 0.5, controller.getY() + 0.5, controller.getZ() + 0.5, stack);
        }

        @Override
        public void itemQueued(ItemStack stack) {
            world.queueDrop(controller, stack);
        }

        @Override
        public void fluid(Fluid fluid, long amount, int temperature) {
            if (fluid != Fluids.EMPTY) FluidSpills.fire(level, controller, fluid, amount);
            long blocks = amount / 1000; // 不足一格的余量损失，避免复制
            if (blocks <= 0 || fluid == Fluids.EMPTY) return;
            List<BlockPos> spots = new ArrayList<>(footprint);
            spots.sort(Comparator.comparingInt(BlockPos::getY));
            world.defer(() -> {
                long left = blocks;
                BlockState block = (fluid instanceof FlowingFluid ff ? ff.getSource(false) : fluid.defaultFluidState()).createLegacyBlock();
                for (BlockPos p : spots) {
                    if (left <= 0) break;
                    if (level.isLoaded(p) && level.getBlockState(p).isAir()) {
                        level.setBlock(p, block, net.minecraft.world.level.block.Block.UPDATE_ALL);
                        left--;
                    }
                }
            });
        }
    }
}
