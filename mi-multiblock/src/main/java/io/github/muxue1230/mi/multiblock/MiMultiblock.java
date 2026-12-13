package io.github.muxue1230.mi.multiblock;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.registry.MiRegistries;
import io.github.muxue1230.mi.multiblock.block.ControllerBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.multiblock.item.WrenchItem;
import io.github.muxue1230.mi.multiblock.world.StructureWorld;
import io.github.muxue1230.mi.multiblock.world.StructureWorlds;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.platform.PlatformEvents;
import io.github.muxue1230.mi.platform.RegistryRef;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** mi-multiblock 的初始化：控制器方块实体类型、扳手、结构定义加载与世界事件。 */
public final class MiMultiblock {
    public static final RegistryRef<BlockEntityType<ControllerBlockEntity>> CONTROLLER_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("controller", () -> MiPlatform.get().createBlockEntityType(ControllerBlockEntity::new,
                    ControllerBlock.tracked().stream().map(s -> (Block) s.get()).toArray(Block[]::new)));

    public static final RegistryRef<WrenchItem> WRENCH = MiRegistries.ITEMS.register("wrench",
            () -> new WrenchItem(new Item.Properties().stacksTo(1)));

    public static final RegistryRef<io.github.muxue1230.mi.multiblock.item.BlueprintItem> BLUEPRINT = MiRegistries.ITEMS.register("engineering_blueprint",
            () -> new io.github.muxue1230.mi.multiblock.item.BlueprintItem(new Item.Properties().stacksTo(1)));

    private MiMultiblock() {}

    public static void init() {
        MiApi.Internal.install(StructureApiImpl.INSTANCE);
        MiRegistries.addToCreativeTab(WRENCH);
        MiRegistries.addToCreativeTab(BLUEPRINT);
        MiPlatform.get().registerClientbound(io.github.muxue1230.mi.multiblock.blueprint.BlueprintPayload.TYPE,
                io.github.muxue1230.mi.multiblock.blueprint.BlueprintPayload.CODEC);
        PlatformEvents events = MiPlatform.get().events();
        events.registerServerReloadListener(MiConstants.id("structures"), StructureRegistry.INSTANCE);
        events.registerServerReloadListener(MiConstants.id("lines"), io.github.muxue1230.mi.multiblock.composite.LineRegistry.INSTANCE);
        events.onServerStopped(server -> MiApi.rooms().clear());
        events.onBlockChanged((level, pos, oldState, newState) -> {
            StructureWorld w = StructureWorlds.getIfPresent(level);
            if (w != null) w.onBlockChanged(pos, oldState, newState);
        });
        events.onLevelTickEnd(level -> StructureWorlds.get(level).tickEnd());
        events.onChunkLoad((level, chunk) -> {
            StructureWorld w = StructureWorlds.getIfPresent(level);
            if (w != null) w.onChunkLoad(chunk.getPos());
        });
        events.onChunkUnload((level, chunk) -> {
            StructureWorld w = StructureWorlds.getIfPresent(level);
            if (w != null) w.onChunkUnload(chunk.getPos());
        });
        events.onLevelUnload(StructureWorlds::unload);
        events.onServerStopped(server -> StructureWorlds.clear());
    }
}
