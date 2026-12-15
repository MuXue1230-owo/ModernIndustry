package io.github.muxue1230.mi.multiblock.block;

/**
 * 标记接口：成员方块带 {@code horizontal_axis} 属性，结构成型时框架把它对到控制器朝向所在的水平轴
 * （机组沿控制器前后方向延伸，如汽轮机的转子级）。改动和 formed / active 一样只通知客户端、不触发复验。
 */
public interface AxisAlignedMember {
}
