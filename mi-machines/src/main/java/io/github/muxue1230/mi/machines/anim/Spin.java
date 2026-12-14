package io.github.muxue1230.mi.machines.anim;

/**
 * 客户端的转动相位：换转速时从当前角度接着转，不跳角。
 * 方块实体各带一个；渲染器每帧把目标转速交给 {@link #set}，再用 {@link #angle} 取角度。
 */
public final class Spin {
    /** 同步给客户端的转速放在更新数据的这个键里；更新数据只有这一个键时只更新动画，不碰存档字段。 */
    public static final String SYNC_KEY = "mi_anim";

    public static net.minecraft.nbt.CompoundTag syncTag(float rpm) {
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putFloat(SYNC_KEY, rpm);
        return tag;
    }

    /** 是不是只带动画数据的同步包（客户端 loadAdditional 里先判断，是就只读动画值）：所有键都以 mi_anim 开头。 */
    public static boolean isSync(net.minecraft.nbt.CompoundTag tag) {
        if (!tag.contains(SYNC_KEY)) return false;
        for (String k : tag.getAllKeys()) if (!k.startsWith(SYNC_KEY)) return false;
        return true;
    }

    private float rpm;
    private float cap = Float.MAX_VALUE;
    private double angle;
    private long since;
    private boolean started;

    /** 设目标转速（rpm，可为负表示反转）；cap 是每 tick 最多转几度（轮子对称，转太快看着像倒转）。 */
    public void set(long gameTime, float target, float maxDegPerTick) {
        if (started && target == rpm && maxDegPerTick == cap) return;
        if (started) {
            angle = raw(gameTime, 0);
        } else {
            started = true;
            // 同一处的多个方块从同一相位起转
            angle = 0;
        }
        since = gameTime;
        rpm = target;
        cap = maxDegPerTick;
    }

    public float rpm() {
        return rpm;
    }

    /** 当前角度（度，0–360）。 */
    public float angle(long gameTime, float partial) {
        return (float) (((raw(gameTime, partial) % 360) + 360) % 360);
    }

    private double raw(long gameTime, float partial) {
        return angle + (gameTime - since + partial) * degreesPerTick(rpm, cap);
    }

    /** 每 tick 转过的角度，按 cap 封顶（保留正负）。 */
    public static float degreesPerTick(float rpm, float cap) {
        float d = rpm * 360f / 60f / 20f;
        return Math.max(-cap, Math.min(cap, d));
    }

    /** 服务端：转速变化够明显才同步给客户端（启停、换向、变化超过 5%）。 */
    public static boolean worthSending(float old, float neu) {
        if ((old == 0) != (neu == 0)) return true;
        if (Math.signum(old) != Math.signum(neu)) return true;
        return Math.abs(neu - old) > Math.abs(old) * 0.05f;
    }
}
