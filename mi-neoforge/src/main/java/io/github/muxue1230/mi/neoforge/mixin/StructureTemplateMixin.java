package io.github.muxue1230.mi.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.config.MiConfigurable;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 仅在原版结构模板采集 MI 方块时替换存档 NBT。区块保存、其他模组和原版方块沿用原路径。 */
@Mixin(StructureTemplate.class)
public abstract class StructureTemplateMixin {
    @WrapOperation(method = "fillFromWorld", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/BlockEntity;saveWithId(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;"))
    private @Nullable CompoundTag mi$captureConfig(BlockEntity be, HolderLookup.Provider registries, Operation<CompoundTag> original) {
        var type = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType());
        if (type == null || !MiConstants.MOD_ID.equals(type.getNamespace())) return original.call(be, registries);
        // 无配置的端口等只记录方块状态，避免把库存和能源写入模板。
        return be instanceof MiConfigurable ? MiConfigurable.exportSafe(be, registries) : null;
    }
}
