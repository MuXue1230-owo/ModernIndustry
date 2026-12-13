package io.github.muxue1230.mi.machines.env;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import io.github.muxue1230.mi.core.registry.MiRegistries;
import io.github.muxue1230.mi.multiblock.block.FluidSpills;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.platform.PlatformEvents;
import io.github.muxue1230.mi.platform.RegistryRef;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

import java.util.function.Supplier;

/**
 * 环境工程（主规格 8.9）的注册与世界钩子：排放口、监测仪、改良剂，以及污染对作物、繁殖、玩家的影响，
 * 植树加速衰减，废渣丢在地上消失时入土。效果只在服务端配置 pollution.enabled 开着时生效。
 */
public final class MiEnvironment {
    public static final RegistryRef<VentBlock> CHIMNEY = block("chimney",
            () -> new VentBlock(props(), VentBlock.Kind.CHIMNEY));
    public static final RegistryRef<VentBlock> OUTFALL = block("outfall",
            () -> new VentBlock(props(), VentBlock.Kind.OUTFALL));
    public static final RegistryRef<EnvironmentMonitorBlock> ENVIRONMENT_MONITOR = block("environment_monitor",
            () -> new EnvironmentMonitorBlock(props().noOcclusion()));
    public static final RegistryRef<BlockEntityType<VentBlock.VentBlockEntity>> VENT_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("vent", () -> MiPlatform.get().createBlockEntityType(
                    VentBlock.VentBlockEntity::new, CHIMNEY.get(), OUTFALL.get()));
    public static final RegistryRef<BlockEntityType<EnvironmentMonitorBlock.MonitorBlockEntity>> MONITOR_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("environment_monitor", () -> MiPlatform.get().createBlockEntityType(
                    EnvironmentMonitorBlock.MonitorBlockEntity::new, ENVIRONMENT_MONITOR.get()));

    /** 石膏：烟气脱硫、酸性废水中和的副产，土壤改良剂的原料。 */
    public static final RegistryRef<Item> GYPSUM = item("gypsum", () -> new Item(new Item.Properties()));
    /** 污泥：水处理的残渣，送尾矿库堆存。 */
    public static final RegistryRef<Item> SLUDGE = item("sludge", () -> new Item(new Item.Properties()));
    public static final RegistryRef<Item> SOIL_CONDITIONER = item("soil_conditioner",
            () -> new SoilConditionerItem(new Item.Properties()));

    /** 作物不长的概率（按土壤、大气里较重的等级）。 */
    static final double[] CROP_STALL = {0, 0.25, 0.5, 0.8};
    /** 繁殖失败的概率（按大气、水体里较重的等级）。 */
    static final double[] BREED_FAIL = {0, 0, 0.5, 0.9};
    /** 一棵树长成：所在区块大气 -300、土壤 -50。 */
    public static final int TREE_AIR = 300;
    public static final int TREE_SOIL = 50;

    private MiEnvironment() {}

