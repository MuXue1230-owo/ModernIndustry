package io.github.muxue1230.mi.core.config;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * 现代工业方块实体的「纯配置」读写契约（设计规格 §3.7 / M6）：
 * <p>只导出/导入可分享的配置（标签、配方、目标温度、阀门开度、过滤物品 ID、程序正文与绑定表等），
 * 严禁包含任何运行态或实物资产（容器物品、流体缓冲、能量缓冲、磨损值、ROM/RAM/CPU 物品实体、海晶格栅、轧辊物品等），
 * 彻底杜绝蓝图 / Create 原理图 / 结构方块复制物品。</p>
 */
public interface MiConfigurable {
    /** 标记当前 NBT 仅包含配置数据；{@code loadAdditional} 见到此键时应转调 {@link #readConfig}。 */
    String CONFIG_ONLY_KEY = "mi_config_only";

    void writeConfig(CompoundTag tag, HolderLookup.Provider registries);

    void readConfig(CompoundTag tag, HolderLookup.Provider registries);

    /** 导出标准安全配置 NBT（含方块实体 {@code id} 与 {@code mi_config_only: true}）。 */
    static CompoundTag exportSafe(BlockEntity be, HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        if (!(be instanceof MiConfigurable cfg)) return tag;
        ResourceLocation id = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType());
        if (id != null) tag.putString("id", id.toString());
        tag.putBoolean(CONFIG_ONLY_KEY, true);
        cfg.writeConfig(tag, registries);
        return tag;
    }

    /** 给配置 NBT 里的 {@code label} 与 PLC/控制器 {@code bindings} 目标加上统一前缀（M6/M7）。 */
    static CompoundTag withLabelPrefix(CompoundTag src, String prefix) {
        CompoundTag out = src.copy();
        if (prefix == null || prefix.isEmpty()) return out;
        if (out.contains("label")) {
            String lbl = out.getString("label");
            if (!lbl.isEmpty() && !lbl.startsWith(prefix)) {
                out.putString("label", prefix + lbl);
            }
        }
        if (out.contains("bindings", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            CompoundTag b = out.getCompound("bindings");
            CompoundTag nb = new CompoundTag();
            for (String k : b.getAllKeys()) {
                String v = b.getString(k);
                nb.putString(k, v.isEmpty() || v.startsWith(prefix) ? v : prefix + v);
            }
            out.put("bindings", nb);
        }
        return out;
    }
}
