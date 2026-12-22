package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.plc.PlcCall;
import io.github.muxue1230.mi.api.storage.StorageEnvironment;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Set;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** The separate example JAR uses only published mi-api. Never import example classes into Core. */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class IceboxGameTests {
    private IceboxGameTests() {}

    @GameTest(template = TEMPLATE)
    public static void publishedStorageHook(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "mi_icebox", "IceboxGameTests.publishedStorageHook")) return;
        var id = ResourceLocation.parse("mi_icebox:cold_chain");
        var rule = MiApi.storage().condition(id).orElseThrow();
        var sealed = Set.of(ResourceLocation.parse("mi_storage:sealed"));
        var ice = new ItemStack(Items.BLUE_ICE);
        check(h, rule.appliesTo(ice) && !rule.appliesTo(new ItemStack(Items.DIRT)), "Wrong item scope");
        int cold = Temperature.ofCelsius(-18);
        check(h, rule.test(new StorageEnvironment(cold, 0.5, sealed), ice), "Inclusive threshold");
        check(h, !rule.test(new StorageEnvironment(cold + 1, 0.5, sealed), ice), "Warm by 0.1 K");
        check(h, !rule.test(new StorageEnvironment(cold, 0.5, Set.of()), ice), "Seal missing");
        check(h, MiApi.storage().conditions().stream().filter(c -> c.id().equals(id)).count() == 1,
                "Expected exactly one registered condition");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void publishedCommandRunsOnProgramRom(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "mi_icebox", "IceboxGameTests.publishedCommandRunsOnProgramRom")) return;
        var command = MiApi.plc().command(ResourceLocation.parse("mi_icebox:count")).orElseThrow();
        check(h, command.schema().effect() == PlcCall.Effect.READ && command.schema().cycles() == 12, "Wrong fee");
        var pos = h.absolutePos(new BlockPos(3, 3, 3));
        put(h, pos.below(), Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) h.getLevel().getBlockEntity(pos.below());
        chest.setItem(0, new ItemStack(Items.BLUE_ICE, 13));
        chest.setItem(1, new ItemStack(Items.PACKED_ICE, 4));
        chest.setItem(2, new ItemStack(Items.BLUE_ICE, 6));
        put(h, pos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        var plc = (PlcBlockEntity) h.getLevel().getBlockEntity(pos);
        PlcGameTests.equipStandard(plc);
        plc.setRunning(false);
        String source = "r := CALL(\"mi_icebox:count\");\nice := r.COUNT;\n";
        check(h, plc.writeProgramToRom(source), "Compile add-on call: " + plc.buildError());
        check(h, plc.step(h.getLevel()) && plc.variables().getOrDefault("ice", -1d) == 0,
                "Do not return a synchronous result " + plc.variables());
        h.runAfterDelay(2, () -> {
            check(h, plc.step(h.getLevel()) && plc.variables().getOrDefault("ice", -1d) == 19,
                    "Missing next-scan reply " + plc.variables() + " " + plc.bootFault());
            check(h, chest.getItem(0).getCount() == 13 && chest.getItem(1).getCount() == 4
                    && chest.getItem(2).getCount() == 6, "Read-only command moved items");
            h.succeed();
        });
    }
}
