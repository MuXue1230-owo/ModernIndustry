package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.item.OffSpecAlloyItem;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Map;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.molten;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.part;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.reason;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** 主规格 2.5：电弧炉按进料口存量比例投料，按实际成分判定合金；偏离区间出不合格合金，只能回炉。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AlloyGameTests {
    private static final ResourceLocation CU = ResourceLocation.parse("mi:copper");
    private static final ResourceLocation ZN = ResourceLocation.parse("mi:zinc");

    private AlloyGameTests() {}

    private record Furnace(ControllerBlockEntity be, ItemPortBlockEntity in, ItemPortBlockEntity out, FluidPortBlockEntity molten) {}

    private static Furnace furnace(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 1, 2);
        ControllerBlockEntity be = build(h, "electric_arc_furnace", ctrl, F, new int[0]);
        ItemPortBlockEntity in = place(h, at(h, ctrl, F, -2, 0, 0), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        ItemPortBlockEntity out = place(h, at(h, ctrl, F, -1, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        FluidPortBlockEntity molten = place(h, at(h, ctrl, F, 1, 0, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        place(h, at(h, ctrl, F, 2, 0, 0), MiPower.MV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);
        form(h, be, "电弧炉");
        put(h, at(h, ctrl, F, 2, 0, -1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        return new Furnace(be, in, out, molten);
    }

    /** 12 铜 + 6 锌（存量 2 : 1）：每炉取 6 铜 + 3 锌，铜 66.7%，两炉黄铜水。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1600)
    public static void meteredChargeMakesBrass(GameTestHelper h) {
        Furnace f = furnace(h);
        f.in().setItem(0, new ItemStack(Items.COPPER_INGOT, 12));
        f.in().setItem(1, new ItemStack(part("zinc", "ingot"), 6));
        h.succeedWhen(() -> {
            check(h, f.molten().tank().fluid() == molten("brass") && f.molten().tank().amount() == 2592,
                    "应得 2592 mB 黄铜水，实际 " + f.molten().tank().amount() + "，状态 " + reason(f.be()));
            check(h, f.in().count(s -> true) == 0, "炉料应全部用完");
            check(h, f.out().count(s -> s.is(MiItems.OFF_SPEC_ALLOY.get())) == 0, "不应出不合格合金");
        });
    }

    /** 5 铜 + 4 锌：铜 55.6%，不在黄铜区间，出 9 个带成分的不合格合金锭。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1000)
    public static void wrongRatioGivesOffSpecAlloy(GameTestHelper h) {
        Furnace f = furnace(h);
        f.in().setItem(0, new ItemStack(Items.COPPER_INGOT, 5));
        f.in().setItem(1, new ItemStack(part("zinc", "ingot"), 4));
        h.succeedWhen(() -> {
            check(h, f.out().count(s -> s.is(MiItems.OFF_SPEC_ALLOY.get())) == 9,
                    "应得 9 个不合格合金锭，状态 " + reason(f.be()));
            ItemStack s = f.out().items().stream().filter(st -> st.is(MiItems.OFF_SPEC_ALLOY.get())).findFirst().orElseThrow();
            Map<ResourceLocation, Integer> c = OffSpecAlloyItem.composition(s);
            check(h, c.getOrDefault(CU, 0) == 5556 && c.getOrDefault(ZN, 0) == 4444, "成分应为铜 55.56%、锌 44.44%，实际 " + c);
            check(h, f.molten().tank().isEmpty(), "不应出合金熔体");
        });
    }

    /** 6 个对半的不合格合金锭 + 3 铜：铜 (3 + 3) / 9 = 66.7%，回炉炼成黄铜。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1000)
    public static void offSpecAlloyRemeltsWithCopper(GameTestHelper h) {
        Furnace f = furnace(h);
        ItemStack bad = new ItemStack(MiItems.OFF_SPEC_ALLOY.get(), 6);
        bad.set(MiDataComponents.ALLOY_COMPOSITION.get(), Map.of(CU, 5000, ZN, 5000));
        f.in().setItem(0, bad);
        f.in().setItem(1, new ItemStack(Items.COPPER_INGOT, 3));
        h.succeedWhen(() -> check(h, f.molten().tank().fluid() == molten("brass") && f.molten().tank().amount() == 1296,
                "应回炉得 1296 mB 黄铜水，实际 " + f.molten().tank().amount() + "，状态 " + reason(f.be())));
    }

    /** 只有铜：不是合金，不开炉。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void singleMetalDoesNotStart(GameTestHelper h) {
        Furnace f = furnace(h);
        f.in().setItem(0, new ItemStack(Items.COPPER_INGOT, 9));
        h.runAfterDelay(150, () -> {
            check(h, f.in().count(s -> s.is(Items.COPPER_INGOT)) == 9, "单一金属不应开炉，状态 " + reason(f.be()));
            h.succeed();
        });
    }
}
