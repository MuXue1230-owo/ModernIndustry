package io.github.muxue1230.mi.platform;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.file.Path;
import java.util.function.BiFunction;
import java.util.ServiceLoader;

/**
 * 加载器抽象（主规格 7.1 mi-platform）。通用模块只通过它接触加载器：注册、事件、资源扫描、配置目录。
 * 首发只有 NeoForge 实现（mi-neoforge），二期加 Fabric 实现。实现通过 {@link ServiceLoader} 发现。
 */
public interface MiPlatform {
    static MiPlatform get() {
        return Holder.INSTANCE;
    }

    /** 例如 "neoforge"。 */
    String loaderName();

    boolean isPhysicalClient();

    boolean isDevelopmentEnvironment();

    boolean isModLoaded(String modId);

    Path configDir();

    /** 为指定命名空间创建一个延迟注册器。注册在加载器的注册阶段统一完成。 */
    <T> Registrar<T> registrar(ResourceKey<? extends Registry<T>> registry, String namespace);

    /**
     * 启动阶段（注册表冻结前）扫描所有已加载模组的资源：{@code data/<ns>/<directory>/**.json}。
     * 用于必须在注册前确定的数据，例如决定自动生成哪些物品的材料定义。
     */
    void scanModData(String directory, ModResourceVisitor visitor);

    /** 创建方块实体类型（原版的工厂接口不公开，由平台实现代为构造）。 */
    <T extends BlockEntity> BlockEntityType<T> createBlockEntityType(BiFunction<BlockPos, BlockState, T> factory, Block... validBlocks);

    /**
     * 注册一种流体（源、流动、流体类型；液体另有方块与桶）。必须在模组构造阶段调用。
     * 方块与桶的模型、贴图由平台的客户端部分处理。
     */
    FluidHandle registerFluid(String namespace, FluidSpec spec);

    /** 与相邻方块交换物品和流体。 */
    Transfer transfer();

    /** 平台无关的事件总线；平台实现负责在合适的时机触发。 */
    PlatformEvents events();

    // ---------------- 界面与网络 ----------------

    /** 菜单工厂：客户端打开界面时由服务端附带的数据构造菜单。 */
    interface MenuFactory<M extends net.minecraft.world.inventory.AbstractContainerMenu> {
        M create(int containerId, net.minecraft.world.entity.player.Inventory inventory, net.minecraft.network.RegistryFriendlyByteBuf extra);
    }

    /** 创建能附带额外数据的菜单类型（注册仍走 {@link #registrar}）。 */
    <M extends net.minecraft.world.inventory.AbstractContainerMenu> net.minecraft.world.inventory.MenuType<M> createMenuType(MenuFactory<M> factory);

    /** 给玩家打开菜单，extra 写入的数据会传给客户端的 {@link MenuFactory}。 */
    void openMenu(net.minecraft.server.level.ServerPlayer player, net.minecraft.world.MenuProvider provider,
                  java.util.function.Consumer<net.minecraft.network.RegistryFriendlyByteBuf> extra);

    /**
     * 注册服务端 → 客户端的数据包。必须在模组构造阶段调用；客户端处理器用 {@link #setClientHandler} 在客户端初始化时设置，
     * 处理器在主线程执行。
     */
    <T extends net.minecraft.network.protocol.common.custom.CustomPacketPayload> void registerClientbound(
            net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<T> type,
            net.minecraft.network.codec.StreamCodec<? super net.minecraft.network.RegistryFriendlyByteBuf, T> codec);

    <T extends net.minecraft.network.protocol.common.custom.CustomPacketPayload> void setClientHandler(
            net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<T> type, java.util.function.Consumer<T> handler);

    /** 注册客户端 → 服务端的数据包，处理器在服务端主线程执行。 */
    <T extends net.minecraft.network.protocol.common.custom.CustomPacketPayload> void registerServerbound(
            net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<T> type,
            net.minecraft.network.codec.StreamCodec<? super net.minecraft.network.RegistryFriendlyByteBuf, T> codec,
            java.util.function.BiConsumer<T, net.minecraft.server.level.ServerPlayer> handler);

    void sendToPlayer(net.minecraft.server.level.ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload);

    void sendToServer(net.minecraft.network.protocol.common.custom.CustomPacketPayload payload);

    /** 客户端：流体的静止贴图（方块图集里的精灵 id）和着色 ARGB，用于界面里画流体。 */
    record FluidSprite(net.minecraft.resources.ResourceLocation texture, int tint) {}

    FluidSprite fluidSprite(net.minecraft.world.level.material.Fluid fluid);

    /** 流体的显示名。 */
    net.minecraft.network.chat.Component fluidName(net.minecraft.world.level.material.Fluid fluid);

    /** Place a fresh building block through the loader's protection event. False means the material may be returned. */
    default boolean placeFactoryBlock(net.minecraft.server.level.ServerPlayer player, BlockPos pos, BlockState state) {
        return false;
    }

    /** 排水只请求权限。调用方在事件后须重新确认水源、能量和接收端再提交。 */
    default boolean allowDrain(net.minecraft.server.level.ServerLevel level, BlockPos pos,
                               com.mojang.authlib.GameProfile profile) {
        return false;
    }

    /** 机器（假玩家）破坏方块的结果。 */
    enum BreakStatus { BROKEN, DENIED, SKIPPED }

    record BreakResult(BreakStatus status, java.util.List<net.minecraft.world.item.ItemStack> drops) {
        public static final BreakResult DENIED = new BreakResult(BreakStatus.DENIED, java.util.List.of());
        public static final BreakResult SKIPPED = new BreakResult(BreakStatus.SKIPPED, java.util.List.of());
    }

    /**
     * 以指定假玩家身份触发破坏事件并采集方块掉落（不生成世界掉落物实体，避免实体卡顿）。
     * 若被领地/权限模组取消事件则返回 {@link BreakResult#DENIED}；不可破坏或有方块实体返回 {@link BreakResult#SKIPPED}。
     */
    default BreakResult breakBlockAsMachine(net.minecraft.server.level.ServerLevel level, BlockPos pos,
                                            com.mojang.authlib.GameProfile profile,
                                            net.minecraft.world.item.ItemStack simulatedTool) {
        return BreakResult.SKIPPED;
    }

    final class Holder {
        private static final MiPlatform INSTANCE = ServiceLoader.load(MiPlatform.class, MiPlatform.class.getClassLoader())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("找不到 MiPlatform 实现：请确认安装的是对应加载器的 MI 版本"));

        private Holder() {}
    }
}
