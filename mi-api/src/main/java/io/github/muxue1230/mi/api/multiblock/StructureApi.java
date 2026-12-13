package io.github.muxue1230.mi.api.multiblock;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.function.Supplier;

/** 多方块框架对外入口，经 {@link io.github.muxue1230.mi.api.MiApi#structures()} 获取。 */
public interface StructureApi {
    /** 把结构 ID 绑定到业务逻辑工厂；结构本身在数据包里定义。优先级高于 JSON 中的 logic 字段。 */
    void bindLogic(ResourceLocation structureId, StructureLogicFactory factory);

    /** 注册一种可在结构 JSON 的 {@code logic} 字段中引用的通用逻辑类型。 */
    void registerLogicType(ResourceLocation logicType, StructureLogicFactory factory);

    /** 添加结构事件监听器（成型、失效、拆除）。 */
    void addListener(StructureListener listener);

    /**
     * 新建一个多方块控制器方块，和 MI 自己的控制器是同一个类：扳手右键结构里任意一格都会成型或报错（控制器之外的成员也算）、
     * 未成型时空手右键控制器不开界面只报状态、装了 Jade 时对着任意成员都显示结构状态、加段后重新成型、
     * 成员被拆时失效（INVALIDATED）、区块卸载时挂起（SUSPENDED）、定义被删时只取不存（ORPHANED）、
     * 拆控制器时 {@link DropSink} 分批掉落，都和 MI 的设施一样。
     *
     * <p>在自己的方块注册里调用，例如
     * {@code BLOCKS.register("rack_controller", () -> MiApi.structures().newController(props))}，
     * 再把同一个注册项交给 {@link #trackController}。结构 JSON（{@code data/<ns>/mi/structure/*.json}）的
     * {@code controller} 字段写这个方块的 id。方块带 {@code facing}、{@code formed}、{@code active} 三个属性，
     * 方块状态和模型由衍生模组自己提供。
     *
     * @since 0.5.0
     */
    @org.jetbrains.annotations.ApiStatus.Experimental
    Block newController(BlockBehaviour.Properties properties);

    /**
     * 登记一个用 {@link #newController} 建的控制器，让它能持有 MI 的控制器方块实体。
     * 必须在方块实体类型注册之前调用，也就是在模组构造期（注册事件之前）。
     * 取出的方块不是 {@link #newController} 建的时，注册方块实体类型时抛出 {@link IllegalStateException}。
     *
     * @since 0.5.0
     */
    @org.jetbrains.annotations.ApiStatus.Experimental
    void trackController(Supplier<? extends Block> controller);
}
