package io.github.muxue1230.mi.neoforge;

import io.github.muxue1230.mi.platform.FluidHandle;
import io.github.muxue1230.mi.platform.FluidSpec;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.platform.Transfer;
import io.github.muxue1230.mi.platform.ModResourceVisitor;
import io.github.muxue1230.mi.platform.PlatformEvents;
import io.github.muxue1230.mi.platform.Registrar;
import io.github.muxue1230.mi.platform.RegistryRef;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.language.IModFileInfo;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** {@link MiPlatform} 的 NeoForge 实现。通过 META-INF/services 被发现。 */
public final class NeoForgePlatform implements MiPlatform {
    private static IEventBus modBus;
    private final PlatformEvents events = new PlatformEvents();
    private final Transfer transfer = new NeoForgeTransfer();

    /** 必须在 MI 通用代码初始化前调用。 */
    static void bindModBus(IEventBus bus) {
        modBus = bus;
        NeoForgeNetwork.bind(bus);
    }

    @Override
    public String loaderName() {
        return "neoforge";
    }

    @Override
    public boolean isPhysicalClient() {
        return FMLEnvironment.dist.isClient();
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return !FMLEnvironment.production;
    }

    @Override
    public boolean isModLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }

    @Override
    public Path configDir() {
        return FMLPaths.CONFIGDIR.get();
    }

    @Override
    public <T> Registrar<T> registrar(ResourceKey<? extends Registry<T>> registry, String namespace) {
        DeferredRegister<T> dr = DeferredRegister.create(registry, namespace);
        dr.register(Objects.requireNonNull(modBus, "MI 的 NeoForge 模组总线尚未绑定"));
        return new NeoRegistrar<>(dr);
    }

    @Override
    public void scanModData(String directory, ModResourceVisitor visitor) {
        for (IModFileInfo info : ModList.get().getModFiles()) {
            String modId = info.getMods().isEmpty() ? info.getFile().getFileName() : info.getMods().getFirst().getModId();
            Path dataRoot = info.getFile().findResource("data");
            if (!Files.isDirectory(dataRoot)) continue;
            try (Stream<Path> namespaces = Files.list(dataRoot)) {
                for (Path nsDir : (Iterable<Path>) namespaces::iterator) {
                    Path dir = nsDir.resolve(directory);
                    if (!Files.isDirectory(dir)) continue;
                    String ns = nsDir.getFileName().toString().replace("/", "");
                    try (Stream<Path> files = Files.walk(dir)) {
                        for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".json"))::iterator) {
                            String rel = dir.relativize(file).toString().replace('\\', '/');
                            ResourceLocation id = ResourceLocation.tryBuild(ns, rel.substring(0, rel.length() - ".json".length()));
                            if (id != null) visitor.visit(modId, id, () -> Files.newInputStream(file));
                        }
                    }
                }
            } catch (IOException e) {
                throw new RuntimeException("扫描模组 " + modId + " 的 data/*/" + directory + " 失败", e);
            }
        }
    }

    @Override
    public <T extends BlockEntity> BlockEntityType<T> createBlockEntityType(BiFunction<BlockPos, BlockState, T> factory, Block... validBlocks) {
        //noinspection DataFlowIssue
        return BlockEntityType.Builder.<T>of(factory::apply, validBlocks).build(null);
    }

    @Override
    public FluidHandle registerFluid(String namespace, FluidSpec spec) {
        return NeoForgeFluids.register(namespace, spec, Objects.requireNonNull(modBus, "MI 的 NeoForge 模组总线尚未绑定"));
    }

    @Override
    public Transfer transfer() {
        return transfer;
    }

    @Override
    public PlatformEvents events() {
        return events;
    }

    @Override
    public <M extends net.minecraft.world.inventory.AbstractContainerMenu> net.minecraft.world.inventory.MenuType<M> createMenuType(MenuFactory<M> factory) {
        return net.neoforged.neoforge.common.extensions.IMenuTypeExtension.create(factory::create);
    }

    @Override
    public void openMenu(net.minecraft.server.level.ServerPlayer player, net.minecraft.world.MenuProvider provider,
                         java.util.function.Consumer<net.minecraft.network.RegistryFriendlyByteBuf> extra) {
        player.openMenu(provider, extra);
    }

    @Override
    public <T extends net.minecraft.network.protocol.common.custom.CustomPacketPayload> void registerClientbound(
            net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<T> type,
            net.minecraft.network.codec.StreamCodec<? super net.minecraft.network.RegistryFriendlyByteBuf, T> codec) {
        NeoForgeNetwork.clientbound(type, codec);
    }

    @Override
    public <T extends net.minecraft.network.protocol.common.custom.CustomPacketPayload> void setClientHandler(
            net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<T> type, java.util.function.Consumer<T> handler) {
        NeoForgeNetwork.clientHandler(type, handler);
    }

    @Override
    public <T extends net.minecraft.network.protocol.common.custom.CustomPacketPayload> void registerServerbound(
            net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<T> type,
            net.minecraft.network.codec.StreamCodec<? super net.minecraft.network.RegistryFriendlyByteBuf, T> codec,
            java.util.function.BiConsumer<T, net.minecraft.server.level.ServerPlayer> handler) {
        NeoForgeNetwork.serverbound(type, codec, handler);
    }

    @Override
    public void sendToPlayer(net.minecraft.server.level.ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        // 没装本模组的客户端（或测试用的假玩家）没有这个频道：不发
        if (player instanceof net.neoforged.neoforge.common.util.FakePlayer || !player.connection.hasChannel(payload)) return;
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, payload);
    }

    @Override
    public void sendToServer(net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(payload);
    }

    @Override
    public FluidSprite fluidSprite(net.minecraft.world.level.material.Fluid fluid) {
        var ext = net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions.of(fluid);
        return new FluidSprite(ext.getStillTexture(), ext.getTintColor());
    }

    @Override
    public net.minecraft.network.chat.Component fluidName(net.minecraft.world.level.material.Fluid fluid) {
        return fluid.getFluidType().getDescription();
    }

    @Override
    public boolean placeFactoryBlock(net.minecraft.server.level.ServerPlayer player, BlockPos pos, BlockState state) {
        var level = player.serverLevel();
        if (player.isSpectator() || !player.mayBuild() || !level.isLoaded(pos) || level.isOutsideBuildHeight(pos)
                || !level.getWorldBorder().isWithinBounds(pos) || !level.mayInteract(player, pos)
                || !level.isEmptyBlock(pos) || !state.canSurvive(level, pos)) return false;
        var snapshot = net.neoforged.neoforge.common.util.BlockSnapshot.create(level.dimension(), level, pos);
        // Defer neighbour updates until the protection event accepts the placement.
        if (!level.setBlock(pos, state, Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS)) return false;
        boolean accepted = false;
        try {
            accepted = !net.neoforged.neoforge.event.EventHooks.onBlockPlace(player, snapshot, net.minecraft.core.Direction.UP);
        } finally {
            if (!accepted && level.getBlockState(pos).is(state.getBlock())) snapshot.restore(Block.UPDATE_ALL);
        }
        if (!accepted) return level.getBlockState(pos).is(state.getBlock());
        // A listener that moves or replaces the accepted block has already taken ownership of its material.
        level.sendBlockUpdated(pos, snapshot.getState(), state, Block.UPDATE_CLIENTS);
        level.updateNeighborsAt(pos, state.getBlock());
        return true;
    }

    @Override
    public boolean allowDrain(net.minecraft.server.level.ServerLevel level, BlockPos pos, com.mojang.authlib.GameProfile profile) {
        if (!level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos)) return false;
        var state = level.getBlockState(pos);
        if (!state.is(net.minecraft.world.level.block.Blocks.WATER) || !state.getFluidState().isSource()) return false;
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level, profile);
        if (!level.mayInteract(player, pos)) return false;
        var event = new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level, pos, state, player);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
        return !event.isCanceled() && level.isLoaded(pos) && level.getBlockState(pos) == state;
    }

    @Override
    public BreakResult breakBlockAsMachine(net.minecraft.server.level.ServerLevel level, BlockPos pos,
                                           com.mojang.authlib.GameProfile profile,
                                           net.minecraft.world.item.ItemStack simulatedTool) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty() || state.getDestroySpeed(level, pos) < 0 || level.getBlockEntity(pos) != null) {
            return BreakResult.SKIPPED;
        }
        var fp = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level, profile);
        var event = new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level, pos, state, fp);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
        if (event.isCanceled()) return BreakResult.DENIED;
        List<net.minecraft.world.item.ItemStack> drops = Block.getDrops(state, level, pos, null, fp, simulatedTool);
        level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        return new BreakResult(BreakStatus.BROKEN, drops);
    }

    private static final class NeoRegistrar<T> implements Registrar<T> {
        private final DeferredRegister<T> register;
        private final List<Ref<T, ? extends T>> entries = new ArrayList<>();

        NeoRegistrar(DeferredRegister<T> register) {
            this.register = register;
        }

        @Override
        public String namespace() {
            return register.getNamespace();
        }

        @Override
        public <R extends T> RegistryRef<R> register(String path, Supplier<R> factory) {
            Ref<T, R> ref = new Ref<>(register.register(path, factory));
            entries.add(ref);
            return ref;
        }

        @Override
        public Collection<? extends RegistryRef<? extends T>> entries() {
            return Collections.unmodifiableList(entries);
        }
    }

    private record Ref<T, R extends T>(DeferredHolder<T, R> deferred) implements RegistryRef<R> {
        @Override public R get() { return deferred.get(); }
        @Override public ResourceLocation id() { return deferred.getId(); }
        @Override public boolean isBound() { return deferred.isBound(); }
        @Override public net.minecraft.core.Holder<? super R> holder() { return deferred; }
    }
}