    private static BlockBehaviour.Properties props() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3f, 6f).sound(SoundType.METAL).requiresCorrectToolForDrops();
    }

    private static <B extends Block> RegistryRef<B> block(String name, Supplier<B> factory) {
        RegistryRef<B> block = MiRegistries.BLOCKS.register(name, factory);
        RegistryRef<BlockItem> item = MiRegistries.ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()));
        MiRegistries.addToCreativeTab(item);
        return block;
    }

    private static RegistryRef<Item> item(String name, Supplier<Item> factory) {
        RegistryRef<Item> ref = MiRegistries.ITEMS.register(name, factory);
        MiRegistries.addToCreativeTab(ref);
        return ref;
    }

    public static void init() {
        PlatformEvents ev = MiPlatform.get().events();
        ev.registerServerReloadListener(MiConstants.id("pollutants"), Pollutants.INSTANCE);
        MiPlatform.get().registerClientbound(WaterTintPayload.TYPE, WaterTintPayload.CODEC);
        ev.onLevelTickEnd(level -> {
            Pollution.get(level).tick(level);
            if (MiServerConfig.pollutionEnabled && level.getGameTime() % 100 == 0) affectPlayers(level);
            if (level.getGameTime() % 100 == 50) sendWaterTint(level);
        });
        ev.onCropGrow((level, pos) -> MiServerConfig.pollutionEnabled
                && roll(level, CROP_STALL[Math.max(lv(level, pos, PollutionMath.SOIL), lv(level, pos, PollutionMath.AIR))]));
        ev.onBreed((level, pos) -> MiServerConfig.pollutionEnabled
                && roll(level, BREED_FAIL[Math.max(lv(level, pos, PollutionMath.AIR), lv(level, pos, PollutionMath.WATER))]));
        ev.onTreeGrow((level, pos) -> {
            Pollution p = Pollution.get(level);
            p.reduce(pos, PollutionMath.AIR, TREE_AIR);
            p.reduce(pos, PollutionMath.SOIL, TREE_SOIL);
        });
        ev.onItemExpire((level, entity) -> {
            var stack = entity.getItem();
            int[] f = Pollutants.INSTANCE.item(stack.getItem());
            for (int m = 0; m < PollutionMath.MEDIA; m++) {
                if (f[m] > 0) Pollution.get(level).emit(level, entity.blockPosition(), m, (long) f[m] * stack.getCount());
            }
        });
        FluidSpills.setListener(MiEnvironment::spilled);
    }

    /** 设施拆除时洒出的流体：气体散进大气，有害液体渗进土壤。 */
    public static void spilled(ServerLevel level, BlockPos pos, net.minecraft.world.level.material.Fluid fluid, long amount) {
        int[] f = Pollutants.INSTANCE.fluid(fluid);
        Pollution p = Pollution.get(level);
        if (f[PollutionMath.AIR] > 0) p.emit(level, pos, PollutionMath.AIR, amount * f[PollutionMath.AIR] / 1000);
        long ground = (long) f[PollutionMath.WATER] + f[PollutionMath.SOIL];
        if (ground > 0) p.emit(level, pos, PollutionMath.SOIL, amount * ground / 1000);
    }

    private static int lv(ServerLevel level, BlockPos pos, int medium) {
        return Pollution.get(level).level(pos, medium);
    }

    private static boolean roll(ServerLevel level, double chance) {
        return chance > 0 && level.random.nextDouble() < chance;
    }

    /** 重度大气污染：虚弱 + 饥饿。 */
    static void affectPlayers(ServerLevel level) {
        Pollution p = Pollution.get(level);
        if (p.pollutedChunks() == 0) return;
        for (ServerPlayer player : level.players()) {
            if (player.isCreative() || player.isSpectator() || !player.isAlive()) continue;
            if (p.level(player.blockPosition(), PollutionMath.AIR) >= 3) {
                player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 140, 0, true, true));
                player.addEffect(new MobEffectInstance(MobEffects.HUNGER, 140, 0, true, true));
            }
        }
    }

    /** 每个玩家上次收到的水体污染快照（区块 → 等级的哈希），没变就不再发。重新登录、重生后玩家对象换了，会重发。 */
    private static final java.util.Map<ServerPlayer, Integer> SENT_TINT = new java.util.WeakHashMap<>();

    /** 水体变色：把玩家视距内水体污染达到轻度以上的区块发给客户端（主规格 8.9）。 */
    static void sendWaterTint(ServerLevel level) {
        Pollution p = Pollution.get(level);
        int radius = Math.min(16, Math.max(2, level.getServer().getPlayerList().getViewDistance()));
        for (ServerPlayer player : level.players()) {
            java.util.List<Long> chunks = new java.util.ArrayList<>();
            java.io.ByteArrayOutputStream lv = new java.io.ByteArrayOutputStream();
            int hash = level.dimension().location().hashCode();
            if (MiServerConfig.pollutionEnabled && p.pollutedChunks() > 0) {
                int pcx = player.getBlockX() >> 4, pcz = player.getBlockZ() >> 4;
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        long key = net.minecraft.world.level.ChunkPos.asLong(pcx + dx, pcz + dz);
                        int l = PollutionMath.level(p.read(key, PollutionMath.WATER));
                        if (l <= 0) continue;
                        chunks.add(key);
                        lv.write(l);
                        hash = hash * 31 + Long.hashCode(key) * 7 + l;
                    }
                }
            }
            Integer last = SENT_TINT.get(player);
            if (last != null && last == hash) continue;
            SENT_TINT.put(player, hash);
            MiPlatform.get().sendToPlayer(player, new WaterTintPayload(level.dimension().location(), chunks, lv.toByteArray()));
        }
    }
}
