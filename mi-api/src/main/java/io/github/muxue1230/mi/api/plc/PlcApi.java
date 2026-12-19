package io.github.muxue1230.mi.api.plc;

import io.github.muxue1230.mi.api.unit.Units;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.ApiStatus;

import java.util.Collection;
import java.util.Optional;

/**
 * PLC 指令注册表与预算参数。由 {@code MiApi.plc()} 取得。扫描周期与每周期预算是服务端配置项，
 * 指令实现按这里读取，不要写死。
 */
@ApiStatus.Experimental
public interface PlcApi {
    /** 注册指令；同 id 重复注册抛出 IllegalStateException。 */
    void registerCommand(PlcCommand command);

    /** Register a mailbox command with argument types, its ISA fee and the kind of world effect. */
    default void registerCall(PlcCommand command) { registerCommand(command); }

    Optional<PlcCommand> command(ResourceLocation id);

    Collection<PlcCommand> commands();

    /** 扫描周期（tick），默认 10。 */
    int scanPeriodTicks();

    /** 每台 PLC 每扫描周期的预算单位，默认 1024。 */
    int budgetPerScan();

    /** 库存类查询的计费：扫描的槽位 / 库位数 ÷ 64，向上取整，至少 1。 */
    static int inventoryCost(long slotsScanned) {
        return (int) Math.max(1, Math.min(Integer.MAX_VALUE, Units.standardStacks(slotsScanned)));
    }
}
