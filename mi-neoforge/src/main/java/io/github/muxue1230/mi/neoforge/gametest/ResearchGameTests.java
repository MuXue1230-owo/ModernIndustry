package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.logic.AssemblyRecipes;
import io.github.muxue1230.mi.machines.logic.BatteryBankLogic;
import io.github.muxue1230.mi.machines.logic.MachiningCenterLogic;
import io.github.muxue1230.mi.machines.logic.PowerConversionLogic;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.machines.research.ResearchTopics;
import io.github.muxue1230.mi.machines.research.TechnicalDossierItem;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.itemIn;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.itemOut;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.part;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.power;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.reason;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** 难度曲线规格 4.5（阶段 5）：逆向工程实验室、技术资料（不消耗输入）和各个研究主题的效果。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ResearchGameTests {
    private ResearchGameTests() {}

    static ItemStack dossier(String topic) {
        return TechnicalDossierItem.of(MiItems.TECHNICAL_DOSSIER.get(), MiConstants.id(topic));
    }

    /** 把控制器周围一圈里的某种方块换成另一种（结构里 any_of 的格子）。 */
    static int swap(GameTestHelper h, BlockPos ctrl, Block from, Block to) {
        int n = 0;
        for (int x = -3; x <= 3; x++) for (int y = -2; y <= 3; y++) for (int z = 0; z <= 4; z++) {
            BlockPos p = at(h, ctrl, F, x, y, z);
            if (h.getLevel().getBlockState(p).is(from)) {
                put(h, p, to.defaultBlockState());
                n++;
            }
        }
        return n;
    }

    /** 研究主题从数据加载；进度触发器 mi:structure_formed 已注册。 */
    @GameTest(template = TEMPLATE)
    public static void researchTopicsAndTriggerLoaded(GameTestHelper h) {
        for (String t : new String[]{"high_density_cell", "igbt_module", "five_axis_spindle", "high_speed_processor",
                "network_link", "network_link_fast"}) {
            check(h, ResearchTopics.INSTANCE.get(MiConstants.id(t)).isPresent(), "应加载研究主题 " + t);
        }
        check(h, BuiltInRegistries.TRIGGER_TYPES.containsKey(ResourceLocation.fromNamespaceAndPath("mi", "structure_formed")),
                "应注册进度触发器 mi:structure_formed");
        // 带不消耗输入（技术资料）的装配配方不进手工装配台
        var rm = h.getLevel().getRecipeManager();
        check(h, AssemblyRecipes.all(rm).stream().noneMatch(r -> r.value().itemInputs().stream().anyMatch(i -> !i.consumed())),
                "手工装配台不应做要技术资料的配方");
        h.succeed();
    }

    /** 进度（7 个时代根节点）已加载；废弃矿井宝箱经全局战利品修饰器追加 MI 的小表（只加不改原版）。 */
    @GameTest(template = TEMPLATE)
    public static void progressionAndLootLoaded(GameTestHelper h) {
        var server = h.getLevel().getServer();
        for (String era : new String[]{"t0", "t1", "t2", "t3", "t4", "t5", "t6"}) {
            check(h, server.getAdvancements().get(MiConstants.id(era + "/root")) != null, "应加载进度 mi:" + era + "/root");
        }
        check(h, server.getAdvancements().get(MiConstants.id("t5/reverse_engineering_lab")) != null, "应加载实验室进度");
        var table = server.reloadableRegistries().getLootTable(
                net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.LOOT_TABLE,
                        ResourceLocation.withDefaultNamespace("chests/abandoned_mineshaft")));
        var params = new net.minecraft.world.level.storage.loot.LootParams.Builder(h.getLevel())
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN, net.minecraft.world.phys.Vec3.ZERO)
                .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.CHEST);
        boolean mi = false;
        for (int i = 0; i < 80 && !mi; i++) {
            for (ItemStack s : table.getRandomItems(params)) {
                if (BuiltInRegistries.ITEM.getKey(s.getItem()).getNamespace().equals("mi")) mi = true;
            }
        }
        check(h, mi, "废弃矿井宝箱 80 次都没出现 MI 物品：战利品修饰器没生效");
        h.succeed();
    }

    /** 晶圆线做 IGBT 阀组：技术资料是不消耗输入，配方做完仍在设施里；没有资料时不开工。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1200)
    public static void dossierStaysInFacility(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        ControllerBlockEntity be = build(h, "wafer_fab", ctrl, F, new int[]{2});
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 2, 0, 0, 2, 0, -1);
        put(h, at(h, ctrl, F, 0, 1, 2), MiBlocks.HEPA_FILTER.get().defaultBlockState());
        put(h, at(h, ctrl, F, 0, 1, 3), MiBlocks.HEPA_FILTER.get().defaultBlockState());
        form(h, be, "晶圆线");
        in.setItem(0, new ItemStack(MiBlocks.POWER_VALVE.get().asItem(), 1));
        in.setItem(1, new ItemStack(MiItems.SILICON_WAFER.get(), 1));
        in.setItem(2, new ItemStack(part("copper", "plate"), 1));
        h.runAfterDelay(60, () -> {
            check(h, in.count(s -> s.is(MiItems.SILICON_WAFER.get())) == 1, "没有技术资料时不应开工，状态 " + reason(be));
            in.setItem(3, dossier("five_axis_spindle")); // 主题不对也不行
        });
        h.runAfterDelay(120, () -> {
            check(h, in.count(s -> s.is(MiItems.SILICON_WAFER.get())) == 1, "主题不对的资料不应算数，状态 " + reason(be));
            in.setItem(3, dossier("igbt_module"));
        });
        h.runAfterDelay(140, () -> h.succeedWhen(() -> {
            check(h, out.count(s -> s.is(MiBlocks.IGBT_VALVE.get().asItem())) == 1, "应做出 1 个 IGBT 阀组，状态 " + reason(be));
            check(h, in.count(s -> s.is(MiItems.TECHNICAL_DOSSIER.get())) == 1, "技术资料应留在进料口里");
        }));
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 2160)
    public static void waferFabUsesTheDenseMemoryDossierWithoutConsumingIt(GameTestHelper h) {
        var ctrl = new BlockPos(4, 1, 1);
        var be = build(h, "wafer_fab", ctrl, F, new int[]{4});
        var in = itemIn(h, ctrl, -2, 0, 0);
        var out = itemOut(h, ctrl, -1, 0, 0);
        power(h, ctrl, MiPower.MV_ENERGY_PORT.get(), 2, 0, 0, 2, 0, -1);
        for (int i = 0; i < 4; i++)
            put(h, at(h, ctrl, F, 0, 1, 2 + i), MiBlocks.HEPA_FILTER.get().defaultBlockState());
        form(h, be, "四级洁净晶圆线");
        in.setItem(0, new ItemStack(MiItems.RAM_8M.get()));
        in.setItem(1, new ItemStack(MiItems.SILICON_WAFER.get(), 5));
        in.setItem(2, new ItemStack(MiItems.GOLD_BONDING_WIRE.get(), 7));
        in.setItem(3, new ItemStack(MiItems.SUPERCONDUCTING_WIRE.get(), 3));
        in.setItem(4, dossier("memory_bus_8"));
        h.runAfterDelay(60, () -> {
            check(h, in.getItem(0).is(MiItems.RAM_8M.get()) && out.isEmpty(), "上一档资料不能投产 64 MiB");
            in.setItem(4, dossier("memory_bus_64"));
        });
        h.succeedWhen(() -> check(h, out.count(s -> s.is(MiItems.RAM_64M.get())) == 1
                && in.getItem(0).isEmpty() && in.getItem(1).isEmpty() && in.getItem(2).isEmpty()
                && in.getItem(3).isEmpty() && ItemStack.matches(in.getItem(4), dossier("memory_bus_64")),
                "消耗一条 8 MiB 和整套辅料，保留 64 MiB 资料 " + reason(be)));
    }

    /** 储能站：全换成高能量密度电池模块，1 段容量翻倍。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 40)
    public static void highDensityBatteryDoublesCapacity(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        ControllerBlockEntity be = build(h, "battery_bank", ctrl, F, new int[]{1});
        place(h, at(h, ctrl, F, -2, 0, 0), MiPower.MV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);
        place(h, at(h, ctrl, F, 2, 0, 0), MiPower.MV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        int n = swap(h, ctrl, MiBlocks.BATTERY_MODULE.get(), MiBlocks.HIGH_DENSITY_BATTERY_MODULE.get());
        check(h, n == 15, "1 段应有 15 块电池模块，实际 " + n);
        form(h, be, "储能站");
        BatteryBankLogic logic = (BatteryBankLogic) be.logic();
        h.succeedWhen(() -> check(h, logic.capacity() == 200_000_000L,
                "全换高能量密度模块后 1 段应为 200 MJ，实际 " + logic.capacity()));
    }

    /** 整流站：功率阀组全换成 IGBT 阀组，损耗减半（97% → 98.5%）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 40)
    public static void igbtHalvesConverterLoss(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 4);
        ControllerBlockEntity be = build(h, "rectifier_station", ctrl, F, new int[0]);
        place(h, at(h, ctrl, F, -1, 0, 0), MiPower.MV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);
        place(h, at(h, ctrl, F, 1, 0, 0), MiPower.MV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        int n = swap(h, ctrl, MiBlocks.POWER_VALVE.get(), MiBlocks.IGBT_VALVE.get());
        check(h, n > 0, "整流站里应有功率阀组");
        form(h, be, "整流站");
        double eff = ((PowerConversionLogic) be.logic()).efficiency();
        check(h, Math.abs(eff - 0.985) < 1e-6, "全换 IGBT 后效率应为 98.5%，实际 " + eff);
        h.succeed();
    }

    /** 机加工中心：一台五轴联动主轴算两台铣床。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 40)
    public static void fiveAxisSpindleCountsTwice(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "machining_center", ctrl, F, new int[0]);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 2, 0, 0, 2, 0, -1);
        put(h, at(h, ctrl, F, -1, 0, 1), MiBlocks.FIVE_AXIS_SPINDLE.get().defaultBlockState());
        form(h, be, "机加工中心");
        h.succeedWhen(() -> {
            int st = ((MachiningCenterLogic) be.logic()).shop().stations();
            check(h, st == 2, "五轴联动主轴应算 2 个铣削工位，实际 " + st);
        });
    }

    /** PLC 装高速数据处理器（CISC II）：对比 CPU I 指令上限翻倍，槽满后再装不吃物品。 */
    @GameTest(template = TEMPLATE)
    public static void highSpeedProcessorDoublesPlcBudget(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, io.github.muxue1230.mi.machines.MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(pos);
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.CPU_1.get()));
        int cpu1Budget = plc.instructionLimit();
        plc.setItem(plc.cpuSlot(), ItemStack.EMPTY);
        check(h, plc.installProcessor(), "空 CPU 槽第一次应能装上高速处理器（CISC II）");
        check(h, !plc.installProcessor(), "已经装了不应再装");
        check(h, plc.instructionLimit() == cpu1Budget * 2, "CISC II 预算应为 CPU I 的两倍：" + cpu1Budget + " → " + plc.instructionLimit());
        h.succeed();
    }

    /** 逆向工程实验室：缺分析模块不成型；三台齐全、两台过滤单元后等待玩家确认。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void reverseEngineeringLabStarts(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        ControllerBlockEntity be = build(h, "reverse_engineering_lab", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        itemOut(h, ctrl, -1, 0, 0);
        power(h, ctrl, MiPower.MV_ENERGY_PORT.get(), 2, 0, 0, 2, 0, -1);
        put(h, at(h, ctrl, F, -1, 0, 2), MiBlocks.SECTIONING_STAGE.get().defaultBlockState());
        put(h, at(h, ctrl, F, 0, 0, 2), MiBlocks.MICROSCOPY_STATION.get().defaultBlockState());
        check(h, !be.tryForm(null, true), "缺成分分析仪时不应成型");
        put(h, at(h, ctrl, F, 1, 0, 2), MiBlocks.SPECTROMETER.get().defaultBlockState());
        put(h, at(h, ctrl, F, -1, 1, 1), MiBlocks.HEPA_FILTER.get().defaultBlockState());
        put(h, at(h, ctrl, F, 1, 1, 1), MiBlocks.HEPA_FILTER.get().defaultBlockState());
        form(h, be, "逆向工程实验室");
        in.setItem(0, new ItemStack(Items.NETHER_STAR, 1));
        in.setItem(1, new ItemStack(MiBlocks.BATTERY_MODULE.get().asItem(), 1));
        h.runAfterDelay(35, () -> {
            check(h, in.count(s -> s.is(Items.NETHER_STAR)) == 1
                    && in.count(s -> s.is(MiBlocks.BATTERY_MODULE.get().asItem())) == 1,
                    "端口有材料时也不能自动拆样 " + reason(be));
            check(h, h.getLevel().getRecipeManager().byKey(MiConstants.id("reverse_engineering/high_density_cell")).isEmpty(),
                    "不得保留旧计时配方");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void networkHardwareNeedsTheCorrectReusableDossier(GameTestHelper h) {
        var rm = h.getLevel().getRecipeManager();
        for (String topic : new String[]{"network_link", "network_link_fast"}) {
            var spec = ResearchTopics.INSTANCE.get(MiConstants.id(topic)).orElseThrow();
            var key = dossier(topic);
            var wrong = dossier(topic.equals("network_link") ? "network_link_fast" : "network_link");
            check(h, spec.unlocks().size() == (topic.equals("network_link") ? 4 : 1), "设备清单 " + topic);
            for (var id : spec.unlocks()) {
                var product = BuiltInRegistries.ITEM.get(id);
                var recipes = AssemblyRecipes.line(rm).stream().filter(r -> AssemblyRecipes.result(r.value()).is(product)).toList();
                check(h, recipes.size() == 1, "量产配方 " + id);
                var kept = recipes.getFirst().value().itemInputs().stream().filter(i -> !i.consumed()).toList();
                check(h, kept.size() == 1 && kept.getFirst().count() == 1
                                && kept.getFirst().ingredient().test(key) && !kept.getFirst().ingredient().test(wrong),
                        "资料主题错误 " + id);
                check(h, rm.getAllRecipesFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING).stream()
                        .noneMatch(r -> r.value().getResultItem(h.getLevel().registryAccess()).is(product)), "不能绕过装配线");
            }
            var copy = AssemblyRecipes.line(rm).stream()
                    .filter(r -> ItemStack.isSameItemSameComponents(AssemblyRecipes.result(r.value()), key)).toList();
            check(h, copy.size() == 1 && copy.getFirst().value().itemInputs().stream()
                    .anyMatch(i -> !i.consumed() && i.ingredient().test(key)), "保留原件复印 " + topic);
        }
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 840)
    public static void assembleFastNetworkCardKeepsTheDossier(GameTestHelper h) {
        var a = new BlockPos(7, 2, 1);
        var b = new BlockPos(4, 2, 1);
        var c = new BlockPos(1, 2, 1);
        var first = MvpGameTests.station(h, a, MiBlocks.SOLDERING_UNIT.get(), false, true);
        var second = MvpGameTests.station(h, b, MiBlocks.SOLDERING_UNIT.get(), true, true);
        var third = MvpGameTests.station(h, c, MiBlocks.TEST_BENCH.get(), true, false);
        var in = itemIn(h, a, 0, 0, 2);
        var board = itemIn(h, b, 0, 0, 2);
        var out = itemOut(h, c, 0, 0, 2);
        form(h, first, "键合金线");
        form(h, second, "网卡控制板");
        form(h, third, "网卡检测");
        in.setItem(0, new ItemStack(MiItems.NETWORK_CARD.get()));
        in.setItem(1, new ItemStack(MiItems.GOLD_BONDING_WIRE.get(), 4));
        board.setItem(0, new ItemStack(MiItems.ADVANCED_CONTROL_BOARD.get()));
        h.runAfterDelay(40, () -> {
            check(h, in.getItem(0).is(MiItems.NETWORK_CARD.get()), "缺少有线资料");
            in.setItem(2, dossier("network_link_fast"));
        });
        h.runAfterDelay(80, () -> {
            check(h, in.getItem(0).is(MiItems.NETWORK_CARD.get()), "无线资料不能代替有线");
            in.setItem(2, dossier("network_link"));
        });
        h.succeedWhen(() -> check(h, out.count(s -> s.is(MiItems.FAST_NETWORK_CARD.get())) == 1
                && ItemStack.matches(in.getItem(2), dossier("network_link")) && in.getItem(0).isEmpty()
                && in.getItem(1).isEmpty() && board.isEmpty(), "升级网卡 " + reason(first) + reason(second) + reason(third)));
    }
}
