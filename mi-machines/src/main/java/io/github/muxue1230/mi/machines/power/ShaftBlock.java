package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.machines.MiPower;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * 传动轴：方块模型只画静止的轴承卡箍，轴身由客户端渲染器按网络转速整根转动。
 * 转速由 {@link LineNetworks} 在求解时写进方块实体并同步到客户端（变化超过 5% 才同步）。
 */
public class ShaftBlock extends LineBlock implements EntityBlock {
    public ShaftBlock(Properties properties) {
        super(properties, EnergyMedium.MECHANICAL, null, 0);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ShaftBlockEntity(pos, state);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    public static class ShaftBlockEntity extends ServiceEntity {
        private float rpm;
        /** 客户端：停转时轴停在的角度（度），再转起来从这里接着转。 */
        public float clientAngle;
        public float clientRpm;
        public long clientSince;

        public ShaftBlockEntity(BlockPos pos, BlockState state) {
            super(MiPower.SHAFT_BLOCK_ENTITY.get(), pos, state);
        }

        public float rpm() {
            return rpm;
        }

        /** 服务端：写入网络转速，变化明显时同步给客户端。 */
        void showRpm(double value) {
            float v = (float) Math.max(0, value);
            boolean changed = (v == 0) != (rpm == 0) || Math.abs(v - rpm) > rpm * 0.05f;
            if (!changed || level == null) return;
            rpm = v;
            BlockState s = getBlockState();
            level.sendBlockUpdated(worldPosition, s, s, Block.UPDATE_CLIENTS);
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = new CompoundTag();
            tag.putFloat("rpm", rpm);
            return tag;
        }

        @Override
        public @Nullable Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        /** 客户端收到同步数据（区块加载和 sendBlockUpdated 都走这里）。 */
        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.contains("rpm")) setClientRpm(tag.getFloat("rpm"));
        }

        /** 客户端：换转速前先把到现在为止转过的角度记下，角度连续。 */
        private void setClientRpm(float v) {
            // 刚加载、还没转过：用全局相位（同一根轴各节对齐）；之后换速时接着当前角度转（同一网络同一 tick 收到，仍对齐）
            if (level != null && (clientRpm != 0 || clientAngle != 0)) {
                clientAngle = angleAt(level.getGameTime(), 0);
                clientSince = level.getGameTime();
            }
            rpm = v;
            clientRpm = v;
        }

        /** 每 tick 转过的角度；上限 22.5°（轴是四方的，再快就看着像倒转）。 */
        public static float degreesPerTick(float rpm) {
            return Math.min(22.5f, rpm * 360f / 60f / 20f);
        }

        public float angleAt(long gameTime, float partial) {
            return (clientAngle + (gameTime - clientSince + partial) * degreesPerTick(clientRpm)) % 360f;
        }
    }
}
