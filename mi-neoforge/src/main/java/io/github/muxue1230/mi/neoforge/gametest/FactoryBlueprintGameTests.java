package io.github.muxue1230.mi.neoforge.gametest;

import com.mojang.authlib.GameProfile;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.blueprint.FactoryBuilderBlock.Builder;
import io.github.muxue1230.mi.machines.blueprint.FactoryPlan;
import io.github.muxue1230.mi.machines.control.ConfigCopierItem;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.machines.power.WaterPumpBlock.PumpBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.HashSet;
import java.util.UUID;
import java.util.function.Consumer;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FactoryBlueprintGameTests {
    private FactoryBlueprintGameTests() {}

    private record Site(ServerPlayer player, Builder machine, BarrelBlockEntity chest, BlockPos anchor, BlockPos source) {}

    private static Site site(GameTestHelper h) {
        var player = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "[MI Builder]"));
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        var machine = place(h, pos, MiControl.FACTORY_BUILDER.get(), Builder.class);
        var chest = place(h, pos.below(), Blocks.BARREL, BarrelBlockEntity.class);
        return new Site(player, machine, chest, pos.south(), pos.south(5));
    }

    private static boolean use(ServerPlayer player, BlockPos pos) {
        return MultiblockGameTests.rightClick(player, pos, player.getMainHandItem()).consumesAction();
    }

    @GameTest(template = TEMPLATE)
    public static void factoryBlueprintMeasuresAndTransformsOnlyGeometry(GameTestHelper h) {
        var site = site(h);
        var src = site.source;
        var level = h.getLevel();
        put(h, src, MiControl.TEMPERATURE_SENSOR.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
        put(h, src.east(), ProcessGameTests.line(MiPower.LV_CABLE.get(), Direction.Axis.X));
        var stock = place(h, src.south().east(2), Blocks.BARREL, BarrelBlockEntity.class);
        stock.setItem(0, new ItemStack(MiItems.PROGRAM_CARD.get(), 2));
        var survey = FactoryPlan.survey(level, site.player, stock.getBlockPos(), src);
        var plan = FactoryPlan.load(survey.save());
        check(h, plan.cells().size() == 3 && plan.width() == 3 && plan.depth() == 2, "选框包含两端并跳过空气");
        for (var turn : Rotation.values()) for (boolean mirror : new boolean[]{false, true}) {
            var seen = new HashSet<BlockPos>();
            for (var cell : plan.cells()) {
                var p = plan.at(BlockPos.ZERO, cell, turn, mirror);
                int w = (turn.ordinal() & 1) == 0 ? 3 : 2;
                check(h, p.getX() >= 0 && p.getZ() >= 0 && p.getX() < w && p.getZ() < 5 - w && seen.add(p),
                        "旋转与镜像不能越界或重格");
            }
            var face = plan.cells().getFirst().oriented(turn, mirror).getValue(BlockStateProperties.FACING);
            check(h, face == turn.rotate(mirror ? Direction.WEST : Direction.EAST), "传感器朝向同步变换");
            check(h, plan.cells().get(1).oriented(turn, mirror).getValue(BlockStateProperties.AXIS) == face.getAxis(), "电缆转轴");
        }
        check(h, plan.cells().getLast().settings().isEmpty() && !plan.save().toString().contains("program_card"), "不测绘木桶库存");
        var broken = plan.save();
        broken.getList("cells", 10).getCompound(1).putInt("i", 0);
        try {
            FactoryPlan.load(broken);
            h.fail("重复位置必须拒绝");
        } catch (FactoryPlan.Invalid expected) {
            check(h, expected.reason.equals("invalid"), "损坏的图纸");
        }
        var operator = site.player();
        var item = new ItemStack(MiItems.FACTORY_BLUEPRINT.get());
        operator.setItemInHand(InteractionHand.MAIN_HAND, item);
        operator.setShiftKeyDown(true);
        check(h, use(operator, src) && use(operator, stock.getBlockPos()), "用测绘图真实选点");
        operator.setShiftKeyDown(false);
        check(h, use(operator, site.machine.getBlockPos()) && site.machine.materials().size() == 3, "右键施工机载入清单");
        site.chest.setItem(0, new ItemStack(MiControl.TEMPERATURE_SENSOR.get()));
        site.chest.setItem(1, new ItemStack(MiPower.LV_CABLE.get()));
        site.chest.setItem(2, new ItemStack(Blocks.BARREL));
        check(h, site.machine.guiButton(operator, Builder.ROTATE) && site.machine.guiButton(operator, Builder.MIRROR)
                && site.machine.guiButton(operator, Builder.START), "有料开始施工 " + site.machine.status());
        h.runAfterDelay(10, () -> {
            var last = plan.at(site.anchor, plan.cells().getLast(), Rotation.CLOCKWISE_90, true);
            check(h, site.machine.placed() == 3 && site.chest.isEmpty() && stock.getItem(0).getCount() == 2
                    && level.getBlockEntity(last) instanceof BarrelBlockEntity empty && empty.isEmpty(), "只放置空木桶");
            check(h, level.getBlockState(plan.at(site.anchor, plan.cells().getFirst(), Rotation.CLOCKWISE_90, true))
                    .getValue(BlockStateProperties.FACING) == Direction.NORTH, "实物也应先镜像再右转");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void factoryBuilderPreflightCancelReloadAndIdempotence(GameTestHelper h) {
        var site = site(h);
        var b = site.machine;
        var player = site.player;
        var level = h.getLevel();
        for (int i = 0; i < 6; i++) put(h, site.source.east(i), MiControl.DATA_CABLE.get().defaultBlockState());
        var plan = FactoryPlan.survey(level, player, site.source, site.source.east(5));
        site.chest.setItem(0, new ItemStack(MiControl.DATA_CABLE.get(), 5));
        check(h, b.loadPlan(player, plan, "") && b.materials().getFirst().missing() == 1 && !b.guiButton(player, Builder.START)
                && site.chest.getItem(0).getCount() == 5 && level.isEmptyBlock(site.anchor), "缺一个方块时整单不得开工");
        put(h, site.anchor.east(4), Blocks.OBSIDIAN.defaultBlockState());
        site.chest.setItem(0, new ItemStack(MiControl.DATA_CABLE.get(), 6));
        check(h, !b.guiButton(player, Builder.START) && b.status().equals("blocked"), "不得替换场地障碍");
        put(h, site.anchor.east(4), Blocks.AIR.defaultBlockState());
        check(h, b.guiButton(player, Builder.START) && !b.guiButton(player, Builder.START), "重复提交无效");
        var withdrawn = new java.util.concurrent.atomic.AtomicReference<ItemStack>();
        h.runAfterDelay(3, () -> {
            check(h, b.guiButton(player, Builder.PAUSE) && b.progress() > 0 && b.progress() < 6, "中途取消");
            check(h, b.placed() + site.chest.getItem(0).getCount() == 6, "无预扣和幽灵退款");
            check(h, b.guiButton(player, Builder.START), "恢复");
            var saved = b.saveWithFullMetadata(level.registryAccess());
            b.loadWithComponents(saved, level.registryAccess());
            check(h, !b.building() && !b.guiButton(player, Builder.ROTATE), "重载后没有施工授权，局部完工不允许旋转");
            check(h, b.guiButton(player, Builder.START), "重新预检余料");
            withdrawn.set(site.chest.removeItemNoUpdate(0));
        });
        h.runAfterDelay(6, () -> {
            check(h, !b.building() && b.status().equals("missing"), "供料中断暂停");
            check(h, withdrawn.get().getCount() + b.placed() == 6, "暂停期间不扣料");
            site.chest.setItem(0, withdrawn.getAndSet(ItemStack.EMPTY));
            check(h, b.guiButton(player, Builder.START), "补回余料可续建");
        });
        h.runAfterDelay(16, () -> {
            check(h, b.status().equals("done") && b.placed() == 6 && site.chest.isEmpty(), "库存与已放方块总数守恒");
            check(h, b.loadPlan(player, plan, "other") && b.status().equals("done")
                    && !b.guiButton(player, Builder.START) && b.placed() == 0, "重复提交既有成品不再扣料");
            check(h, b.guiButton(player, Builder.ROTATE) && b.status().equals("missing"), "纯预览不会锁定方向");
            // 转向南后，第一格已有成品，第五格与原测绘区的第一根线重合。
            check(h, site.anchor.south(4).equals(site.source) && b.materials().getFirst().missing() == 4,
                    "旋转后应跳过两格现有线缆");
            check(h, b.guiButton(player, Builder.CLEAR) && !b.guiButton(player, Builder.START)
                    && site.chest.isEmpty() && level.getBlockState(site.anchor).is(MiControl.DATA_CABLE.get()), "取消任务保留已放方块");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void factoryPlacementDenialRollsBackOnlyThePaidBlock(GameTestHelper h) {
        var site = site(h);
        put(h, site.source, MiControl.DATA_CABLE.get().defaultBlockState());
        var plan = FactoryPlan.survey(h.getLevel(), site.player, site.source, site.source);
        site.chest.setItem(0, new ItemStack(MiControl.DATA_CABLE.get(), 3));
        check(h, site.machine.loadPlan(site.player, plan, "") && site.machine.guiButton(site.player, Builder.START), "开始");
        int[] requests = {0};
        Consumer<BlockEvent.EntityPlaceEvent> guard = event -> {
            if (event.getEntity() == site.player && site.anchor.equals(event.getPos())) {
                requests[0]++;
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, guard);
        h.runAfterDelay(5, () -> {
            NeoForge.EVENT_BUS.unregister(guard);
            check(h, requests[0] == 1 && h.getLevel().isEmptyBlock(site.anchor) && site.machine.progress() == 0
                    && site.chest.getItem(0).getCount() == 3 && site.machine.status().equals("denied"), "领地拒绝时恢复原格与材料");
            check(h, site.machine.guiButton(site.player, Builder.START), "保护撤销后可重试");
        });
        h.runAfterDelay(10, () -> {
            check(h, site.machine.placed() == 1 && site.chest.getItem(0).getCount() == 2, "只扣一份");
            h.succeed();
        });
    }

    private static void kit(Site site, boolean factory) {
        site.chest.setItem(2, new ItemStack(factory ? MiControl.FACTORY_CONTROLLER.get() : MiControl.PLC.get()));
        site.chest.setItem(3, new ItemStack(MiItems.RISC_CPU_2.get()));
        site.chest.setItem(4, new ItemStack(MiItems.RAM_1.get()));
        site.chest.setItem(5, new ItemStack(MiItems.ROM_1.get()));
    }

    @GameTest(template = TEMPLATE)
    public static void factoryProgramsPhysicalPartsAndRemapsDefaultAliases(GameTestHelper h) {
        var site = site(h);
        var level = h.getLevel();
        var pump = place(h, site.source, MiPower.WATER_PUMP.get(), PumpBlockEntity.class);
        pump.setLabel("drain");
        pump.accept(1000, 0);
        pump.writeControl("SPEED", 25);
        pump.guiButton(site.player, 2);
        for (int i = 0; i < 5; i++) pump.guiButton(site.player, 3);
        pump.guiButton(site.player, 4);
        put(h, site.source.east(), MiControl.DATA_CABLE.get().defaultBlockState());
        var source = place(h, site.source.east(2), MiControl.PLC.get(), PlcBlockEntity.class);
        PlcGameTests.equipStandard(source);
        source.setLabel("plc");
        source.setRunning(false);
        var code = "#!MI-PLC 2\n#@target plc\n#@bind drain : pump\ndrain.SPEED := 55;";
        check(h, source.writeProgramToRom(code), "原机编译 " + source.buildError());
        byte[] original = source.installedImage();
        var drawing = new ItemStack(MiItems.FACTORY_BLUEPRINT.get());
        ConfigCopierItem.setPrefix(drawing, "B_");
        site.player.setItemInHand(InteractionHand.MAIN_HAND, drawing);
        site.player.setShiftKeyDown(true);
        check(h, use(site.player, site.source) && use(site.player, source.getBlockPos()), "原机组测绘");
        site.player.setShiftKeyDown(false);
        kit(site, false);
        site.chest.setItem(0, new ItemStack(MiPower.WATER_PUMP.get()));
        site.chest.setItem(1, new ItemStack(MiControl.DATA_CABLE.get()));
        check(h, use(site.player, site.machine.getBlockPos()) && site.machine.guiButton(site.player, Builder.MIRROR)
                && site.machine.guiButton(site.player, Builder.ASSEMBLE) && site.machine.guiButton(site.player, Builder.START),
                "施工载入 " + site.machine.status());
        h.runAfterDelay(12, () -> {
            var target = (PlcBlockEntity) level.getBlockEntity(site.anchor);
            var clone = (PumpBlockEntity) level.getBlockEntity(site.anchor.east(2));
            check(h, target != null && clone != null && site.machine.placed() == 3 && site.machine.programmed() == 1
                            && !target.running() && target.hasAllHardware() && site.chest.isEmpty(),
                    "消费三块硬件后应烧录并保持 STOP " + site.machine.status() + " " + (target == null ? "" : target.buildError()));
            check(h, Arrays.equals(original, source.installedImage()) && source.hasAllHardware() && target.programSource().equals(code)
                    && target.getItem(target.cpuSlot()).is(MiItems.RISC_CPU_2.get()), "原机物品与镜像不变，目标按实际 CPU 编译");
            var tag = clone.saveWithId(level.registryAccess());
            check(h, "B_drain".equals(clone.label()) && "B_plc".equals(target.label())
                            && "B_drain".equals(target.bindings().get("drain")) && "west".equals(tag.getString("drain_face"))
                            && clone.demand() == 4000 && clone.readControl("DRAIN_ARMED") == 0 && !clone.writeControl("RUN", 1),
                    "变换吸水面和隐式绑定，不带授权或电量 " + target.bindings() + " " + tag);
            target.accept(4000, 0);
            h.runAfterDelay(2, () -> {
                check(h, target.step(level) && clone.readControl("SPEED") == 55 && pump.readControl("SPEED") == 25,
                        "新机只控制前缀对应的目标 " + target.fault() + " " + target.missing());
                h.succeed();
            });
        });
    }

    @GameTest(template = TEMPLATE)
    public static void factoryKeepsOccupiedMissingDependencyAndBinaryOnlyMedia(GameTestHelper h) {
        var level = h.getLevel();
        var site = site(h);
        var source = place(h, site.source, MiControl.FACTORY_CONTROLLER.get(), PlcBlockEntity.class);
        PlcGameTests.equipStandard(source);
        var lib = new ItemStack(MiItems.ROM_1.get());
        String body = "#!MI-PLC 2\n#@name FactoryLib\nFUNCTION f : INT\n VAR_INPUT x : INT; END_VAR\n f := x + 1;\nEND_FUNCTION\n";
        var built = io.github.muxue1230.mi.plc.codegen.PlcToolchain.compile(source.model().hardware, body);
        check(h, PlcRomItem.writeImage(lib, built.image(), body), "准备库片");
        source.setItem(source.libRomSlot(), lib);
        var code = "#!MI-PLC 2\n#@use FactoryLib\ny := f(5);";
        check(h, source.writeProgramToRom(code), "准备需库程序 " + source.buildError());
        var binary = place(h, site.source.east(), MiControl.PLC.get(), PlcBlockEntity.class);
        PlcGameTests.equipStandard(binary);
        check(h, binary.writeProgramToRom("n := 88;") && binary.installImage(binary.installedImage()).isEmpty(), "无源码程序");
        var unpowered = place(h, site.source.east(2), MiControl.PLC.get(), PlcBlockEntity.class);
        PlcGameTests.equipStandard(unpowered);
        check(h, unpowered.writeProgramToRom("n := 42;"), "准备新机程序");
        var occupied = place(h, site.anchor.east(2), MiControl.PLC.get(), PlcBlockEntity.class);
        PlcGameTests.equipStandard(occupied);
        occupied.setLabel("untouched");
        check(h, occupied.writeProgramToRom("n := 5;"), "已有程序");
        var before = occupied.installedImage();
        var drawing = FactoryPlan.survey(level, site.player, site.source, site.source.east(2));
        kit(site, true);
        site.chest.setItem(1, new ItemStack(MiControl.PLC.get()));
        site.chest.setItem(0, lib.copy());
        check(h, site.machine.loadPlan(site.player, drawing, "C_") && site.machine.guiButton(site.player, Builder.ASSEMBLE)
                && site.machine.guiButton(site.player, Builder.START), "开始带库装配 " + site.machine.status());
        h.runAfterDelay(10, () -> {
            var missing = (PlcBlockEntity) level.getBlockEntity(site.anchor);
            var hint = (PlcBlockEntity) level.getBlockEntity(site.anchor.east());
            check(h, missing != null && missing.pendingProgram().equals(code) && missing.isEmpty()
                            && hint != null && hint.isEmpty() && hint.installedImage().length == 0
                            && io.github.muxue1230.mi.core.config.MiConfigurable.exportSafe(hint, level.registryAccess()).contains("required_rom"),
                    "缺库保留源码，纯镜像仅保留需求");
            check(h, site.machine.placed() == 2 && site.machine.pending() == 2 && site.machine.programmed() == 0
                            && ItemStack.matches(lib, site.chest.getItem(0)) && site.chest.getItem(1).isEmpty() && site.chest.getItem(2).isEmpty()
                            && site.chest.getItem(3).is(MiItems.RISC_CPU_2.get()) && site.chest.getItem(4).is(MiItems.RAM_1.get())
                            && ItemStack.matches(new ItemStack(MiItems.ROM_1.get()), site.chest.getItem(5)), "烧录失败，按原槽退回实物");
            check(h, "untouched".equals(occupied.label()) && Arrays.equals(before, occupied.installedImage())
                    && occupied.pendingProgram().isEmpty(), "跳过已有机箱，不改标签、固件和待写队列");
            h.succeed();
        });
    }
}
