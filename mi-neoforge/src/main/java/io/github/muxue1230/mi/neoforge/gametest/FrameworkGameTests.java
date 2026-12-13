package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.data.DataMigrations;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.power.ChunkLoaderBlock;
import io.github.muxue1230.mi.machines.world.LegacyPlaceholderBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.multiblock.world.StructureWorlds;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** 多方块框架补全：存档迁移、遗留占位方块、区块加载器、性能剖析。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrameworkGameTests {
    private FrameworkGameTests() {}

    /** 迁移链按版本逐步执行，缺的步骤跳过，降级数据不改。 */
    @GameTest(template = TEMPLATE)
    public static void dataMigrationChainRunsInOrder(GameTestHelper h) {
        DataMigrations.register("test_kind", 1, t -> t.putString("log", t.getString("log") + "a"));
        DataMigrations.register("test_kind", 3, t -> t.putString("log", t.getString("log") + "c"));
        CompoundTag old = new CompoundTag();
        check(h, DataMigrations.migrate("test_kind", old, 4) == 1, "没有版本号的数据按 v1 处理");
        check(h, old.getString("log").equals("ac"), "应依次执行 v1→v2、v3→v4，实际 " + old.getString("log"));
        check(h, old.getInt(MiConstants.DATA_VERSION_KEY) == 4, "迁移后版本号应为目标版本");
        CompoundTag newer = new CompoundTag();
        newer.putInt(MiConstants.DATA_VERSION_KEY, 9);
        DataMigrations.migrate("test_kind", newer, 4);
        check(h, newer.getInt(MiConstants.DATA_VERSION_KEY) == 9 && !newer.contains("log"), "降级加载不改数据");
        h.succeed();
    }

    /** 遗留占位方块：读入别的方块实体的旧数据，拆掉时掉出其中的物品。 */
    @GameTest(template = TEMPLATE)
    public static void legacyPlaceholderDropsStoredItems(GameTestHelper h) {
        BlockPos rel = new BlockPos(4, 2, 4);
        put(h, h.absolutePos(rel), MiBlocks.LEGACY_PLACEHOLDER.get().defaultBlockState());
        var be = (LegacyPlaceholderBlock.PlaceholderBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(rel));
        CompoundTag old = new CompoundTag();
        old.putString("id", "mi:removed_machine");
        ListTag items = new ListTag();
        var reg = h.getLevel().registryAccess();
        items.add(new ItemStack(Items.IRON_INGOT, 7).save(reg));
        CompoundTag nested = new CompoundTag();
        nested.put("slot", new ItemStack(Items.COPPER_INGOT, 3).save(reg));
        old.put("Items", items);
        old.put("buffer", nested);
        be.setLegacy(old);
        check(h, be.items(reg).size() == 2, "应认出 2 堆物品，实际 " + be.items(reg).size());
        h.getLevel().setBlock(h.absolutePos(rel), Blocks.AIR.defaultBlockState(), 3);
        h.runAfterDelay(2, () -> {
            int iron = 0, copper = 0;
            for (ItemEntity e : h.getLevel().getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(rel)).inflate(2))) {
                if (e.getItem().is(Items.IRON_INGOT)) iron += e.getItem().getCount();
                if (e.getItem().is(Items.COPPER_INGOT)) copper += e.getItem().getCount();
            }
            check(h, iron == 7 && copper == 3, "拆掉应掉出 7 铁锭 + 3 铜锭，实际 " + iron + " / " + copper);
            h.succeed();
        });
    }

    /** 区块加载器：通电时 3×3 区块常驻，断电 2 秒后释放。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void chunkLoaderForcesChunksWhilePowered(GameTestHelper h) {
        BlockPos loader = new BlockPos(4, 2, 4);
        put(h, h.absolutePos(loader), MiPower.CHUNK_LOADER.get().defaultBlockState());
        put(h, h.absolutePos(loader.east()), ProcessGameTests.line(MiPower.LV_CABLE.get(), net.minecraft.core.Direction.Axis.X));
        put(h, h.absolutePos(loader.east(2)), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        var level = h.getLevel();
        ChunkPos c = new ChunkPos(h.absolutePos(loader));
        ChunkPos corner = new ChunkPos(c.x + 1, c.z - 1);
        h.runAfterDelay(20, () -> {
            check(h, ChunkLoaderBlock.holds(level, corner), "通电后角上的区块应常驻");
            check(h, level.getForcedChunks().contains(corner.toLong()), "区块应在原版常驻列表里");
            put(h, h.absolutePos(loader.east(2)), Blocks.AIR.defaultBlockState());
            h.runAfterDelay(ChunkLoaderBlockAccess.GRACE + 30, () -> {
                check(h, !ChunkLoaderBlock.holds(level, corner), "断电后应释放");
                // 相邻测试为了让自己的区块一直 tick 也可能常驻同一个区块（见 MultiblockGameTests.keepTicking），那种情况只看加载器自己的记录
                check(h, !level.getForcedChunks().contains(corner.toLong()) || MultiblockGameTests.keptByTests(corner),
                        "断电后应解除常驻");
                h.succeed();
            });
        });
    }

    static final class ChunkLoaderBlockAccess {
        static final int GRACE = 40;
    }

    /** 性能剖析：结构运行后有耗时记录，可清零。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void profileRecordsStructureTicks(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        ControllerBlockEntity be = build(h, "brick_furnace", ctrl, F, new int[0]);
        form(h, be, "砖砌熔炉");
        h.runAfterDelay(60, () -> {
            var inst = StructureWorlds.get(h.getLevel()).liveInstances().stream()
                    .filter(i -> i.controller() == be).findFirst().orElse(null);
            check(h, inst != null && inst.profTicks() > 0, "结构运行后应有耗时记录");
            inst.resetProfile();
            check(h, inst.profTicks() == 0 && inst.profNanos() == 0, "清零后统计应归零");
            h.succeed();
        });
    }

    /** 施工图：空地上全是缺的格子，搭好后全部放对；控制器格的建议方块朝向跟控制器一致。 */
    @GameTest(template = TEMPLATE)
    public static void blueprintPlanTracksProgress(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        put(h, h.absolutePos(ctrl), MiBlocks.BRICK_FURNACE_CONTROLLER.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, F));
        var be = (ControllerBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(ctrl));
        var def = io.github.muxue1230.mi.multiblock.blueprint.BlueprintPlan.definitionFor(be).orElseThrow();
        var plan = io.github.muxue1230.mi.multiblock.blueprint.BlueprintPlan.plan(h.getLevel(), be, def);
        long missing = plan.stream().filter(c -> !c.ok()).count();
        check(h, missing == 24, "空地上砖砌熔炉应缺 24 格（26 格减去控制器和中间空腔），实际 " + missing);
        check(h, plan.stream().filter(c -> c.suggestion() != null).allMatch(c -> c.ok() || c.suggestion().is(Blocks.BRICKS)), "缺的格子都应建议放砖");
        build(h, "brick_furnace", ctrl, F, new int[0]);
        plan = io.github.muxue1230.mi.multiblock.blueprint.BlueprintPlan.plan(h.getLevel(), be, def);
        check(h, plan.stream().allMatch(c -> c.ok()), "搭好后施工图应全部放对");
        h.succeed();
    }

    /** 自动建造机：从箱子里取砖，补齐砖砌熔炉并自动成型。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void autoBuilderCompletesStructure(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        put(h, h.absolutePos(ctrl), MiBlocks.BRICK_FURNACE_CONTROLLER.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, F));
        BlockPos builder = ctrl.north();
        put(h, h.absolutePos(builder), MiPower.AUTO_BUILDER.get().defaultBlockState());
        put(h, h.absolutePos(builder.above()), Blocks.CHEST.defaultBlockState());
        var chest = (net.minecraft.world.level.block.entity.ChestBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(builder.above()));
        chest.setItem(0, new ItemStack(Items.DIRT, 16));
        chest.setItem(1, new ItemStack(Items.BRICKS, 30));
        put(h, h.absolutePos(builder.east()), ProcessGameTests.line(MiPower.LV_CABLE.get(), net.minecraft.core.Direction.Axis.X));
        put(h, h.absolutePos(builder.east(2)), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        var ctrlBe = (ControllerBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(ctrl));
        h.succeedWhen(() -> {
            check(h, ctrlBe.state() == io.github.muxue1230.mi.api.multiblock.StructureState.FORMED, "自动建造后应自动成型");
            check(h, chest.getItem(1).getCount() == 6, "应用掉 24 块砖，剩 " + chest.getItem(1).getCount());
            check(h, chest.getItem(0).getCount() == 16, "泥土不该被拿走");
            var b = (io.github.muxue1230.mi.machines.power.AutoBuilderBlock.BuilderBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(builder));
            check(h, b.placed() == 24, "应放 24 块，实际 " + b.placed());
        });
    }

    /** 洁净室：封闭、通电、换气 30 秒后房间里有洁净度加成；拆一块墙后重扫判定漏气，加成消失。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1000)
    public static void cleanroomSealsAndLeaks(GameTestHelper h) {
        var level = h.getLevel();
        for (int x = 2; x <= 6; x++) for (int y = 2; y <= 6; y++) for (int z = 2; z <= 6; z++) {
            boolean shell = x == 2 || x == 6 || y == 2 || y == 6 || z == 2 || z == 6;
            put(h, h.absolutePos(new BlockPos(x, y, z)), shell ? MiBlocks.CLEAN_WALL.get().defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
        put(h, h.absolutePos(new BlockPos(4, 6, 4)), MiBlocks.HEPA_FILTER.get().defaultBlockState());
        BlockPos ctrl = new BlockPos(4, 3, 2);
        put(h, h.absolutePos(ctrl), MiBlocks.CLEANROOM_CONTROLLER.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, net.minecraft.core.Direction.SOUTH));
        put(h, h.absolutePos(new BlockPos(4, 3, 1)), ProcessGameTests.line(MiPower.LV_CABLE.get(), net.minecraft.core.Direction.Axis.Z));
        put(h, h.absolutePos(new BlockPos(4, 3, 0)), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        BlockPos inside = h.absolutePos(new BlockPos(4, 4, 4));
        var room = (io.github.muxue1230.mi.machines.room.CleanroomControllerBlock.RoomBlockEntity) level.getBlockEntity(h.absolutePos(ctrl));
        h.runAfterDelay(40, () -> {
            check(h, room.result() == io.github.muxue1230.mi.machines.room.CleanroomControllerBlock.RoomBlockEntity.Result.SEALED, "应判定封闭，实际 " + room.result());
            check(h, room.volume() == 27 && room.filters() == 1, "体积 27、过滤单元 1，实际 " + room.volume() + " / " + room.filters());
            check(h, cleanliness(level, inside) == 0, "换气完成前没有加成");
            h.runAfterDelay(io.github.muxue1230.mi.machines.room.CleanroomControllerBlock.PURGE_TICKS + 20, () -> {
                check(h, cleanliness(level, inside) == 4, "换气后加成应为 4，实际 "
                        + cleanliness(level, inside));
                check(h, cleanliness(level, h.absolutePos(new BlockPos(0, 2, 0))) == 0, "房间外没有加成");
                put(h, h.absolutePos(new BlockPos(6, 4, 4)), Blocks.AIR.defaultBlockState());
                h.runAfterDelay(io.github.muxue1230.mi.machines.room.CleanroomControllerBlock.RESCAN + 20, () -> {
                    check(h, room.result() != io.github.muxue1230.mi.machines.room.CleanroomControllerBlock.RoomBlockEntity.Result.SEALED, "拆墙后应判定没封闭");
                    check(h, cleanliness(level, inside) == 0, "漏气后加成应消失");
                    h.succeed();
                });
            });
        });
    }

    static int cleanliness(net.minecraft.world.level.Level level, BlockPos pos) {
        return (int) io.github.muxue1230.mi.api.MiApi.rooms().property(level, pos, io.github.muxue1230.mi.api.room.RoomApi.CLEANLINESS);
    }

    /** 结构 JSON 的组合式与空间式：热轧产线（kind composite）进产线注册表，洁净室（kind spatial）进房间框架，都不当方块图样。 */
    @GameTest(template = TEMPLATE)
    public static void compositeAndSpatialJsonLoad(GameTestHelper h) {
        var type = io.github.muxue1230.mi.api.MiApi.rooms().typeFor(MiBlocks.CLEANROOM_CONTROLLER.get());
        check(h, type.isPresent() && type.get().id().equals(MiConstants.id("cleanroom")), "洁净室应由 spatial 结构 JSON 定义，实际 " + type);
        check(h, type.get().maxVolume() == 32768 && type.get().maxEdge() == 64, "洁净室上限应为 32768 / 64");
        check(h, type.get().isWall(MiBlocks.CLEAN_WALL.get().defaultBlockState()), "洁净墙板应算墙");
        check(h, !type.get().isWall(Blocks.STONE.defaultBlockState()), "石头不算洁净墙");
        check(h, !type.get().isWall(Blocks.IRON_DOOR.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN, true)),
                "开着的铁门不算墙");
        var line = io.github.muxue1230.mi.multiblock.composite.LineRegistry.INSTANCE.get(MiConstants.id("hot_rolling"));
        check(h, line.isPresent() && line.get().members().size() == 4, "热轧产线应由 composite 结构 JSON 加载");
        check(h, io.github.muxue1230.mi.multiblock.StructureRegistry.INSTANCE.get(MiConstants.id("hot_rolling")).isEmpty()
                && io.github.muxue1230.mi.multiblock.StructureRegistry.INSTANCE.get(MiConstants.id("cleanroom")).isEmpty(),
                "组合式 / 空间式不应进方块图样注册表");
        h.succeed();
    }

    private static final net.minecraft.resources.ResourceLocation TEST_ROOM = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("mi_test", "glass_room");

    /** 第三方房间类型（issue #3 P2）：代码登记类型、用 RoomScanner 扫描、发布房间、按格查询环境；开着的活板门算漏气。 */
    @GameTest(template = TEMPLATE)
    public static void thirdPartyRoomFramework(GameTestHelper h) {
        var rooms = io.github.muxue1230.mi.api.MiApi.rooms();
        if (rooms.type(TEST_ROOM).isEmpty()) {
            rooms.registerType(new io.github.muxue1230.mi.api.room.RoomType(TEST_ROOM, java.util.Optional.empty(),
                    st -> st.is(Blocks.GLASS) || st.is(Blocks.OAK_TRAPDOOR), 64, 16, 2,
                    java.util.Map.of(io.github.muxue1230.mi.api.room.RoomApi.TEMPERATURE, 2531.5)));
        }
        var type = rooms.type(TEST_ROOM).orElseThrow();
        var level = h.getLevel();
        for (int x = 2; x <= 5; x++) for (int y = 1; y <= 4; y++) for (int z = 2; z <= 5; z++) {
            boolean shell = x == 2 || x == 5 || y == 1 || y == 4 || z == 2 || z == 5;
            put(h, h.absolutePos(new BlockPos(x, y, z)), shell ? Blocks.GLASS.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
        put(h, h.absolutePos(new BlockPos(3, 2, 3)), Blocks.CRAFTING_TABLE.defaultBlockState()); // 房间里的设备不挡泛洪
        BlockPos ctrl = h.absolutePos(new BlockPos(2, 2, 3));
        BlockPos inside = h.absolutePos(new BlockPos(4, 3, 4));
        var scan = new io.github.muxue1230.mi.api.room.RoomScanner(type, ctrl, ctrl.east());
        check(h, scan.step(level) == io.github.muxue1230.mi.api.room.RoomScanner.Result.SCANNING, "每 tick 2 格，第一帧扫不完");
        check(h, scan.scanAll(level) == io.github.muxue1230.mi.api.room.RoomScanner.Result.SEALED, "玻璃房应封闭，实际 " + scan.result());
        check(h, scan.volume() == 8, "体积应为 8（含工作台那格），实际 " + scan.volume());
        rooms.publish(level, scan.toRoom(k -> Double.NaN));
        check(h, rooms.property(level, inside, io.github.muxue1230.mi.api.room.RoomApi.TEMPERATURE) == 2531.5, "房间里应读到静态室温");
        check(h, rooms.property(level, h.absolutePos(new BlockPos(7, 2, 7)), io.github.muxue1230.mi.api.room.RoomApi.TEMPERATURE) == 0, "房间外为 0");
        check(h, rooms.roomsAt(level, inside).size() == 1, "这一格应在 1 个房间里");
        put(h, h.absolutePos(new BlockPos(4, 4, 4)), Blocks.OAK_TRAPDOOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN, true));
        var leak = new io.github.muxue1230.mi.api.room.RoomScanner(type, ctrl, ctrl.east());
        check(h, leak.scanAll(level) != io.github.muxue1230.mi.api.room.RoomScanner.Result.SEALED, "开着的活板门应算漏气");
        rooms.withdraw(level, ctrl);
        check(h, rooms.roomsAt(level, inside).isEmpty(), "撤销后不在房间里");
        h.succeed();
    }

    /** 产线定义的顺序规则：成员按顺序、各自在次数范围内。 */
    @GameTest(template = TEMPLATE)
    public static void lineDefinitionChecksOrder(GameTestHelper h) {
        var def = io.github.muxue1230.mi.multiblock.composite.LineRegistry.INSTANCE.get(MiConstants.id("hot_rolling")).orElseThrow();
        var c = MiConstants.id("caster");
        var r = MiConstants.id("rolling_stand");
        var s = MiConstants.id("flying_shear");
        var k = MiConstants.id("coiler");
        check(h, def.matches(java.util.List.of(c, r, r, s)), "连铸 → 2 机架 → 飞剪应符合");
        check(h, def.matches(java.util.List.of(c, r, r, r, r, k)), "连铸 → 4 机架 → 卷取应符合");
        check(h, def.matches(java.util.List.of(c, s)), "连铸 → 飞剪（出锭）应符合");
        check(h, !def.matches(java.util.List.of(c, s, r)), "飞剪在轧机前面不符合");
        check(h, !def.matches(java.util.List.of(r, s)), "没有连铸机不符合");
        check(h, !def.matches(java.util.List.of(c, r, r, r, r, r, r, r, s)), "超过 6 架不符合");
        h.succeed();
    }
}
