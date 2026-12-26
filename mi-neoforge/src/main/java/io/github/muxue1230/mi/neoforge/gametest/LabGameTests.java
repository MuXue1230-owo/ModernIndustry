package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.gui.LabPayload;
import io.github.muxue1230.mi.machines.logic.FacilityStorage;
import io.github.muxue1230.mi.machines.logic.LabSession;
import io.github.muxue1230.mi.machines.logic.ResearchLabLogic;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.machines.research.Experiment;
import io.github.muxue1230.mi.machines.research.Prototype;
import io.github.muxue1230.mi.machines.research.Prototype.Mode;
import io.github.muxue1230.mi.machines.research.Prototype.Subject;
import io.github.muxue1230.mi.machines.research.ResearchTopics;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.machines.gui.LabPayload.*;
import static io.github.muxue1230.mi.machines.research.Prototype.Mode.*;
import static io.github.muxue1230.mi.machines.research.Prototype.Subject.*;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.*;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;
import static io.github.muxue1230.mi.neoforge.gametest.ResearchGameTests.dossier;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LabGameTests {
    private static final BlockPos CTRL = new BlockPos(4, 1, 1);

    private record Bench(GameTestHelper h, ControllerBlockEntity be, ResearchLabLogic lab, EnergyPortBlockEntity power,
                         ItemPortBlockEntity in, ItemPortBlockEntity out, LabSession menu) {
        LabPayload request(int action, Prototype draft, Mode mode) {
            Subject s = draft.subject();
            return new LabPayload(9, action, s.ordinal(), mode.ordinal(), draft.code(),
                    s.original().code(), lab.project(s).revision(), 0);
        }

        LabPayload preview(LabPayload req) {
            String result = menu.handle(req);
            long token = menu.view().getCompound("bill").getLong("ticket");
            check(h, result.isEmpty() && token != 0, "报价失败 " + req + " " + result);
            return req.withTicket(token);
        }

        void confirm(LabPayload req, String expected) {
            String result = menu.handle(req);
            check(h, result.equals(expected), req + " 预期 " + expected + " 实际 " + result);
        }

        void sample(Subject s) {
            in.setItem(0, new ItemStack(Items.NETHER_STAR));
            in.setItem(1, new ItemStack(BuiltInRegistries.ITEM.get(MiConstants.id(s.sample))));
        }

        void start(Subject s) {
            sample(s);
            var quote = preview(request(START, s.original(), STANDARD));
            check(h, in.getItem(0).is(Items.NETHER_STAR) && !in.getItem(1).isEmpty(), "预览偷扣");
            confirm(quote, "opened");
            check(h, in.isEmpty() && out.isEmpty() && lab.project(s).started(), "立项未整批拆样");
        }

        void kit(Subject s, Mode m) {
            int i = 0;
            for (var mat : ResearchTopics.INSTANCE.get(MiConstants.id(s.id + m.suffix)).orElseThrow().trial()) {
                in.setItem(i++, new ItemStack(BuiltInRegistries.ITEM.get(mat.item()), mat.count() * m.sets));
            }
        }
    }

    private static Bench bench(GameTestHelper h, int clean) {
        var be = build(h, "reverse_engineering_lab", CTRL, F, new int[0]);
        var power = place(h, at(h, CTRL, F, 2, 0, 0), MiPower.HV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);
        put(h, at(h, CTRL, F, -1, 0, 2), MiBlocks.SECTIONING_STAGE.get().defaultBlockState());
        put(h, at(h, CTRL, F, 0, 0, 2), MiBlocks.MICROSCOPY_STATION.get().defaultBlockState());
        put(h, at(h, CTRL, F, 1, 0, 2), MiBlocks.SPECTROMETER.get().defaultBlockState());
        for (int i = 0; i < clean; i++) {
            put(h, at(h, CTRL, F, 2 * i - 1, 1, 1),
                    MiBlocks.HEPA_FILTER.get().defaultBlockState());
        }
        form(h, be, "实验室");
        power.buffer().insert(10_000_000, false);
        var fs = FacilityStorage.of(h.getLevel(), be.getBlockPos());
        var lab = (ResearchLabLogic) be.logic();
        return new Bench(h, be, lab, power, fs.itemIn(), fs.itemOut(), new LabSession(be, lab));
    }

    private static Prototype solved(Subject s, Mode m) {
        for (int i = 0; i < s.combinations; i++) {
            Prototype draft = new Prototype(s, i);
            if (Experiment.run(draft, m).pass()) return draft;
        }
        throw new AssertionError(s + " " + m);
    }

    @GameTest(template = TEMPLATE)
    public static void allTrialsShareTenSamplesAndConsumeSixtySevenKits(GameTestHelper h) {
        Bench b = bench(h, 2);
        long before = b.power.buffer().stored();
        int kits = 0;
        for (Subject s : Subject.values()) {
            b.start(s);
            for (Mode m : s.modes()) {
                var draft = solved(s, m);
                b.kit(s, m);
                var yes = b.preview(b.request(VERIFY, draft, m));
                b.confirm(yes, "passed");
                b.confirm(yes, "conflict");
                kits += m.sets;
                ItemStack result = b.out.getItem(0);
                check(h, b.in.isEmpty() && result.getCount() == 1 && result.is(MiItems.TECHNICAL_DOSSIER.get())
                                && MiConstants.id(s.id + m.suffix).equals(result.get(MiDataComponents.RESEARCH_TOPIC.get())),
                        "每次验证只给一份对应资料 " + s + m);
                b.out.removeItem(0, 1);
                check(h, b.out.isEmpty(), "不得附带试件或回收料");
            }
        }
        check(h, kits == 67 && before - b.power.buffer().stored() == 7_700_000, "十个课题总投料与电量");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void quoteIsSingleUseAndBoundToDraftAndContents(GameTestHelper h) {
        Bench b = bench(h, 2);
        b.sample(CELL);
        var req = b.request(START, CELL.original(), STANDARD);
        var another = new LabSession(b.be, b.lab);
        var yes = b.preview(req);
        check(h, "expired".equals(another.handle(yes)), "其他窗口不能复用确认");
        long before = b.power.buffer().stored();
        b.in.getItem(1).set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("X"));
        b.confirm(yes, "changed");
        b.confirm(req, "short");
        b.sample(CELL);
        b.confirm(yes, "expired");
        b.confirm(b.preview(req).withTicket(-3), "expired");
        check(h, b.power.buffer().stored() == before && !b.in.isEmpty(), "被拒绝的请求不得扣费");
        b.confirm(b.preview(req), "opened");
        b.kit(CELL, STANDARD);
        var paid = b.preview(b.request(VERIFY, CELL.original(), STANDARD));
        check(h, "saved".equals(another.handle(b.request(SAVE, CELL.original().cycle(0, 1), STANDARD))), "协作保存");
        b.confirm(paid, "conflict");
        check(h, !b.in.isEmpty() && b.out.isEmpty(), "旧报价不得覆盖工作稿");
        b.confirm(b.preview(b.request(VERIFY, CELL.original(), STANDARD)), "failed");
        check(h, b.in.isEmpty() && b.out.isEmpty() && b.lab.project(CELL).passed() == 0, "失败也销毁试件");
        check(h, b.menu.view().getCompound(CELL.id).getInt("serial") == 1, "保留失败回执");
        b.kit(CELL, STANDARD);
        for (int i = 0; i < b.out.getContainerSize(); i++) b.out.setItem(i, new ItemStack(Items.DIRT, 64));
        b.confirm(b.request(VERIFY, solved(CELL, STANDARD), STANDARD), "full");
        check(h, !b.in.isEmpty() && before - b.power.buffer().stored() == 200_000, "满仓不能扣费");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void processorDossierRestoresOnlyTierTwo(GameTestHelper h) {
        Bench b = bench(h, 2);
        b.in.setItem(0, dossier(IGBT.id));
        var req = b.request(RESTORE, CPU.original(), STANDARD);
        b.confirm(req, "short");
        b.in.setItem(0, dossier(CPU.id));
        b.confirm(b.preview(req), "restored");
        check(h, ItemStack.matches(b.in.getItem(0), dossier(CPU.id)) && b.out.isEmpty(), "恢复保留原件，不再额外发资料");
        check(h, b.lab.project(CPU).passed() == STANDARD.bit() && Experiment.run(b.lab.project(CPU).draft(), STANDARD).pass(),
                "只恢复 II 级合格设计");
        b.confirm(b.request(VERIFY, solved(CPU, STRESS_ECO), STRESS_ECO), "locked");
        b.kit(CPU, STRESS);
        b.confirm(b.preview(b.request(VERIFY, solved(CPU, STRESS), STRESS)), "passed");
        check(h, ItemStack.matches(b.out.getItem(0), dossier(CPU.id + "_3")), "III 级只需要追加压力工况");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void analysisAndPowerRecheckedAtConfirmation(GameTestHelper h) {
        Bench b = bench(h, 2);
        b.sample(SPINDLE);
        var request = b.request(START, SPINDLE.original(), STANDARD);
        var quote = b.preview(request);
        b.power.buffer().extract(10_000_000, false);
        b.confirm(quote, "energy");
        b.power.buffer().resetTick();
        b.power.buffer().insert(200_000, false);
        quote = b.preview(request);
        put(h, at(h, CTRL, F, 1, 0, 2), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        b.confirm(quote, "broken");
        check(h, b.power.buffer().stored() == 200_000 && b.in.getItem(0).is(Items.NETHER_STAR), "缺仪器时保留原料与电");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void oneFilterAloneIsNotEnough(GameTestHelper h) {
        Bench b = bench(h, 1);
        b.sample(IGBT);
        b.confirm(b.request(START, IGBT.original(), STANDARD), "clean");
        check(h, !b.in.isEmpty() && b.out.isEmpty(), "洁净度不足");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void plcOnlySimulatesAndBlueprintsCarryDraftOnly(GameTestHelper h) {
        Bench b = bench(h, 2);
        b.start(CELL);
        b.kit(CELL, STANDARD);
        var check = b.preview(b.request(VERIFY, CELL.original(), STANDARD));
        long before = b.power.buffer().stored();
        check(h, b.lab.writeControl("LAB_TEST", 1) && !b.lab.writeControl("LAB_TEST", 1)
                && !b.lab.writeControl("LAB_VERIFY", 1), "每刻最多一次虚拟测试");
        check(h, PlcBlock.PlcBlockEntity.dataPoint(b.be, "lab_step") == 5
                && PlcBlock.PlcBlockEntity.dataPoint(b.be, "lab_value") == 136, "PLC 失败读数");
        check(h, before == b.power.buffer().stored() && !b.in.isEmpty() && b.out.isEmpty(), "PLC 不得投料");
        b.confirm(check, "failed");
        var good = solved(CELL, STANDARD);
        b.kit(CELL, STANDARD);
        b.confirm(b.preview(b.request(VERIFY, good, STANDARD)), "passed");
        var config = new CompoundTag();
        var regs = h.getLevel().registryAccess();
        b.lab.writeConfig(config, regs);
        var clone = new ResearchLabLogic(new CompoundTag());
        clone.readConfig(config, regs);
        check(h, !clone.project(CELL).started() && clone.project(CELL).passed() == 0
                && clone.project(CELL).draft().equals(good), "配置只应带草案");
        var saved = new CompoundTag();
        b.lab.save(saved, regs);
        clone.load(saved, regs);
        check(h, clone.project(CELL).passed() == STANDARD.bit() && clone.project(CELL).save().getInt("serial") == 2,
                "存档应保留实物验证和回执");
        h.succeed();
    }

    @GameTest(template = TEMPLATE, batch = IndustrialGameTests.BATCH)
    public static void industrialSpecializationsNeedAStandardTrialAndBurnAllThreeKits(GameTestHelper h) {
        Bench b = bench(h, 2);
        for (var s : java.util.List.of(CASTING, POLYMER, WIRE, RECOVERY)) {
            b.start(s);
            b.kit(s, STANDARD);
            long energy = b.power.buffer().stored();
            b.confirm(b.request(VERIFY, solved(s, ECO), ECO), "locked");
            b.confirm(b.request(VERIFY, solved(s, FAST), FAST), "locked");
            check(h, !b.in.isEmpty() && b.power.buffer().stored() == energy, "未解锁时不能扣费");
            b.confirm(b.preview(b.request(VERIFY, solved(s, STANDARD), STANDARD)), "passed");
            b.out.removeItem(0, 1);
            b.kit(s, STANDARD);
            b.confirm(b.request(VERIFY, s.original(), ECO), "short");
            check(h, !b.in.isEmpty(), "省料专精需要三整套试验料");
            b.kit(s, ECO);
            b.confirm(b.preview(b.request(VERIFY, s.original(), ECO)), "failed");
            check(h, b.in.isEmpty() && b.out.isEmpty() && b.lab.project(s).passed() == STANDARD.bit()
                    && energy - b.power.buffer().stored() == 400_000, "失败销毁全部试件并保留标准验证 " + s);
        }
        h.succeed();
    }

    @GameTest(template = TEMPLATE, batch = IndustrialGameTests.BATCH)
    public static void fiveSubjectSaveKeepsPriorResearchAndAddsBlankIndustrialNotebooks(GameTestHelper h) {
        Bench b = bench(h, 2);
        var regs = h.getLevel().registryAccess();
        b.start(NETWORK);
        b.kit(NETWORK, STANDARD);
        var draft = solved(NETWORK, STANDARD);
        b.confirm(b.preview(b.request(VERIFY, draft, STANDARD)), "passed");
        b.out.removeItem(0, 1);
        var oldSave = new CompoundTag();
        b.lab.save(oldSave, regs);
        for (Subject s : Subject.values()) if (s.industrial()) oldSave.getCompound("lab").remove(s.id);
        b.start(CASTING);
        b.lab.load(oldSave, regs);
        check(h, b.lab.project(NETWORK).draft().equals(draft) && b.lab.project(NETWORK).available(FAST),
                "升级后网络资料和草案必须保留");
        for (Subject s : Subject.values()) if (s.industrial()) {
            var p = b.lab.project(s);
            check(h, !p.started() && p.passed() == 0 && p.draft().equals(s.original()), "新课题空白 " + s);
        }
        var fake = old(1, true);
        fake.getCompound("progress").putString("recipe", "mi:reverse_engineering/" + CASTING.id);
        b.lab.load(fake, regs);
        b.lab.tick(b.be.context(), 100);
        check(h, !b.lab.project(CASTING).started() && b.out.isEmpty() && b.menu.view().getBoolean("review"),
                "旧批次不能凭空解锁新工艺");
        h.succeed();
    }

    private static CompoundTag old(int batches, boolean finished) {
        CompoundTag tag = new CompoundTag(), progress = new CompoundTag();
        progress.putString("recipe", "mi:reverse_engineering/" + IGBT.id);
        progress.putDouble("progress", finished ? 0 : 8765);
        tag.put("progress", progress);
        tag.putInt("batches", batches);
        tag.putBoolean("finished", finished);
        return tag;
    }

    @GameTest(template = TEMPLATE)
    public static void recoverPaidLegacyProjectAndOnlyOneBlockedOutput(GameTestHelper h) {
        Bench b = bench(h, 2);
        var regs = h.getLevel().registryAccess();
        b.lab.load(old(0, false), regs);
        check(h, !b.lab.project(IGBT).started(), "旧未投料任务不能补发");
        b.lab.load(old(1, false), regs);
        b.lab.tick(b.be.context(), 50_000);
        check(h, b.lab.project(IGBT).started() && b.lab.project(IGBT).passed() == 0 && b.out.isEmpty(),
                "已扣任务仅转为立项");
        b.lab.load(old(3, true), regs);
        check(h, b.menu.view().getBoolean("review") && b.out.isEmpty(), "非标准旧批次需要对账");
        b.lab.load(old(1, true), regs);
        for (int i = 0; i < b.out.getContainerSize(); i++) b.out.setItem(i, new ItemStack(Items.DIRT, 64));
        b.lab.tick(b.be.context(), 20);
        CompoundTag saved = new CompoundTag();
        b.lab.save(saved, regs);
        b.lab.load(saved, regs);
        b.out.removeItem(0, 64);
        b.lab.tick(b.be.context(), 20);
        check(h, ItemStack.matches(b.out.getItem(0), dossier(IGBT.id)), "已完成堵出料应补发");
        saved = new CompoundTag();
        b.lab.save(saved, regs);
        b.lab.load(saved, regs);
        b.out.removeItem(0, 1);
        b.lab.tick(b.be.context(), 20);
        check(h, b.out.getItem(0).isEmpty(), "重载不得重复补发");
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 450)
    public static void copyLineKeepsTheExactTierAndRoute(GameTestHelper h) {
        BlockPos a = new BlockPos(7, 2, 1), b = new BlockPos(4, 2, 1), c = new BlockPos(1, 2, 1);
        var first = station(h, a, MiBlocks.ASSEMBLY_ROBOT.get(), false, true);
        var second = station(h, b, MiBlocks.SOLDERING_UNIT.get(), true, true);
        var last = station(h, c, MiBlocks.TEST_BENCH.get(), true, false);
        var in = itemIn(h, a, 0, 0, 2);
        var parts = itemIn(h, b, 0, 0, 2);
        var out = itemOut(h, c, 0, 0, 2);
        form(h, first, "复印");
        form(h, second, "写入");
        form(h, last, "校验");
        String id = CPU.id + "_3_eco";
        in.setItem(0, new ItemStack(Items.PAPER, 8));
        in.setItem(1, new ItemStack(Items.INK_SAC));
        in.setItem(2, dossier(id));
        parts.setItem(0, new ItemStack(MiItems.ADVANCED_CONTROL_BOARD.get()));
        h.succeedWhen(() -> {
            check(h, ItemStack.matches(out.getItem(0), dossier(id)), "未获得同级同工艺资料");
            check(h, in.getItem(0).isEmpty() && in.getItem(1).isEmpty() && ItemStack.matches(in.getItem(2), dossier(id))
                    && parts.isEmpty(), "8 纸、墨囊、高级控制板各按配方消耗，原件保留");
        });
    }

    @GameTest(template = TEMPLATE)
    public static void fastStationChargesSixtyFourTicksExactly(GameTestHelper h) {
        var be = station(h, CTRL, MiBlocks.ASSEMBLY_ROBOT.get(), false, false);
        var port = (EnergyPortBlockEntity) h.getLevel().getBlockEntity(at(h, CTRL, F, 0, 1, 0));
        var in = itemIn(h, CTRL, 0, 0, 2);
        form(h, be, "高速工位");
        port.buffer().insert(32_000, false);
        in.setItem(0, new ItemStack(MiBlocks.BATTERY_MODULE.get()));
        in.setItem(1, new ItemStack(part("nickel", "plate"), 2));
        in.setItem(2, dossier(CELL.id + "_fast"));
        for (int i = 0; i < 12; i++) be.logic().tick(be.context(), 5);
        check(h, port.buffer().stored() == 17_000, "60 刻应扣 15 kJ");
        be.logic().tick(be.context(), 5);
        check(h, port.buffer().stored() == 16_000 && ItemStack.matches(in.getItem(2), dossier(CELL.id + "_fast")),
                "只按剩余 4 刻扣电并保留资料");
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 160)
    public static void plcRunsAnUnpaidTestOverTheDataNetwork(GameTestHelper h) {
        Bench b = bench(h, 2);
        b.be.setLabel("bench");
        b.start(CELL);
        b.kit(CELL, STANDARD);
        long energy = b.power.buffer().stored();
        var plc = PlcGameTests.plc(h, CTRL.offset(0, 0, -1), """
                SCAN 2
                VAR run_id : INT; fault_step : INT; observed : INT; END_VAR
                bench.LAB_TEST := 1;
                run_id := bench.LAB_RUN;
                fault_step := bench.LAB_STEP;
                observed := bench.LAB_VALUE;
                """);
        h.succeedWhen(() -> {
            check(h, plc.variables().getOrDefault("run_id", 0d) >= 2
                    && plc.variables().getOrDefault("fault_step", 0d) == 5
                    && plc.variables().getOrDefault("observed", 0d) == 136,
                    "真实 PLC 应能读到上次响应 " + plc.variables() + "/" + plc.fault());
            check(h, energy == b.power.buffer().stored() && !b.in.isEmpty() && b.out.isEmpty() && b.lab.project(CELL).passed() == 0,
                    "网络命令无权扣料或通过验证");
        });
    }

    @GameTest(template = TEMPLATE, batch = IndustrialGameTests.BATCH, timeoutTicks = 160)
    public static void plcReadsAllTwelveIndustrialTrialsWithoutChargingMaterials(GameTestHelper h) {
        Bench b = bench(h, 2);
        b.be.setLabel("bench");
        for (var s : java.util.List.of(CASTING, POLYMER, WIRE, RECOVERY)) b.start(s);
        b.kit(RECOVERY, FAST);
        long energy = b.power.buffer().stored();
        check(h, !b.lab.writeControl("LAB_TEST", 31) && !b.lab.writeControl("LAB_TEST", 16.5), "非法工况编号");
        var plc = PlcGameTests.plc(h, CTRL.offset(0, 0, -1), """
                SCAN 2
                VAR n : INT; END_VAR
                n := bench.LAB_RUN;
                IF n < 12 THEN
                  bench.LAB_TEST := n + 16;
                END_IF;
                """);
        h.succeedWhen(() -> {
            var failure = Experiment.run(RECOVERY.original(), FAST).failure();
            check(h, plc.variables().getOrDefault("n", 0d) == 12 && plc.fault() == null
                    && PlcBlock.PlcBlockEntity.dataPoint(b.be, "lab_test") == 27
                    && PlcBlock.PlcBlockEntity.dataPoint(b.be, "lab_metric") == failure.metric().ordinal() + 1
                    && PlcBlock.PlcBlockEntity.dataPoint(b.be, "lab_value") == failure.observed(),
                    "LAB_TEST 16–27 " + plc.variables() + " " + plc.fault());
            check(h, energy == b.power.buffer().stored() && b.in.getItem(0).getCount() == 12
                    && b.out.isEmpty() && b.lab.project(RECOVERY).passed() == 0, "PLC 模拟不能扣料或授予资料");
        });
    }

    @GameTest(template = TEMPLATE, batch = IndustrialGameTests.BATCH, timeoutTicks = 160)
    public static void plcCanDiagnoseAllMemoryTimingsButCannotUnlockThem(GameTestHelper h) {
        Bench b = bench(h, 2);
        b.be.setLabel("bench");
        b.start(MEMORY);
        b.confirm(b.request(VERIFY, solved(MEMORY, BURST), BURST), "locked");
        b.confirm(b.request(VERIFY, solved(MEMORY, DENSE), DENSE), "locked");
        b.kit(MEMORY, DENSE);
        long energy = b.power.buffer().stored();
        var plc = PlcGameTests.plc(h, CTRL.offset(0, 0, -1), """
                SCAN 2
                VAR n : INT; END_VAR
                n := bench.LAB_RUN;
                IF n < 3 THEN
                  bench.LAB_TEST := n + 28;
                END_IF;
                """);
        h.succeedWhen(() -> {
            var failure = Experiment.run(MEMORY.original(), DENSE).failure();
            check(h, plc.variables().getOrDefault("n", 0d) == 3 && plc.fault() == null
                    && PlcBlock.PlcBlockEntity.dataPoint(b.be, "lab_test") == 30
                    && PlcBlock.PlcBlockEntity.dataPoint(b.be, "lab_metric") == failure.metric().ordinal() + 1
                    && PlcBlock.PlcBlockEntity.dataPoint(b.be, "lab_value") == failure.observed(),
                    "LAB_TEST 28–30 " + plc.variables() + " " + plc.fault());
            check(h, energy == b.power.buffer().stored() && b.in.getItem(0).getCount() == 12
                    && b.out.isEmpty() && b.lab.project(MEMORY).passed() == 0, "内存总线试跑不可投料或跳级");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 160)
    public static void plcSelectsBothNetworkTrialsAndNeverConsumesKits(GameTestHelper h) {
        Bench b = bench(h, 2);
        b.be.setLabel("bench");
        b.start(NETWORK);
        b.kit(NETWORK, FAST);
        long energy = b.power.buffer().stored();
        var plc = PlcGameTests.plc(h, CTRL.offset(0, 0, -1), """
                SCAN 2
                VAR n : INT; END_VAR
                n := bench.LAB_RUN;
                IF n = 0 THEN
                  bench.LAB_TEST := 14;
                ELSE
                  bench.LAB_TEST := 15;
                END_IF;
                """);
        h.succeedWhen(() -> {
            check(h, plc.variables().getOrDefault("n", 0d) >= 2 && plc.fault() == null
                    && PlcBlock.PlcBlockEntity.dataPoint(b.be, "lab_test") == 15,
                    "LAB_TEST 14 / 15 " + plc.variables() + " " + plc.fault());
            check(h, energy == b.power.buffer().stored() && b.in.getItem(0).getCount() == 6
                    && b.out.isEmpty() && b.lab.project(NETWORK).passed() == 0, "Virtual test charged the radio trial");
        });
    }
}
