package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.multiblock.StructureState;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.multiblock.StructureRegistry;
import io.github.muxue1230.mi.multiblock.Transform;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.multiblock.block.MiBlockStateProperties;
import io.github.muxue1230.mi.multiblock.definition.BlockMatcher;
import io.github.muxue1230.mi.multiblock.definition.Cell;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinition;
import net.minecraft.core.BlockPos;
import io.github.muxue1230.mi.multiblock.world.StructureInstance;
import io.github.muxue1230.mi.multiblock.world.StructureWorlds;
import io.github.muxue1230.mi.multiblock.world.StructureWorld;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 多方块框架的游戏内测试（多方块框架 11.1：MB-04 旋转成型、MB-05 拆除失效与修复、MB-06 /setblock 等改动被捕获、
 * MB-07 同标签替换保持成型、MB-08 两个结构争用同一方块、MB-03 模块化段数）。
 * 运行：gradlew :mi-neoforge:runGameTestServer
 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MultiblockGameTests {
    private static final String TEMPLATE = "empty_9x9";

    private MultiblockGameTests() {}

    /** 按结构定义在世界里搭出结构（控制器在 controller，朝 facing），返回控制器方块实体。 */
    static ControllerBlockEntity build(GameTestHelper helper, String structure, BlockPos controllerRel, Direction facing, int[] segments) {
        return build(helper, MiConstants.id(structure), controllerRel, facing, segments);
    }

    static ControllerBlockEntity build(GameTestHelper helper, net.minecraft.resources.ResourceLocation structure, BlockPos controllerRel, Direction facing, int[] segments) {
        StructureDefinition def = StructureRegistry.INSTANCE.get(structure)
                .orElseThrow(() -> new IllegalStateException("缺少结构定义 " + structure));
        ServerLevel level = helper.getLevel();
        keepTicking(helper);
        BlockPos controller = helper.absolutePos(controllerRel);
        Transform t = new Transform(facing, false);
        for (Cell c : def.layout(segments)) {
            BlockPos p = t.apply(controller, c.x(), c.y(), c.z());
            level.setBlock(p, stateFor(c.matcher(), facing), 3);
        }
        if (!(level.getBlockEntity(controller) instanceof ControllerBlockEntity be)) {
            throw new IllegalStateException("控制器没有方块实体");
        }
        return be;
    }

    /**
     * 让测试区域所在的区块一直 tick。游戏测试摆在很远的随机坐标上，相邻测试共用区块，
     * 一个测试结束时框架会取消它那几个区块的强制加载，旁边还在跑的测试就落进不 tick 的区块：
     * 设施的调度照常跑，可创造模式发电机、水泵这些靠方块实体 tick 的设备停了，测试间歇报缺电。
     * 所以登记下来，每个 tick 把被取消的重新强制加载。
     */
    static void keepTicking(GameTestHelper helper) {
        if (FIXTURES.putIfAbsent(helper.absolutePos(BlockPos.ZERO), helper.getBounds()) != null) return;
        ServerLevel level = helper.getLevel();
        BlockPos a = helper.absolutePos(new BlockPos(-4, 0, -4)), b = helper.absolutePos(new BlockPos(12, 0, 12));
        int x0 = Math.min(a.getX(), b.getX()) >> 4, x1 = Math.max(a.getX(), b.getX()) >> 4;
        int z0 = Math.min(a.getZ(), b.getZ()) >> 4, z1 = Math.max(a.getZ(), b.getZ()) >> 4;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            if (KEEP_FORCED.add(net.minecraft.world.level.ChunkPos.asLong(x, z))) level.setChunkForced(x, z, true);
        }
        if (!keepHooked) {
            keepHooked = true;
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.LevelTickEvent.Pre.class, e -> {
                if (!(e.getLevel() instanceof ServerLevel sl) || sl.dimension() != net.minecraft.world.level.Level.OVERWORLD) return;
                var forced = sl.getForcedChunks();
                for (long k : KEEP_FORCED) {
                    if (!forced.contains(k)) sl.setChunkForced(net.minecraft.world.level.ChunkPos.getX(k), net.minecraft.world.level.ChunkPos.getZ(k), true);
                }
                watchdog(sl);
            });
        }
    }

    // The test server leaves structures in place. Stop their PLCs on completion so a passing test
    // cannot alter the load or the inputs of a slower test still sharing this level.
    private static final java.util.Map<BlockPos, net.minecraft.world.phys.AABB> FIXTURES = new java.util.HashMap<>();
    private static final java.util.Set<BlockPos> RUNNING = new java.util.HashSet<>();

    private static void stopFixture(ServerLevel level, net.minecraft.world.phys.AABB box) {
        for (int x = (int) Math.floor(box.minX) >> 4; x <= (int) Math.floor(box.maxX) >> 4; x++) {
            for (int z = (int) Math.floor(box.minZ) >> 4; z <= (int) Math.floor(box.maxZ) >> 4; z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (var be : chunk.getBlockEntities().values()) {
                    if (be instanceof io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity plc
                            && box.contains(plc.getBlockPos().getCenter())) plc.setRunning(false);
                }
            }
        }
    }

    @net.minecraft.gametest.framework.AfterBatch(batch = "defaultBatch")
    public static void releaseFixtures(ServerLevel level) {
        FIXTURES.values().forEach(box -> stopFixture(level, box));
        FIXTURES.clear();
        KEEP_FORCED.clear();
    }

    @net.minecraft.gametest.framework.AfterBatch(batch = "plc_profiles")
    public static void releaseProfileFixtures(ServerLevel level) {
        releaseFixtures(level);
    }

    private static long watchdogTicks;
    private static int watchdogReports;

    // The headless runner has no public accessor for active tests, including tests still waiting
    // for chunks (their vanilla timeout only starts after every chunk reaches entity ticking).
    private static final java.util.Collection<?> TESTS = tests();

    private static java.util.Collection<?> tests() {
        try {
            var ticker = net.minecraft.gametest.framework.GameTestTicker.SINGLETON;
            var field = ticker.getClass().getDeclaredField("testInfos");
            field.setAccessible(true);
            return (java.util.Collection<?>) field.get(ticker);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot inspect game tests", failure);
        }
    }

    private static void watchdog(ServerLevel level) {
        boolean checkChunks = ++watchdogTicks % 100 == 0;
        RUNNING.clear();
        for (var entry : TESTS) {
            if (!(entry instanceof net.minecraft.gametest.framework.GameTestInfo info)
                    || info.getLevel() != level || info.isDone() || info.getStructureBlockPos() == null) continue;
            RUNNING.add(info.getStructureBlockPos());
            if (!checkChunks || info.hasStarted()) continue;
            var box = net.minecraft.gametest.framework.StructureUtils.getStructureBoundingBox(info.getStructureBlockEntity());
            box.intersectingChunks().forEach(chunk -> {
                if (level.isPositionEntityTicking(chunk.getWorldPosition())) return;
                if (watchdogReports++ < 10) {
                    System.out.println("[MI gametest] Waiting for " + info.getTestName() + " in " + chunk);
                }
                if (level.getForcedChunks().contains(chunk.toLong())) {
                    level.getChunkSource().addRegionTicket(net.minecraft.server.level.TicketType.FORCED, chunk, 2, chunk);
                } else level.setChunkForced(chunk.x, chunk.z, true);
                KEEP_FORCED.add(chunk.toLong());
            });
        }
        FIXTURES.entrySet().removeIf(entry -> {
            if (RUNNING.contains(entry.getKey())) return false;
            stopFixture(level, entry.getValue());
            return true;
        });
    }

    /** 这个区块是否被测试自己常驻着（不是被被测的方块常驻）。 */
    static boolean keptByTests(ChunkPos pos) {
        return KEEP_FORCED.contains(pos.toLong());
    }

    private static final java.util.Set<Long> KEEP_FORCED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static volatile boolean keepHooked;

    /** 搭建用的方块：端口位置先放「否则」的方块，端口由各测试自己放。 */
    static BlockState stateFor(BlockMatcher m, Direction facing) {
        return switch (m) {
            case BlockMatcher.Controller ctrl -> ctrl.block().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, facing);
            case BlockMatcher.BlockIs b -> b.block().defaultBlockState();
            case BlockMatcher.TagIs tag -> MiBlocks.MACHINE_CASING.get().defaultBlockState();
            case BlockMatcher.Air air -> Blocks.AIR.defaultBlockState();
            case BlockMatcher.Port port -> stateFor(port.orElse(), facing);
            case BlockMatcher.Slot slot -> Blocks.AIR.defaultBlockState(); // 模块由各测试自己装
            case BlockMatcher.AnyOf any when any.options().isEmpty() -> Blocks.AIR.defaultBlockState();
            case BlockMatcher.AnyOf any -> stateFor(any.options().getFirst(), facing);
            default -> throw new IllegalStateException("测试搭建器不支持匹配器 " + m);
        };
    }

    static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) helper.fail(message);
    }

    @GameTest(template = TEMPLATE)
    public static void chamberFormsBreaksAndRepairs(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 2);
        ControllerBlockEntity be = build(helper, "prototype_chamber", ctrl, Direction.NORTH, new int[0]);
        check(helper, be.tryForm(null, true), "原型舱应当成型：" + be.lastErrors());
        check(helper, be.state() == StructureState.FORMED, "状态应为 FORMED");
        // 外壳的 formed 外观属性已设置；控制器正后方一格的外壳（z+1 处为空气，取 z+2）
        BlockPos casing = helper.absolutePos(ctrl.offset(0, 0, 2));
        check(helper, helper.getLevel().getBlockState(casing).getValue(MiBlockStateProperties.FORMED), "成员外壳应为 formed=true");

        // MB-07：换成同标签的另一种外壳，结构保持成型
        helper.getLevel().setBlock(casing, MiBlocks.STEEL_FRAME.get().defaultBlockState(), 3);
        helper.runAfterDelay(2, () -> {
            check(helper, be.state() == StructureState.FORMED, "同标签替换后应保持成型，实际 " + be.state());
            // MB-05/06：拆掉一块外壳（setBlock 直接改动，不经过玩家破坏事件）
            helper.getLevel().setBlock(casing, Blocks.STONE.defaultBlockState(), 3);
            helper.runAfterDelay(2, () -> {
                check(helper, be.state() == StructureState.INVALIDATED, "拆除成员后应失效，实际 " + be.state());
                helper.getLevel().setBlock(casing, MiBlocks.MACHINE_CASING.get().defaultBlockState(), 3);
                check(helper, be.tryForm(null, true), "修复后应能重新成型：" + be.lastErrors());
                check(helper, be.state() == StructureState.FORMED, "修复后应为 FORMED");
                helper.succeed();
            });
        });
    }

    @GameTest(template = TEMPLATE)
    public static void chamberFormsInAllFacings(GameTestHelper helper) {
        Direction[] facings = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        // 四个结构放在模板的四个角落，互不重叠
        BlockPos[] positions = {new BlockPos(2, 1, 1), new BlockPos(3, 1, 6), new BlockPos(6, 1, 7), new BlockPos(5, 1, 2)};
        for (int i = 0; i < 4; i++) {
            ControllerBlockEntity be = build(helper, "prototype_chamber", positions[i], facings[i], new int[0]);
            check(helper, be.tryForm(null, true), "朝向 " + facings[i] + " 应能成型：" + be.lastErrors());
        }
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void modularLineCountsSegments(GameTestHelper helper) {
        ControllerBlockEntity be = build(helper, "prototype_line", new BlockPos(4, 2, 1), Direction.NORTH, new int[]{3});
        check(helper, be.tryForm(null, true), "原型产线应当成型：" + be.lastErrors());
        check(helper, be.context().segmentCount() == 3, "段数应为 3，实际 " + be.context().segmentCount());
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void overlappingStructuresConflict(GameTestHelper helper) {
        // 两个原型舱共用一排外壳：后成型的应失败（MB-08）
        ControllerBlockEntity first = build(helper, "prototype_chamber", new BlockPos(2, 1, 2), Direction.NORTH, new int[0]);
        check(helper, first.tryForm(null, true), "第一个结构应成型");
        ControllerBlockEntity second = build(helper, "prototype_chamber", new BlockPos(4, 1, 2), Direction.NORTH, new int[0]);
        // 第二个结构的搭建覆盖了第一个结构的一列外壳（相同方块），第一个仍应保持成型
        check(helper, !second.tryForm(null, true), "第二个结构与第一个共用方块，不应成型");
        helper.runAfterDelay(2, () -> {
            check(helper, first.state() == StructureState.FORMED, "第一个结构应保持成型，实际 " + first.state());
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void breakingControllerDismantles(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 2);
        ControllerBlockEntity be = build(helper, "prototype_chamber", ctrl, Direction.NORTH, new int[0]);
        check(helper, be.tryForm(null, true), "应当成型");
        helper.getLevel().destroyBlock(helper.absolutePos(ctrl), false);
        BlockPos casing = helper.absolutePos(ctrl.offset(1, 0, 0));
        helper.runAfterDelay(2, () -> {
            check(helper, !helper.getLevel().getBlockState(casing).getValue(MiBlockStateProperties.FORMED), "拆除后外壳应恢复 formed=false");
            helper.succeed();
        });
    }

    /** 先放控制器、后补其他方块：最后一块放下后自动成型，不用扳手也不用重放控制器。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void controllerFirstThenBlocksAutoForms(GameTestHelper helper) {
        StructureDefinition def = StructureRegistry.INSTANCE.get(MiConstants.id("brick_furnace")).orElseThrow();
        ServerLevel level = helper.getLevel();
        BlockPos controller = helper.absolutePos(new BlockPos(2, 2, 2));
        Direction facing = Direction.NORTH;
        Transform t = new Transform(facing, false);
        java.util.List<Cell> rest = new java.util.ArrayList<>();
        for (Cell c : def.layout(def.defaultSegmentCounts())) {
            if (c.matcher() instanceof BlockMatcher.Controller) level.setBlock(t.apply(controller, c.x(), c.y(), c.z()), stateFor(c.matcher(), facing), 3);
            else rest.add(c);
        }
        ControllerBlockEntity be = (ControllerBlockEntity) level.getBlockEntity(controller);
        check(helper, !be.tryForm(null, false), "只有控制器时不应成型");
        int[] ports = {0};
        for (Cell c : rest) {
            BlockState st = stateFor(c.matcher(), facing);
            if (c.matcher() instanceof BlockMatcher.Port && ports[0] < 2) {
                st = (ports[0]++ == 0 ? io.github.muxue1230.mi.logistics.MiLogistics.ITEM_INPUT_PORT : io.github.muxue1230.mi.logistics.MiLogistics.ITEM_OUTPUT_PORT)
                        .get().defaultBlockState();
            }
            level.setBlock(t.apply(controller, c.x(), c.y(), c.z()), st, 3);
        }
        helper.succeedWhen(() -> check(helper, be.state() == StructureState.FORMED, "补齐方块后应自动成型，实际 " + be.state() + " " + be.lastErrors()));
    }

    /**
     * 路线 #5：跨区块结构的挂起与恢复。
     * 1) 成员区块卸载 → 挂起；漏掉区块加载事件时，低频巡检也要把它恢复。
     * 2) 恢复后调度时钟从恢复时刻起算，不补算挂起期间的产量。
     * 3) 控制器所在区块卸载再加载（方块实体存档往返）→ 以同一实例 ID 恢复成型。
     */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void crossChunkSuspendResumeAndReload(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // 尽量让结构跨区块边界：控制器落在区块的第 15 或第 0 列
        int ctrlX = 4;
        for (int x = 1; x <= 7; x++) {
            int m = Math.floorMod(helper.absolutePos(new BlockPos(x, 1, 2)).getX(), 16);
            if (m == 15 || m == 0) {
                ctrlX = x;
                break;
            }
        }
        BlockPos ctrl = new BlockPos(ctrlX, 1, 2);
        BlockPos abs = helper.absolutePos(ctrl);
        ControllerBlockEntity be = build(helper, "prototype_chamber", ctrl, Direction.NORTH, new int[0]);
        check(helper, be.tryForm(null, true), "应当成型：" + be.lastErrors());
        StructureWorld world = StructureWorlds.get(level);
        StructureInstance inst = be.instance();
        int id = inst.id();
        long ctrlChunk = new ChunkPos(abs).toLong();
        long member = inst.memberChunks().longStream().filter(c -> c != ctrlChunk).findFirst().orElse(ctrlChunk);

        world.onChunkUnload(new ChunkPos(member));
        check(helper, be.state() == StructureState.SUSPENDED && inst.suspended(), "成员区块卸载后应挂起");

        helper.startSequence()
                // 不发区块加载事件：靠巡检恢复
                .thenWaitUntil(() -> {
                    if (be.state() != StructureState.FORMED) throw new GameTestAssertException("巡检应在区块就绪后恢复结构");
                })
                .thenExecuteAfter(3, () -> {
                    world.onChunkUnload(new ChunkPos(member));
                    be.resume(world, inst);
                    check(helper, inst.lastTick() == level.getGameTime(), "恢复时调度时钟应重置为当前时刻，实际 " + inst.lastTick());
                })
                // 控制器方块实体存档往返（模拟控制器区块卸载再加载）
                .thenExecute(() -> {
                    CompoundTag tag = be.saveWithFullMetadata(level.registryAccess());
                    BlockState st = level.getBlockState(abs);
                    level.removeBlockEntity(abs);
                    check(helper, world.live(id) == null, "控制器卸载后实例应移出运行时");
                    BlockEntity loaded = BlockEntity.loadStatic(abs, st, tag, level.registryAccess());
                    check(helper, loaded != null, "控制器应能从存档恢复");
                    level.setBlockEntity(loaded);
                })
                .thenWaitUntil(() -> {
                    if (!(level.getBlockEntity(abs) instanceof ControllerBlockEntity nb) || nb.state() != StructureState.FORMED)
                        throw new GameTestAssertException("重新加载的控制器应恢复成型");
                    if (nb.instance() == null || nb.instance().id() != id)
                        throw new GameTestAssertException("应沿用存档里的实例 ID " + id);
                })
                .thenSucceed();
    }

    // ---------------- 扳手与右键：走玩家真实的右键流程（ServerPlayerGameMode.useItemOn，含 RightClickBlock 事件）----------------

    /** 让模拟玩家拿着 stack 右键 pos 的上表面，和客户端发来的右键包走同一条路。 */
    static net.minecraft.world.InteractionResult rightClick(net.minecraft.server.level.ServerPlayer player, BlockPos pos, net.minecraft.world.item.ItemStack stack) {
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos), Direction.UP, pos, false);
        return player.gameMode.useItemOn(player, player.serverLevel(), stack, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
    }

    /**
     * 测试用玩家：NeoForge 的 FakePlayer 也走 ServerPlayerGameMode 的完整右键流程（含 RightClickBlock 事件），
     * 又不会进玩家列表（模拟玩家进了列表后 Jade 等模组会给它发包而报错）。
     */
    static net.minecraft.server.level.ServerPlayer testPlayer(GameTestHelper helper) {
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(helper.getLevel(),
                new com.mojang.authlib.GameProfile(java.util.UUID.fromString("6d692d74-6573-742d-7772-656e63680000"), "[MI wrench test]"));
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.setShiftKeyDown(false);
        return player;
    }

    static net.minecraft.world.item.ItemStack wrench() {
        return new net.minecraft.world.item.ItemStack(io.github.muxue1230.mi.multiblock.MiMultiblock.WRENCH.get());
    }

    /**
     * 扳手右键结构里任意一格都能成型（以前右键控制器先打开了界面，扳手根本轮不到）；
     * 没成型时空手右键控制器不开界面，成型后照常打开；Jade 用的成员查询能从任意一格查到设施。
     */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void wrenchFormsFromAnyMemberByRealClick(GameTestHelper helper) {
        BlockPos ctrlRel = new BlockPos(4, 1, 2);
        ControllerBlockEntity be = build(helper, "prototype_chamber", ctrlRel, Direction.NORTH, new int[0]);
        ServerLevel level = helper.getLevel();
        BlockPos controller = helper.absolutePos(ctrlRel);
        BlockPos missing = helper.absolutePos(ctrlRel.offset(0, 0, 2));
        BlockPos casing = helper.absolutePos(ctrlRel.offset(1, 0, 0));
        level.setBlock(missing, Blocks.AIR.defaultBlockState(), 3);
        var player = testPlayer(helper);
        var originalOpener = ControllerBlockEntity.menuOpener;
        java.util.List<ControllerBlockEntity> opened = new java.util.ArrayList<>();
        // 等控制器登记监听、自动成型试过一次（缺一格，失败）
        helper.runAfterDelay(3, () -> {
            try {
                ControllerBlockEntity.menuOpener = (pl, c) -> opened.add(c);
                check(helper, be.state() != StructureState.FORMED, "缺一格时不应成型，实际 " + be.state());
                // 没成型：空手右键控制器不开界面
                rightClick(player, controller, net.minecraft.world.item.ItemStack.EMPTY);
                check(helper, opened.isEmpty(), "没成型时右键控制器不应打开界面");
                // 缺一格时扳手右键外壳：报错、不成型，也不开界面
                var r0 = rightClick(player, casing, wrench());
                check(helper, r0.consumesAction(), "扳手右键未成型结构的外壳应被处理，实际 " + r0);
                check(helper, be.state() != StructureState.FORMED && opened.isEmpty(), "缺一格时扳手不应成型或开界面");
                // 补上那一格（不触发自动成型），再用扳手右键另一格外壳
                StructureWorlds.get(level).runSuppressed(() -> level.setBlock(missing, MiBlocks.MACHINE_CASING.get().defaultBlockState(), 3));
                var r1 = rightClick(player, casing, wrench());
                check(helper, r1.consumesAction(), "扳手右键外壳应被处理，实际 " + r1);
                check(helper, be.state() == StructureState.FORMED, "扳手右键外壳后应成型，实际 " + be.state() + " " + be.lastErrors());
                check(helper, opened.isEmpty(), "扳手右键不应打开界面");
                // 扳手右键控制器本身：重新成型，同样不开界面
                rightClick(player, controller, wrench());
                check(helper, be.state() == StructureState.FORMED && opened.isEmpty(), "扳手右键控制器应保持成型且不开界面");
                // 成型后空手右键控制器打开界面
                rightClick(player, controller, net.minecraft.world.item.ItemStack.EMPTY);
                check(helper, opened.size() == 1 && opened.get(0) == be, "成型后右键控制器应打开界面");
                // Jade：任意一格都能查到所属设施；结构外的方块查不到
                var info = io.github.muxue1230.mi.neoforge.MemberStatus.lookup(level, casing);
                check(helper, info.member() && info.controller().equals(controller), "外壳应查到所属控制器，实际 " + info);
                check(helper, info.facility().getString("state").equals("formed"), "成员查询应带上设施状态");
                var outside = io.github.muxue1230.mi.neoforge.MemberStatus.lookup(level, helper.absolutePos(new BlockPos(0, 1, 8)));
                check(helper, !outside.member(), "结构外的方块不应查到设施");
            } finally {
                ControllerBlockEntity.menuOpener = originalOpener;
                player.setShiftKeyDown(false);
            }
            helper.succeed();
        });
    }

    /** 潜行拿扳手右键未成型的控制器仍是旋转 90°（真实右键流程：潜行时方块交互被跳过，直接交给扳手）。 */
    @GameTest(template = TEMPLATE)
    public static void sneakWrenchRotatesUnformedController(GameTestHelper helper) {
        BlockPos ctrlRel = new BlockPos(4, 1, 2);
        build(helper, "prototype_chamber", ctrlRel, Direction.NORTH, new int[0]);
        ServerLevel level = helper.getLevel();
        BlockPos controller = helper.absolutePos(ctrlRel);
        level.setBlock(helper.absolutePos(ctrlRel.offset(0, 0, 2)), Blocks.AIR.defaultBlockState(), 3);
        var player = testPlayer(helper);
        try {
            player.setShiftKeyDown(true);
            Direction before = level.getBlockState(controller).getValue(HorizontalDirectionalBlock.FACING);
            rightClick(player, controller, wrench());
            Direction after = level.getBlockState(controller).getValue(HorizontalDirectionalBlock.FACING);
            check(helper, after == before.getClockWise(), "潜行扳手应把控制器从 " + before + " 转到 " + before.getClockWise() + "，实际 " + after);
        } finally {
            player.setShiftKeyDown(false);
        }
        helper.succeed();
    }
}
