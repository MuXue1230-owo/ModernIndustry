package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiApi;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

/**
 * 模拟一个衍生模组：只用 mi-api 公开的 {@code newController} / {@code trackController} 在自己的命名空间注册控制器。
 * 只在开发环境（游戏测试）注册，发布的 jar 里不会出现这个方块。
 */
public final class ThirdPartyControllerFixture {
    public static final String NAMESPACE = "mi_apitest";
    static @Nullable DeferredBlock<Block> rack;

    private ThirdPartyControllerFixture() {}

    public static void register(IEventBus modBus) {
        if (FMLEnvironment.production) return;
        DeferredRegister.Blocks blocks = DeferredRegister.createBlocks(NAMESPACE);
        rack = blocks.register("rack_controller",
                () -> MiApi.structures().newController(BlockBehaviour.Properties.of().strength(2f).sound(SoundType.METAL)));
        MiApi.structures().trackController(rack);
        blocks.register(modBus);
    }
}
