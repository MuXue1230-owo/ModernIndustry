package io.github.muxue1230.mi.neoforge.compat.balance;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.neoforge.compat.MiCompat;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.AddPackFindersEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

/**
 * 兼容的平衡方式（主规格 7.7 已定三档），按模组分别选，记录在世界启用的数据包里：
 * <ul>
 * <li>原始数值：不启用 MI 的平衡包，对方模组按自己的数值运行；</li>
 * <li>MI 平衡：启用内置数据包 {@code mod/mi:compat/<模组>_balanced}，按 MI 资源曲线覆盖对方的配方与数值（不改对方文件）；</li>
 * <li>自定义：启用标记包 {@code mod/mi:compat/<模组>_custom}；世界第一次启动时把 MI 平衡包复制成存档里可编辑的
 * {@code datapacks/mi_custom_<模组>}，删掉它就回到 MI 平衡的数值。</li>
 * </ul>
 * 创建世界时在「Industrial Continuum 兼容」界面里选；开世界后也可以用 /datapack enable|disable 切换。
 */
public final class CompatBalance {
    public enum Tier {
        NATIVE, BALANCED, CUSTOM;

        public Component label() {
            return Component.translatable("mi.compat.tier." + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    private CompatBalance() {}

    public static String balancedId(String modId) {
        return "mod/" + MiConstants.MOD_ID + ":compat/" + modId + "_balanced";
    }

    public static String customId(String modId) {
        return "mod/" + MiConstants.MOD_ID + ":compat/" + modId + "_custom";
    }

    public static String customFolder(String modId) {
        return "mi_custom_" + modId;
    }

    /** 由已启用的数据包推出某个模组当前的平衡方式。 */
    public static Tier tierOf(String modId, Collection<String> enabledPacks) {
        if (enabledPacks.contains(customId(modId))) return Tier.CUSTOM;
        if (enabledPacks.contains(balancedId(modId))) return Tier.BALANCED;
        return Tier.NATIVE;
    }

    /** 按选择改写启用的数据包列表（保留其余包与顺序）。 */
    public static List<String> applyTier(String modId, Tier tier, List<String> enabledPacks) {
        List<String> out = new ArrayList<>(enabledPacks);
        out.remove(balancedId(modId));
        out.remove(customId(modId));
        if (tier == Tier.BALANCED) out.add(balancedId(modId));
        if (tier == Tier.CUSTOM) out.add(customId(modId));
        return out;
    }

    /** 注册内置的平衡包与自定义标记包（对方模组装了且确有平衡内容才有）。MI 平衡包默认启用：新世界默认 MI 平衡。 */
    public static void onAddPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.SERVER_DATA) return;
        for (MiCompat.Adapter a : MiCompat.balanceAdapters()) {
            if (!hasPack(a.modId() + "_balanced")) continue;
            String name = a.displayName();
            event.addPackFinders(ResourceLocation.fromNamespaceAndPath(MiConstants.MOD_ID, "compat/" + a.modId() + "_balanced"),
                    PackType.SERVER_DATA, Component.translatable("mi.compat.pack.balanced", name), PackSource.DEFAULT, false, Pack.Position.TOP);
            event.addPackFinders(ResourceLocation.fromNamespaceAndPath(MiConstants.MOD_ID, "compat/" + a.modId() + "_custom"),
                    PackType.SERVER_DATA, Component.translatable("mi.compat.pack.custom", name), PackSource.FEATURE, false, Pack.Position.TOP);
        }
        // 条件数据映射包：仅在安装了 Create: Liquid Fuel 时挂载，避免未装时 NeoForge DataMapLoader 报未知 DataMap 警告
        if (ModList.get().isLoaded("createliquidfuel") && hasPack("createliquidfuel_data")) {
            event.addPackFinders(ResourceLocation.fromNamespaceAndPath(MiConstants.MOD_ID, "compat/createliquidfuel_data"),
                    PackType.SERVER_DATA, Component.literal("InCon Create: Liquid Fuel"), PackSource.BUILT_IN, true, Pack.Position.TOP);
        }
    }

    public static boolean hasPack(String name) {
        var file = ModList.get().getModFileById(MiConstants.MOD_ID);
        if (file == null) return false;
        Path root = file.getFile().findResource("compat", name);
        if (!Files.exists(root.resolve("pack.mcmeta"))) return false;
        Path dataDir = root.resolve("data");
        if (!Files.isDirectory(dataDir)) return false;
        try (Stream<Path> walk = Files.walk(dataDir)) {
            return walk.anyMatch(Files::isRegularFile);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * 世界启动后：选了「自定义」但存档里还没有可编辑的包时，把 MI 平衡包复制过去并启用，然后重载数据包。
     */
    public static void onServerStarted(MinecraftServer server) {
        var repo = server.getPackRepository();
        Collection<String> selected = repo.getSelectedIds();
        List<String> added = new ArrayList<>();
        Path packs = server.getWorldPath(LevelResource.DATAPACK_DIR);
        for (MiCompat.Adapter a : MiCompat.balanceAdapters()) {
            if (tierOf(a.modId(), selected) != Tier.CUSTOM) continue;
            Path target = packs.resolve(customFolder(a.modId()));
            if (Files.exists(target)) continue;
            var file = ModList.get().getModFileById(MiConstants.MOD_ID);
            if (file == null) continue;
            Path source = file.getFile().findResource("compat", a.modId() + "_balanced");
            try {
                copyTree(source, target);
                Files.writeString(target.resolve("README.txt"), """
                        Custom balance for %1$s (Industrial Continuum). Edit the files under data/ freely.
                        Delete this folder to go back to the InCon Balanced numbers.
                        Industrial Continuum · %1$s 的自定义数值：data/ 下的文件可以随意改；删掉整个文件夹就恢复 InCon 平衡的数值。
                        """.formatted(a.displayName()));
                added.add("file/" + customFolder(a.modId()));
            } catch (IOException e) {
                MiCore.LOGGER.warn("复制 {} 的自定义平衡包失败：{}", a.modId(), e.getMessage());
            }
        }
        if (added.isEmpty()) return;
        repo.reload();
        List<String> ids = new ArrayList<>(selected);
        ids.addAll(added);
        server.reloadResources(ids).exceptionally(t -> {
            MiCore.LOGGER.warn("启用自定义平衡包失败：{}", t.getMessage());
            return null;
        });
    }

    private static void copyTree(Path source, Path target) throws IOException {
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path p : walk.toList()) {
                Path rel = source.relativize(p);
                Path dst = target.resolve(rel.toString());
                if (Files.isDirectory(p)) Files.createDirectories(dst);
                else Files.copy(p, dst);
            }
        }
    }
}
