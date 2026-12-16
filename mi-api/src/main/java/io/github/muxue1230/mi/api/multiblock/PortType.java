package io.github.muxue1230.mi.api.multiblock;

import com.mojang.serialization.Codec;
import io.github.muxue1230.mi.api.MiConstants;
import net.minecraft.resources.ResourceLocation;

/**
 * 端口类型。Core 内置物品、流体、能源、机械轴、热、数据、连接口；衍生模组可新增（如推进剂口）。
 * 结构 JSON 中用短名（{@code item}）表示 mi 命名空间的类型。
 */
public record PortType(ResourceLocation id) {
    public static final Codec<PortType> CODEC = Codec.STRING.xmap(PortType::parse, PortType::shortName);

    public static final PortType ITEM = of("item");
    public static final PortType FLUID = of("fluid");
    public static final PortType ENERGY = of("energy");
    public static final PortType SHAFT = of("shaft");
    public static final PortType HEAT = of("heat");
    public static final PortType DATA = of("data");
    public static final PortType LINK = of("link");
    /** 维护口：备件仓与旧件槽，供自动换件使用（0.7.0 新增）。 */
    public static final PortType MAINTENANCE = of("maintenance");

    public static PortType of(String path) {
        return new PortType(MiConstants.id(path));
    }

    public static PortType parse(String s) {
        return new PortType(s.indexOf(':') >= 0 ? ResourceLocation.parse(s) : MiConstants.id(s));
    }

    public String shortName() {
        return MiConstants.MOD_ID.equals(id.getNamespace()) ? id.getPath() : id.toString();
    }
}
