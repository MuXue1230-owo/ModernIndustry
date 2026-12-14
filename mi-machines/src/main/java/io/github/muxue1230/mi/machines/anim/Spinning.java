package io.github.muxue1230.mi.machines.anim;

/** 有转动部件的方块实体：渲染器从这里拿相位和目标转速。 */
public interface Spinning {
    /** 客户端相位（每个方块实体一个）。 */
    Spin spin();

    /** 客户端：现在该转多快（rpm，负数反转，0 停）。 */
    float animRpm();
}
