package io.github.muxue1230.mi.api.multiblock;

import io.github.muxue1230.mi.api.capability.CapabilitySet;
import io.github.muxue1230.mi.api.machine.MachineStatus;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

/** 框架交给 {@link StructureLogic} 的运行环境（多方块框架 6.3）。 */
public interface StructureContext {
    ServerLevel level();

    BlockPos controllerPos();

    ResourceLocation structureId();

    /** 模块化结构每种段的实际次数之和（单段类型时即段数 n）。固定结构为 0。 */
    int segmentCount();

    /** 结构最终能力集 = 定义固有能力 ⊕ 模块能力。 */
    CapabilitySet capabilities();

    /** 结构定义中的 parameters（产能、温度上限等平衡参数）。 */
    CompoundTag parameters();

    List<PortInfo> ports();

    List<PortInfo> ports(PortType type, PortRole role);

    long gameTime();

    MachineStatus status();

    ReasonCode reason();

    /** 有工艺在进行。 */
    void running();

    /** 没有可做的工艺：框架会降低本结构的调度频率，直到被唤醒。 */
    void idle();

    /** 缺料、出料满、缺能等可自动恢复的阻塞。 */
    void blocked(ReasonCode reason);

    /** 需要人工处理的故障。 */
    void fault(ReasonCode reason);

    /** 维修完成，解除故障（之后由逻辑重新报告运行 / 空闲 / 阻塞）。 */
    void clearFault();

    /** 设置成员方块的 active 外观（点亮窗口等），不触发邻居更新。 */
    void setActive(boolean active);

    /** 标记业务状态已改变，需要保存。 */
    void markDirty();

    /**
     * 已成型结构里有多少个成员是这种方块（例如储罐壁里的保温层）。逐个读方块状态，适合在成型时调用一次后缓存。
     *
     * @since 0.3.0
     */
    @org.jetbrains.annotations.ApiStatus.Experimental
    default int memberCount(net.minecraft.world.level.block.Block block) {
        return 0;
    }

    /**
     * 让设施进入停机状态（例如开始停机检修换件）。
     * @since 0.7.0
     */
    @org.jetbrains.annotations.ApiStatus.Experimental
    default void turnOff(ReasonCode reason) {}

    /**
     * 从停机状态恢复开机（例如检修完毕恢复运行）。
     * @since 0.7.0
     */
    @org.jetbrains.annotations.ApiStatus.Experimental
    default void turnOn() {}
}
