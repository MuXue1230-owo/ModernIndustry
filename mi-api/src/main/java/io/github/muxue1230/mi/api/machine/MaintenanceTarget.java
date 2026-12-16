package io.github.muxue1230.mi.api.machine;

import io.github.muxue1230.mi.api.multiblock.StructureContext;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 支持经维护口（{@code mi:maintenance}）自动更换易损件的设施逻辑接口（0.7.0 新增）。
 * 衍生模组的设施实现本接口即可接入 MI 维护口、PLC {@code <part>.replace := 1}、
 * 基础控制器 {@code REPLACE} 以及工厂中控 {@code CALL("mi:maintain")}。
 */
@ApiStatus.Experimental
public interface MaintenanceTarget {
    int STATUS_IDLE = 0;
    int STATUS_SWAPPING = 1;
    int STATUS_MISSING_SPARES = 2;
    int STATUS_REJECTED = 3;

    /** 本设施可维护的部件 ID 列表（如 {@code jaw_plate}、{@code lining}、{@code blades}、{@code roll}）。 */
    List<String> maintenanceParts();

    /** 判定物品是否可作为指定部件的备件放入维护口（含热处理等组件校验）。 */
    boolean acceptsSpare(String part, ItemStack stack);

    /** 判定物品是否可作为本设施任意部件的备件放入维护口。 */
    default boolean acceptsAnySpare(ItemStack stack) {
        for (String p : maintenanceParts()) {
            if (acceptsSpare(p, stack)) return true;
        }
        return false;
    }

    /** 指定部件单次更换所需备件数量（可随结构段数变化）。 */
    int spareCount(StructureContext ctx, String part);

    /**
     * 检查当前是否满足换件前置条件（如停机、降温、降速、未在换件）。
     * @return 满足返回 {@code null}；否则返回简短拒绝原因（语言键或原因码）
     */
    @Nullable String canStartMaintenance(StructureContext ctx, String part);

    /**
     * 请求从维护口开始更换指定部件。
     * @param preferredItem 可选，指定替代件物品 ID，{@code null} 表示自动挑选可用备件
     * @return {@link #STATUS_SWAPPING}（已开始/完成）、{@link #STATUS_MISSING_SPARES}（缺件）或 {@link #STATUS_REJECTED}（被拒）
     */
    int requestMaintenance(StructureContext ctx, String part, @Nullable ResourceLocation preferredItem);

    /** 最近一次维护状态（0 无 / 1 换件中 / 2 缺件 / 3 被拒）。 */
    default int maintenanceStatus() {
        return STATUS_IDLE;
    }
}
