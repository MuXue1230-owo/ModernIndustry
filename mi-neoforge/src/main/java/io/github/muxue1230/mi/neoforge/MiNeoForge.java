package io.github.muxue1230.mi.neoforge;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiCommon;
import io.github.muxue1230.mi.machines.logic.PressQuality;
import io.github.muxue1230.mi.machines.logic.ProductionQuality;
import io.github.muxue1230.mi.machines.power.ServiceProfile;
import io.github.muxue1230.mi.material.MaterialCatalogue;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.platform.PlatformEvents;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.InterModComms;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.event.lifecycle.InterModProcessEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** MI Core 的 NeoForge 入口：绑定平台层、初始化通用代码，把 NeoForge 事件转发给 {@link PlatformEvents}。 */
@Mod(MiConstants.MOD_ID)
public final class MiNeoForge {
    public MiNeoForge(IEventBus modBus, ModContainer container) {
        NeoForgePlatform.bindModBus(modBus);
        MiCommon.init();
        registerDevFixtures(modBus);
        // 交直流电网的额定频率（主规格 4.6）：创建世界时在「游戏规则」里设 50 或 60 Hz
        io.github.muxue1230.mi.machines.power.GridSync.FREQUENCY_RULE = net.minecraft.world.level.GameRules.register("miGridFrequency",
                net.minecraft.world.level.GameRules.Category.MISC, net.minecraft.world.level.GameRules.IntegerValue.create(50));
        MiCapabilities.register(modBus);
        modBus.addListener(InterModProcessEvent.class, event ->
                InterModComms.getMessages(MiConstants.MOD_ID, key -> key.equals(PressQuality.CHANNEL)
                                || key.equals(ProductionQuality.CHANNEL) || key.equals(ServiceProfile.CHANNEL)
                                || key.equals("mi_physics:bulk_density/v1"))
                        .filter(message -> PressQuality.ADDON.equals(message.senderModId()))
                        .forEach(message -> {
                            Object sender = message.messageSupplier().get();
                            switch (message.method()) {
                                case PressQuality.CHANNEL -> PressQuality.install(sender);
                                case ProductionQuality.CHANNEL -> ProductionQuality.install(sender);
                                case ServiceProfile.CHANNEL -> ServiceProfile.install(sender);
                                case "mi_physics:bulk_density/v1" -> shareDensities(sender);
                            }
                        }));

        container.registerConfig(ModConfig.Type.SERVER, MiNeoForgeConfig.SPEC);
        container.registerConfig(ModConfig.Type.CLIENT, MiNeoForgeClientConfig.SPEC);
        container.registerConfig(ModConfig.Type.STARTUP, io.github.muxue1230.mi.neoforge.compat.MiCompat.SPEC, "mi-common.toml");
        io.github.muxue1230.mi.neoforge.compat.MiCompat.initAdapters(modBus);
        modBus.addListener(net.neoforged.neoforge.event.AddPackFindersEvent.class,
                io.github.muxue1230.mi.neoforge.compat.balance.CompatBalance::onAddPackFinders);
        modBus.addListener(net.neoforged.neoforge.event.AddPackFindersEvent.class, MiNeoForge::onAddExamplePack);
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class,
                e -> io.github.muxue1230.mi.neoforge.compat.balance.CompatBalance.onServerStarted(e.getServer()));
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            NeoForge.EVENT_BUS.addListener(io.github.muxue1230.mi.neoforge.compat.balance.CreateWorldHook::onInit);
            NeoForge.EVENT_BUS.addListener(io.github.muxue1230.mi.neoforge.compat.balance.CreateWorldHook::onRender);
        }
        modBus.addListener(net.neoforged.neoforge.registries.RegisterEvent.class, MiRemap::onRegister);
        modBus.addListener(ModConfigEvent.Loading.class, e -> {
            MiNeoForgeConfig.apply(e.getConfig());
            MiNeoForgeClientConfig.apply(e.getConfig());
        });
        modBus.addListener(ModConfigEvent.Reloading.class, e -> {
            MiNeoForgeConfig.apply(e.getConfig());
            MiNeoForgeClientConfig.apply(e.getConfig());
        });

        PlatformEvents events = MiPlatform.get().events();
        io.github.muxue1230.mi.neoforge.compat.UnificationLoader.registerNetwork();
        modBus.addListener(FMLCommonSetupEvent.class, e -> e.enqueueWork(() -> {
            io.github.muxue1230.mi.neoforge.compat.MiCompat.unifyOutputs();
            events.fireCommonSetup();
        }));

        IEventBus bus = NeoForge.EVENT_BUS;
        bus.addListener(LevelTickEvent.Pre.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl) events.fireLevelTickStart(sl);
        });
        bus.addListener(LevelTickEvent.Post.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl) events.fireLevelTickEnd(sl);
        });
        bus.addListener(ChunkEvent.Load.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl) events.fireChunkLoad(sl, e.getChunk());
        });
        bus.addListener(ChunkEvent.Unload.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl) events.fireChunkUnload(sl, e.getChunk());
        });
        bus.addListener(LevelEvent.Unload.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl) events.fireLevelUnload(sl);
        });
        bus.addListener(net.neoforged.neoforge.event.RegisterCommandsEvent.class, e -> MiCommands.register(e.getDispatcher()));
        bus.addListener(ServerStartedEvent.class, e -> events.fireServerStarted(e.getServer()));
        bus.addListener(ServerTickEvent.Post.class, e -> events.fireServerTickEnd(e.getServer()));
        bus.addListener(ServerStoppedEvent.class, e -> events.fireServerStopped(e.getServer()));
        bus.addListener(AddReloadListenerEvent.class, e -> {
            events.serverReloadListeners().values().forEach(e::addListener);
            io.github.muxue1230.mi.neoforge.compat.UnificationLoader.onAddReloadListener(e);
        });
        bus.addListener(net.neoforged.neoforge.event.OnDatapackSyncEvent.class,
                io.github.muxue1230.mi.neoforge.compat.UnificationLoader::onDatapackSync);
        bus.addListener(net.neoforged.neoforge.event.village.VillagerTradesEvent.class, MiTrades::onTrades);

        bus.addListener(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock.class, MemberInteraction::onRightClick);
        MemberStatus.register();
        MiBlockChangeHook.install(events);

        // 环境工程（主规格 8.9）：污染对作物、繁殖的影响，植树加速衰减，废渣丢在地上入土
        bus.addListener(net.neoforged.neoforge.event.level.block.CropGrowEvent.Pre.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl && e.getResult() != net.neoforged.neoforge.event.level.block.CropGrowEvent.Pre.Result.DO_NOT_GROW
                    && events.fireCropGrowVeto(sl, e.getPos())) {
                e.setResult(net.neoforged.neoforge.event.level.block.CropGrowEvent.Pre.Result.DO_NOT_GROW);
            }
        });
        bus.addListener(net.neoforged.neoforge.event.entity.living.BabyEntitySpawnEvent.class, e -> {
            if (!e.isCanceled() && e.getParentA().level() instanceof ServerLevel sl && events.fireBreedVeto(sl, e.getParentA().blockPosition())) {
                e.setCanceled(true);
            }
        });
        bus.addListener(net.neoforged.bus.api.EventPriority.LOWEST, false, net.neoforged.neoforge.event.level.BlockGrowFeatureEvent.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl && e.getFeature() != null) events.fireTreeGrow(sl, e.getPos());
        });
        bus.addListener(net.neoforged.bus.api.EventPriority.LOWEST, net.neoforged.neoforge.event.entity.item.ItemExpireEvent.class, e -> {
            if (e.getExtraLife() <= 0 && e.getEntity().level() instanceof ServerLevel sl) events.fireItemExpire(sl, e.getEntity());
        });
    }

    /** 注册默认关闭的内置示例程序数据包 mi_examples（规格 §3.4.4 / D10，PackSource.FEATURE）。 */
    private static void onAddExamplePack(net.neoforged.neoforge.event.AddPackFindersEvent event) {
        if (event.getPackType() != net.minecraft.server.packs.PackType.SERVER_DATA) return;
        event.addPackFinders(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(MiConstants.MOD_ID, "packs/mi_examples"),
                net.minecraft.server.packs.PackType.SERVER_DATA,
                net.minecraft.network.chat.Component.translatable("mi.pack.mi_examples"),
                net.minecraft.server.packs.repository.PackSource.FEATURE,
                false,
                net.minecraft.server.packs.repository.Pack.Position.TOP);
    }

    /** Immutable table shared once, rather than calling into Core for every moving block. */
    @SuppressWarnings("unchecked")
    private static void shareDensities(Object receiver) {
        if (receiver instanceof java.util.function.Consumer<?> consumer) {
            var densities = new java.util.HashMap<net.minecraft.resources.ResourceLocation, Integer>();
            for (var key : net.minecraft.core.registries.BuiltInRegistries.BLOCK.keySet()) {
                var profile = MaterialCatalogue.lookup(key);
                if (profile != null && key.getNamespace().equals(MiConstants.MOD_ID)) densities.put(key, profile.density());
            }
            ((java.util.function.Consumer<java.util.Map<net.minecraft.resources.ResourceLocation, Integer>>) consumer)
                    .accept(java.util.Map.copyOf(densities));
        }
    }

    /**
     * 开发环境的游戏测试夹具（模拟衍生模组注册控制器）。gametest 包不进发布的 jar（见 mi-neoforge/build.gradle），
     * 所以这里只按名字反射调用，字节码里不出现对那个类的引用；生产环境或类不存在时直接跳过（issue #4）。
     */
    private static void registerDevFixtures(IEventBus modBus) {
        if (net.neoforged.fml.loading.FMLEnvironment.production) return;
        Class<?> fixture;
        try {
            fixture = Class.forName("io.github.muxue1230.mi.neoforge.gametest.ThirdPartyControllerFixture");
        } catch (ClassNotFoundException e) {
            return;
        }
        try {
            fixture.getMethod("register", IEventBus.class).invoke(null, modBus);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("游戏测试夹具注册失败", e);
        }
    }
}
