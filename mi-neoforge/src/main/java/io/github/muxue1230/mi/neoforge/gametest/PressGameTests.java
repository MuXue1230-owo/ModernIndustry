package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;

/** Core alone and old in-flight batches must never opt into MI-P inspection implicitly. */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PressGameTests {
    private PressGameTests() {}

    @GameTest(template = "empty_9x9", timeoutTicks = 400)
    public static void pressWithoutInspectionStillMakesOnePlatePerIngot(GameTestHelper h) {
        var ctrl = new BlockPos(4, 2, 2);
        var face = Direction.NORTH;
        h.getLevel().setBlockAndUpdate(at(h, ctrl, face, 0, -2, 1), Blocks.STONE.defaultBlockState());
        var controller = build(h, "forge_press", ctrl, face, new int[0]);
        var in = place(h, at(h, ctrl, face, -1, 0, 0), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        var out = place(h, at(h, ctrl, face, 1, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        var shaft = place(h, at(h, ctrl, face, 0, 0, 2), MiPower.SHAFT_PORT.get(), EnergyPortBlockEntity.class);
        h.assertTrue(controller.tryForm(null, true), "锻压机未成型 " + controller.lastErrors());
        var registries = h.getLevel().registryAccess();
        var plate = ItemTags.create(ResourceLocation.parse("c:plates/iron"));
        in.setItem(0, new ItemStack(Items.IRON_INGOT, 2));
        h.getLevel().setBlock(at(h, ctrl, face, 0, 0, 3), MiPower.CREATIVE_MOTOR.get().defaultBlockState(), 3);
        h.runAfterDelay(30, () -> {
            var saved = controller.saveWithoutMetadata(registries);
            h.assertFalse(saved.getCompound("logic").contains("press_quality"), "普通锻压不应保存质检数据");
            h.assertTrue(in.count(s -> s.is(Items.IRON_INGOT)) == 1, "尚未投料，轴速 " + shaft.rpm());
            controller.loadWithComponents(saved, registries);
        });
        h.succeedWhen(() -> {
            h.assertTrue(out.count(s -> s.is(plate)) == 2, "普通锻压应得到两块铁板，轴速 " + shaft.rpm());
            h.assertTrue(in.isEmpty(), "重复投料或进度丢失");
        });
    }
}
