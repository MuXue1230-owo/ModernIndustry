package io.github.muxue1230.mi.machines.control;

import io.github.muxue1230.mi.core.config.MiConfigurable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.List;

/**
 * 配置复制器（设计规格 §3.7 / M6）：
 * <ul>
 *   <li>潜行右键（或空工具右键）任意实现 {@link MiConfigurable} 的设备：抄写纯配置（不含物品、流体、电量、磨损或 ROM）；</li>
 *   <li>右键同类设备：写入纯配置；若工具经铁砧改名或设置了前缀，自动给标签与 PLC 绑定加上该前缀。</li>
 * </ul>
 */
public class ConfigCopierItem extends Item {
    private static final String KEY_CONFIG = "mi_copied_config";
    private static final String KEY_TYPE = "mi_copied_type";
    private static final String KEY_PREFIX = "mi_copy_prefix";

    public ConfigCopierItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    public static void setPrefix(ItemStack stack, String prefix) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> {
            if (prefix == null || prefix.isEmpty()) t.remove(KEY_PREFIX);
            else t.putString(KEY_PREFIX, prefix);
        });
    }

    public static String prefix(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data != null) {
            String p = data.copyTag().getString(KEY_PREFIX);
            if (!p.isEmpty()) return p;
        }
        if (stack.has(DataComponents.CUSTOM_NAME)) {
            return stack.getHoverName().getString().trim();
        }
        return "";
    }

    public static boolean hasCopied(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains(KEY_CONFIG);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockEntity be = level.getBlockEntity(ctx.getClickedPos());
        if (!(be instanceof MiConfigurable cfg)) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;

        Player player = ctx.getPlayer();
        ItemStack stack = ctx.getItemInHand();
        // 不同设施控制器、PLC 与工厂中控等会共用方块实体类型，以实际方块区分配置。
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock());
        String typeStr = blockId.toString();

        if ((player != null && player.isShiftKeyDown()) || !hasCopied(stack)) {
            CompoundTag exported = MiConfigurable.exportSafe(be, level.registryAccess());
            CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> {
                t.put(KEY_CONFIG, exported);
                t.putString(KEY_TYPE, typeStr);
            });
            if (player != null) {
                player.displayClientMessage(Component.translatable("mi.config_copier.copied", typeStr), true);
            }
            return InteractionResult.CONSUME;
        }

        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag root = data.copyTag();
        String savedType = root.getString(KEY_TYPE);
        if (!savedType.equals(typeStr)) {
            if (player != null) {
                player.displayClientMessage(Component.translatable("mi.config_copier.mismatch", savedType, typeStr).withStyle(ChatFormatting.RED), true);
            }
            return InteractionResult.CONSUME;
        }

        CompoundTag toApply = MiConfigurable.withLabelPrefix(root.getCompound(KEY_CONFIG), prefix(stack));
        cfg.readConfig(toApply, level.registryAccess());
        be.setChanged();
        if (player != null) {
            player.displayClientMessage(Component.translatable("mi.config_copier.applied"), true);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.copyTag().contains(KEY_CONFIG)) {
            tooltip.add(Component.translatable("mi.config_copier.empty").withStyle(ChatFormatting.GRAY));
        } else {
            tooltip.add(Component.translatable("mi.config_copier.stored", data.copyTag().getString(KEY_TYPE)).withStyle(ChatFormatting.AQUA));
        }
        String p = prefix(stack);
        if (!p.isEmpty()) {
            tooltip.add(Component.translatable("mi.config_copier.prefix", p).withStyle(ChatFormatting.GOLD));
        }
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return hasCopied(stack);
    }
}
