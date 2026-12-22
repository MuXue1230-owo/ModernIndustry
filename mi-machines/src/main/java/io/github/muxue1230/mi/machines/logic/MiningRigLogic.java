package io.github.muxue1230.mi.machines.logic;

import com.mojang.authlib.GameProfile;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.control.ControlWritable;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.MachineStatus;
import io.github.muxue1230.mi.api.machine.MaintenanceTarget;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.machine.WearView;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
import io.github.muxue1230.mi.core.machine.WearState;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.world.GradedOreBlock;
import io.github.muxue1230.mi.material.MaterialCatalogue;
import io.github.muxue1230.mi.multiblock.world.StructureInstance;
import io.github.muxue1230.mi.multiblock.world.StructureWorlds;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * 固定式采掘机组 {@code mi:mining_rig}（设计规格 §3.2 / M3）：
 * <ul>
 *   <li>在以控制器为中心、水平半径 {@code ≤ radius}（默认 16）与纵深 {@code [ymin, ymax]} 的长方体范围内自顶向下逐层开采；</li>
 *   <li>{@code .mode = 0} 选择性采掘（只采 {@code #mi:mining_targets} = {@code #c:ores} + {@code mi:limestone}）；
 *       {@code .mode = 1} 全采（废石走副产物口，无副产物口则走主出料口）；</li>
 *   <li>每 tick 最多破坏 {@code clamp(segmentCount, 1, 4)} 格，按方块硬度扣电或机械轴能，按开采格数磨损截齿（走 M2 维护口）；</li>
 *   <li>遇流体源方块停机报 {@link ReasonCode#FLOODED}（{@code .flooded = 1}），抽干后自动恢复；</li>
 *   <li>遇方块实体 / 不可破坏方块跳过并计数 {@code .skipped}；假玩家破坏事件被领地取消时跳过并计数 {@code .denied}；</li>
 *   <li>范围内有区块未加载时停机报 {@link ReasonCode#CHUNK_UNLOADED}；{@code .ore_left} 增量维护不每 tick 全扫。</li>
 * </ul>
 */
public final class MiningRigLogic implements StructureLogic, ControlWritable, WearView.Provider, MaintenanceTarget {
    public static final ResourceLocation TYPE = MiConstants.id("mining_rig");
    public static final TagKey<Block> MINING_TARGETS = TagKey.create(Registries.BLOCK, MiConstants.id("mining_targets"));

    /** 测试可替换区块加载检查，默认使用 {@link ServerLevel#hasChunk(int, int)}。 */
    public static BiPredicate<ServerLevel, Long> chunkLoadedChecker =
            (level, chunkLong) -> level.hasChunk(ChunkPos.getX(chunkLong), ChunkPos.getZ(chunkLong));

    private static final int MAX_INSPECT_PER_TICK = 256;
    private static final int ORE_SCAN_PER_TICK = 4096;

    private final int maxRadius;
    private final long baseEnergy;
    private final List<WearPart> wear = new ArrayList<>();
    private final ProductionQuality quality = new ProductionQuality();
    private final MaintenanceSession maint = new MaintenanceSession();

    // 可配置范围（x0/x1/z0/z1 相对控制器，ymin/ymax 世界绝对 Y）
    private int x0 = -4;
    private int z0 = -4;
    private int x1 = 4;
    private int z1 = 4;
    private int ymin = Integer.MIN_VALUE;
    private int ymax = Integer.MIN_VALUE;
    private int mode; // 0 = selective, 1 = full

    // 扫描与开采运行态
    private boolean boundsInit;
    private long cursor;
    private int currentLayer;
    private int oreLeft;
    private boolean oreScanNeeded = true;
    private long oreScanCursor;
    private int oreScanAcc;
    private int lastGrade;
    private boolean flooded;
    private long floodPosLong = Long.MIN_VALUE;
    private long drySince = Long.MIN_VALUE;
    private long mined;
    private long skipped;
    private long denied;
    private @Nullable GameProfile fakeProfile;
    private final ItemStack simulatedTool = new ItemStack(Items.DIAMOND_PICKAXE);

    public MiningRigLogic(CompoundTag p) {
        maxRadius = p.contains("radius") ? Math.max(1, p.getInt("radius")) : 16;
        baseEnergy = p.contains("base_energy") ? Math.max(500, p.getLong("base_energy")) : 4000;
        for (Tag t : p.getList("wear", Tag.TAG_COMPOUND)) {
            wear.add(WearPart.parse((CompoundTag) t));
        }
    }

    @Override
    public int tickInterval() {
        return 1;
    }

    private void ensureBounds(StructureContext ctx) {
        ServerLevel level = ctx.level();
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight() - 1;
        if (!boundsInit) {
            if (ymin == Integer.MIN_VALUE) ymin = minY;
            if (ymax == Integer.MIN_VALUE) ymax = Math.max(minY, ctx.controllerPos().getY() - 1);
            boundsInit = true;
        }
        x0 = Math.clamp(x0, -maxRadius, maxRadius);
        x1 = Math.clamp(x1, -maxRadius, maxRadius);
        z0 = Math.clamp(z0, -maxRadius, maxRadius);
        z1 = Math.clamp(z1, -maxRadius, maxRadius);
        ymin = Math.clamp(ymin, minY, maxY);
        ymax = Math.clamp(ymax, minY, maxY);
    }

    private record Box(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        int dx() { return maxX - minX + 1; }
        int dy() { return maxY - minY + 1; }
        int dz() { return maxZ - minZ + 1; }
        long total() { return (long) dx() * dy() * dz(); }

        /** 自顶向下映射线性游标 idx -> 世界坐标。 */
        BlockPos at(long idx) {
            long slice = (long) dx() * dz();
            int yOff = (int) (idx / slice);
            long rem = idx % slice;
            int zOff = (int) (rem / dx());
            int xOff = (int) (rem % dx());
            return new BlockPos(minX + xOff, maxY - yOff, minZ + zOff);
        }
    }

    private Box box(StructureContext ctx) {
        ensureBounds(ctx);
        BlockPos c = ctx.controllerPos();
        int bx0 = c.getX() + Math.min(x0, x1);
        int bx1 = c.getX() + Math.max(x0, x1);
        int bz0 = c.getZ() + Math.min(z0, z1);
        int bz1 = c.getZ() + Math.max(z0, z1);
        int by0 = Math.min(ymin, ymax);
        int by1 = Math.max(ymin, ymax);
        return new Box(bx0, bx1, by0, by1, bz0, bz1);
    }

    private void resetScan() {
        cursor = 0;
        oreScanNeeded = true;
        oreScanCursor = 0;
        oreScanAcc = 0;
        flooded = false;
        floodPosLong = Long.MIN_VALUE;
    }

    /** Keep the actual loot roll and one slot per cut, even when a rich seam drops two pieces. */
    private @Nullable ProductionLot oreCut(ItemStack drop) {
        if (lastGrade == 0 || !ProductionQuality.enabled()) return null;
        var id = BuiltInRegistries.ITEM.getKey(drop.getItem());
        var sheet = MaterialCatalogue.lookup(id);
        if (!id.getNamespace().equals(MiConstants.MOD_ID) || sheet == null
                || sheet.family() != MaterialCatalogue.Family.MINERAL) return null;
        var lot = ProductionLot.begin(TYPE);
        if (lot != null) lot.ore(lastGrade, ProductionLot.wear(wear));
        return lot;
    }

    private GameProfile profile(StructureContext ctx) {
        if (fakeProfile == null) {
            UUID id = UUID.nameUUIDFromBytes(("mi:mining_rig:" + ctx.controllerPos().asLong()).getBytes(StandardCharsets.UTF_8));
            fakeProfile = new GameProfile(id, "[MI Mining Rig]");
        }
        return fakeProfile;
    }

    private static boolean chunksLoaded(ServerLevel level, Box b) {
        int cx0 = b.minX >> 4, cx1 = b.maxX >> 4;
        int cz0 = b.minZ >> 4, cz1 = b.maxZ >> 4;
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                if (!chunkLoadedChecker.test(level, ChunkPos.asLong(cx, cz))) return false;
            }
        }
        return true;
    }

    private static List<ItemPortBlockEntity> selectOutputPorts(PortSet ports, boolean isTarget) {
        if (!isTarget && !ports.itemByproduct.isEmpty()) return ports.itemByproduct;
        List<ItemPortBlockEntity> realOut = new ArrayList<>();
        for (ItemPortBlockEntity p : ports.itemOut) {
            if (p.getLevel() != null && p.getLevel().getBlockEntity(p.getBlockPos()) == p) realOut.add(p);
        }
        realOut.sort(java.util.Comparator.comparing(ItemPortBlockEntity::getBlockPos));
        if (realOut.size() >= 2) {
            return isTarget ? List.of(realOut.getFirst()) : realOut.subList(1, realOut.size());
        }
        return ports.itemOut;
    }

    private static boolean hasAnyFreeSlot(List<ItemPortBlockEntity> targets) {
        for (ItemPortBlockEntity p : targets) {
            for (int i = 0; i < p.getContainerSize(); i++) {
                if (p.getItem(i).isEmpty()) return true;
            }
        }
        return false;
    }

    @Override
    public void tick(StructureContext ctx, int dt) {
        if (!wear.isEmpty()) {
            maint.updateSpares(ctx, this);
            if (maint.tick(ctx, dt, this::completeMaintenance)) return;
        }
        for (WearPart w : wear) {
            if (w.state().isWornOut()) {
                ctx.fault(ReasonCode.WORN_OUT);
                ctx.setActive(false);
                return;
            }
        }

        ServerLevel level = ctx.level();
        Box b = box(ctx);
        if (!chunksLoaded(level, b)) {
            ctx.blocked(ReasonCode.CHUNK_UNLOADED);
            ctx.setActive(false);
            return;
        }

        // 增量维护 .ore_left：初次或范围变更时分帧扫描（小区域 1 tick 完成，大区域分帧不卡顿）
        long total = b.total();
        if (oreScanNeeded) {
            int steps = 0;
            while (oreScanCursor < total && steps < ORE_SCAN_PER_TICK) {
                BlockPos p = b.at(oreScanCursor++);
                if (oreScanCursor - 1 >= cursor && level.getBlockState(p).is(MINING_TARGETS)) oreScanAcc++;
                steps++;
            }
            if (oreScanCursor >= total) {
                oreLeft = oreScanAcc;
                oreScanNeeded = false;
                ctx.markDirty();
            } else {
                oreLeft = oreScanAcc;
            }
        }

        if (cursor >= total) {
            flooded = false;
            floodPosLong = Long.MIN_VALUE;
            ctx.idle();
            ctx.setActive(false);
            return;
        }

        updateFlood(ctx, b);
        if (flooded) {
            ctx.blocked(ReasonCode.FLOODED);
            ctx.setActive(false);
            return;
        }

        PortSet ports = PortSet.of(ctx);
        StructureInstance selfInst = StructureWorlds.get(level).structureAt(ctx.controllerPos());
        int maxBreaks = Math.clamp(ctx.segmentCount(), 1, 4);
        int breaks = 0;
        int inspected = 0;
        boolean dirty = false;

        while (cursor < total && breaks < maxBreaks && inspected < MAX_INSPECT_PER_TICK) {
            BlockPos pos = b.at(cursor);
            currentLayer = pos.getY();
            inspected++;

            // 绝不挖本采掘机组自己的结构方块
            if (selfInst != null && selfInst.members().containsKey(pos.asLong())) {
                cursor++;
                dirty = true;
                continue;
            }

            BlockState state = level.getBlockState(pos);
            if (state.getFluidState().isSource()) {
                flooded = true;
                floodPosLong = pos.asLong();
                drySince = Long.MIN_VALUE;
                ctx.blocked(ReasonCode.FLOODED);
                ctx.setActive(false);
                ctx.markDirty();
                return;
            }
            if (state.isAir() || !state.getFluidState().isEmpty()) {
                cursor++;
                dirty = true;
                continue;
            }

            boolean isTarget = state.is(MINING_TARGETS);
            float hardness = state.getDestroySpeed(level, pos);
            if (hardness < 0 || level.getBlockEntity(pos) != null) {
                skipped++;
                if (isTarget && !oreScanNeeded && oreLeft > 0) oreLeft--;
                cursor++;
                dirty = true;
                continue;
            }

            if (mode == 0 && !isTarget) {
                cursor++;
                dirty = true;
                continue;
            }

            List<ItemPortBlockEntity> outTargets = selectOutputPorts(ports, isTarget);
            if (outTargets.isEmpty() || !hasAnyFreeSlot(outTargets)) {
                ports.autoPush();
                ctx.blocked(ReasonCode.OUTPUT_FULL);
                ctx.setActive(false);
                if (dirty) ctx.markDirty();
                return;
            }

            long energyNeed = Math.max(1000L, Math.round(baseEnergy * Math.max(0.25f, hardness)));
            EnergyMedium medium = ports.storedEnergy(EnergyMedium.MECHANICAL) >= energyNeed ? EnergyMedium.MECHANICAL
                    : ports.storedEnergy(EnergyMedium.ELECTRIC) >= energyNeed ? EnergyMedium.ELECTRIC : null;
            if (medium == null) {
                ctx.blocked(ReasonCode.NO_ENERGY);
                ctx.setActive(false);
                if (dirty) ctx.markDirty();
                return;
            }

            MiPlatform.BreakResult res = MiPlatform.get().breakBlockAsMachine(level, pos, profile(ctx), simulatedTool);
            if (res.status() == MiPlatform.BreakStatus.DENIED) {
                denied++;
                if (isTarget && !oreScanNeeded && oreLeft > 0) oreLeft--;
                cursor++;
                dirty = true;
                continue;
            }
            if (res.status() == MiPlatform.BreakStatus.SKIPPED) {
                skipped++;
                if (isTarget && !oreScanNeeded && oreLeft > 0) oreLeft--;
                cursor++;
                dirty = true;
                continue;
            }

            ports.drawEnergy(medium, energyNeed);
            lastGrade = state.getBlock() instanceof GradedOreBlock ? state.getValue(GradedOreBlock.GRADE) : 0;
            for (ItemStack drop : res.drops()) {
                if (drop.isEmpty()) continue;
                var lot = oreCut(drop);
                ItemStack rem = quality.single(lot, drop);
                for (ItemPortBlockEntity p : outTargets) {
                    if (rem.isEmpty()) break;
                    rem = p.insertInternal(rem, false);
                }
                if (!rem.isEmpty()) {
                    Containers.dropItemStack(level, ctx.controllerPos().getX() + 0.5,
                            ctx.controllerPos().getY() + 1.0, ctx.controllerPos().getZ() + 0.5, rem);
                }
                quality.commit(lot);
            }

            mined++;
            if (isTarget && !oreScanNeeded && oreLeft > 0) oreLeft--;
            cursor++;
            breaks++;
            dirty = true;

            for (WearPart w : wear) w.state().applyNormal(1);
            boolean worn = false;
            for (WearPart w : wear) if (w.state().isWornOut()) worn = true;
            if (worn) {
                ports.autoPush();
                ctx.fault(ReasonCode.WORN_OUT);
                ctx.setActive(false);
                ctx.markDirty();
                return;
            }
        }

        ports.autoPush();
        if (cursor >= total) {
            ctx.idle();
            ctx.setActive(false);
        } else {
            ctx.running();
            ctx.setActive(true);
        }
        if (dirty) ctx.markDirty();
    }

    private void updateFlood(StructureContext ctx, Box b) {
        ServerLevel level = ctx.level();
        // 一次短暂的空格可能是水更新之间的间隙。复工后继续看守最近的涌水点，直到采区完成。
        if (floodPosLong != Long.MIN_VALUE) {
            BlockPos fp = BlockPos.of(floodPosLong);
            if (fp.getX() < b.minX || fp.getX() > b.maxX || fp.getY() < b.minY || fp.getY() > b.maxY
                    || fp.getZ() < b.minZ || fp.getZ() > b.maxZ) {
                floodPosLong = Long.MIN_VALUE;
                flooded = false;
            } else if (!level.getFluidState(fp).isEmpty()) {
                if (!flooded) ctx.markDirty();
                flooded = true;
                drySince = Long.MIN_VALUE;
            } else if (flooded) {
                if (drySince == Long.MIN_VALUE) drySince = ctx.gameTime();
                if (ctx.gameTime() - drySince >= 6) {
                    flooded = false;
                    ctx.markDirty();
                }
            }
        } else flooded = false;
    }

    @Override
    public void tickWhenStopped(StructureContext ctx, int dt) {
        if (floodPosLong != Long.MIN_VALUE && ctx.level().isLoaded(BlockPos.of(floodPosLong))) {
            updateFlood(ctx, box(ctx));
        }
        if (!wear.isEmpty()) {
            maint.updateSpares(ctx, this);
            maint.tick(ctx, dt, this::completeMaintenance);
        }
    }

    // ---------------- ControlWritable ----------------

    @Override
    public boolean writeControl(String field, double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return false;
        int iv = (int) Math.round(value);
        switch (field.toUpperCase(Locale.ROOT)) {
            case "X0" -> {
                int v = Math.clamp(iv, -maxRadius, maxRadius);
                if (v != x0) { x0 = v; resetScan(); }
                return true;
            }
            case "X1" -> {
                int v = Math.clamp(iv, -maxRadius, maxRadius);
                if (v != x1) { x1 = v; resetScan(); }
                return true;
            }
            case "Z0" -> {
                int v = Math.clamp(iv, -maxRadius, maxRadius);
                if (v != z0) { z0 = v; resetScan(); }
                return true;
            }
            case "Z1" -> {
                int v = Math.clamp(iv, -maxRadius, maxRadius);
                if (v != z1) { z1 = v; resetScan(); }
                return true;
            }
            case "YMIN" -> {
                if (iv != ymin) { ymin = iv; boundsInit = false; resetScan(); }
                return true;
            }
            case "YMAX" -> {
                if (iv != ymax) { ymax = iv; boundsInit = false; resetScan(); }
                return true;
            }
            case "MODE" -> {
                int v = iv == 0 ? 0 : 1;
                if (v != mode) { mode = v; resetScan(); }
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    // ---------------- MaintenanceTarget & WearView.Provider ----------------

    private void completeMaintenance(MaintenanceSession.Completed done) {
        for (WearPart w : wear) if (w.name().equalsIgnoreCase(done.part())) w.state().repair(done.lifeFactor());
    }

    private @Nullable WearPart findWear(String part) {
        for (WearPart w : wear) if (w.name().equalsIgnoreCase(part)) return w;
        return null;
    }

    @Override
    public List<String> maintenanceParts() {
        List<String> out = new ArrayList<>(wear.size());
        for (WearPart w : wear) out.add(w.name());
        return out;
    }

    @Override
    public boolean acceptsSpare(String part, ItemStack stack) {
        WearPart w = findWear(part);
        return w != null && w.accepts(stack);
    }

    @Override
    public int spareCount(StructureContext ctx, String part) {
        WearPart w = findWear(part);
        return w == null ? 0 : w.replaceCount();
    }

    @Override
    public @Nullable String canStartMaintenance(StructureContext ctx, String part) {
        WearPart w = findWear(part);
        if (w == null) return "unknown_part";
        if (maint.isSwapping()) return "swapping";
        if (!w.swap().hot() && ctx.status() == MachineStatus.RUNNING) return "running";
        return null;
    }

    @Override
    public int requestMaintenance(StructureContext ctx, String part, @Nullable ResourceLocation preferredItem) {
        WearPart w = findWear(part);
        if (w == null || canStartMaintenance(ctx, part) != null) {
            maint.markStatus(STATUS_REJECTED);
            return STATUS_REJECTED;
        }
        var port = MaintenanceSession.findPort(ctx);
        if (port == null) {
            maint.markStatus(STATUS_MISSING_SPARES);
            return STATUS_MISSING_SPARES;
        }
        Item pref = preferredItem == null ? null
                : BuiltInRegistries.ITEM.getOptional(preferredItem).filter(i -> i != Items.AIR).orElse(null);
        ItemStack taken = port.consumeSpares(w::accepts, w.replaceCount(), pref);
        if (taken.isEmpty()) {
            maint.markStatus(STATUS_MISSING_SPARES);
            return STATUS_MISSING_SPARES;
        }
        maint.start(ctx, w.name(), w.swap().seconds(), w.swap().hot(), w.lifeFor(taken), ItemStack.EMPTY, w.swap().scrapStack());
        maint.updateSpares(ctx, this);
        return STATUS_SWAPPING;
    }

    @Override
    public int maintenanceStatus() {
        return maint.status();
    }

    @Override
    public boolean useItem(StructureContext ctx, ItemStack stack, Player player) {
        for (WearPart w : wear) {
            double life = w.lifeFor(stack);
            if (life < 0 || w.state().damage() == 0) continue;
            String deny = canStartMaintenance(ctx, w.name());
            if (deny != null) {
                player.displayClientMessage(Component.translatable("mi.maint.denied." + deny), true);
                return true;
            }
            if (!player.getAbilities().instabuild) {
                if (stack.getCount() < w.replaceCount()) {
                    player.displayClientMessage(Component.translatable("mi.wear.need_items", w.replaceCount(), stack.getHoverName()), true);
                    return true;
                }
                stack.shrink(w.replaceCount());
            }
            maint.start(ctx, w.name(), w.swap().seconds(), w.swap().hot(), life, ItemStack.EMPTY, w.swap().scrapStack());
            player.displayClientMessage(Component.translatable("mi.wear.replaced", Component.translatable("mi.datapoint." + w.name())), true);
            return true;
        }
        return false;
    }

    @Override
    public List<WearState> wearParts() {
        List<WearState> out = new ArrayList<>(wear.size());
        for (WearPart w : wear) out.add(w.state());
        return out;
    }

    // ---------------- DataPoints & NBT ----------------

    public int x0() { return x0; }
    public int x1() { return x1; }
    public int z0() { return z0; }
    public int z1() { return z1; }
    public int ymin() { return ymin; }
    public int ymax() { return ymax; }
    public int mode() { return mode; }
    public int oreLeft() { return oreLeft; }
    public boolean flooded() { return flooded; }
    public long mined() { return mined; }
    public long skipped() { return skipped; }
    public long denied() { return denied; }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        long dx = Math.abs(x1 - x0) + 1L;
        long dz = Math.abs(z1 - z0) + 1L;
        long dy = boundsInit ? Math.abs(ymax - ymin) + 1L : 1L;
        long total = Math.max(1L, dx * dy * dz);
        sink.put("progress", Math.min(1.0, (double) cursor / total));
        sink.put("layer", currentLayer);
        sink.put("ore_left", oreLeft);
        sink.put("last_grade", lastGrade);
        sink.put("flooded", flooded ? 1 : 0);
        sink.put("mined", mined);
        quality.data(sink);
        sink.put("skipped", skipped);
        sink.put("denied", denied);
        sink.put("mode", mode);
        sink.put("x0", x0);
        sink.put("z0", z0);
        sink.put("x1", x1);
        sink.put("z1", z1);
        sink.put("ymin", boundsInit ? ymin : 0);
        sink.put("ymax", boundsInit ? ymax : 0);
        for (WearPart w : wear) w.state().writeDataPoints(sink);
        if (!wear.isEmpty()) maint.writeDataPoints(sink, maintenanceParts());
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        quality.save(tag);
        tag.putInt("x0", x0);
        tag.putInt("z0", z0);
        tag.putInt("x1", x1);
        tag.putInt("z1", z1);
        tag.putBoolean("bounds_init", boundsInit);
        if (boundsInit) {
            tag.putInt("ymin", ymin);
            tag.putInt("ymax", ymax);
        }
        tag.putInt("mode", mode);
        tag.putLong("cursor", cursor);
        tag.putInt("layer", currentLayer);
        tag.putInt("ore_left", oreLeft);
        tag.putBoolean("ore_scan_needed", oreScanNeeded);
        tag.putLong("ore_scan_cursor", oreScanCursor);
        tag.putInt("ore_scan_acc", oreScanAcc);
        tag.putInt("last_grade", lastGrade);
        tag.putBoolean("flooded", flooded);
        if (floodPosLong != Long.MIN_VALUE) tag.putLong("flood_pos", floodPosLong);
        tag.putLong("mined", mined);
        tag.putLong("skipped", skipped);
        tag.putLong("denied", denied);
        CompoundTag w = new CompoundTag();
        for (WearPart part : wear) part.state().save(w);
        tag.put("wear", w);
        maint.save(tag, registries);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        quality.load(tag);
        if (tag.contains("x0")) x0 = tag.getInt("x0");
        if (tag.contains("z0")) z0 = tag.getInt("z0");
        if (tag.contains("x1")) x1 = tag.getInt("x1");
        if (tag.contains("z1")) z1 = tag.getInt("z1");
        boundsInit = tag.getBoolean("bounds_init");
        if (boundsInit) {
            ymin = tag.getInt("ymin");
            ymax = tag.getInt("ymax");
        }
        mode = tag.getInt("mode");
        cursor = tag.getLong("cursor");
        currentLayer = tag.getInt("layer");
        oreLeft = tag.getInt("ore_left");
        oreScanNeeded = !tag.contains("ore_scan_needed") || tag.getBoolean("ore_scan_needed");
        oreScanCursor = tag.getLong("ore_scan_cursor");
        oreScanAcc = tag.getInt("ore_scan_acc");
        lastGrade = tag.getInt("last_grade");
        flooded = tag.getBoolean("flooded");
        drySince = Long.MIN_VALUE;
        floodPosLong = tag.contains("flood_pos") ? tag.getLong("flood_pos") : Long.MIN_VALUE;
        mined = tag.getLong("mined");
        skipped = tag.getLong("skipped");
        denied = tag.getLong("denied");
        CompoundTag w = tag.getCompound("wear");
        for (WearPart part : wear) part.state().load(w);
        maint.load(tag, registries);
    }

    @Override
    public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("x0", x0);
        tag.putInt("z0", z0);
        tag.putInt("x1", x1);
        tag.putInt("z1", z1);
        tag.putBoolean("bounds_init", boundsInit);
        if (boundsInit) {
            tag.putInt("ymin", ymin);
            tag.putInt("ymax", ymax);
        }
        tag.putInt("mode", mode);
    }

    @Override
    public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
        // 范围改变时和面板操作一样重置扫描游标，避免沿用旧矿区进度。
        for (String key : List.of("x0", "z0", "x1", "z1", "mode")) {
            if (tag.contains(key)) writeControl(key, tag.getInt(key));
        }
        if (tag.getBoolean("bounds_init") && tag.contains("ymin") && tag.contains("ymax")) {
            writeControl("YMIN", tag.getInt("ymin"));
            writeControl("YMAX", tag.getInt("ymax"));
            boundsInit = true;
        }
    }
}
