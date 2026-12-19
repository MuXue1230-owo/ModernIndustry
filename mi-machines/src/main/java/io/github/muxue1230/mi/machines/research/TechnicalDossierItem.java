package io.github.muxue1230.mi.machines.research;

import io.github.muxue1230.mi.core.registry.MiDataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * 技术资料由逆向工程实验室实体验证通过后写出，带研究主题 {@code mi:research_topic}。
 * 是一批高科技配方的不消耗输入（像模具一样放在设施里）；在装配工位可以用纸、墨囊和高级控制板复印。
 */
public class TechnicalDossierItem extends Item {
    public TechnicalDossierItem(Properties properties) {
        super(properties);
    }

    public static ItemStack of(net.minecraft.world.item.Item item, ResourceLocation topic) {
        ItemStack s = new ItemStack(item);
        s.set(MiDataComponents.RESEARCH_TOPIC.get(), topic);
        return s;
    }

    @Override
    public Component getName(ItemStack stack) {
        ResourceLocation topic = stack.get(MiDataComponents.RESEARCH_TOPIC.get());
        if (topic == null) return super.getName(stack);
        return Component.translatable("item.mi.technical_dossier.topic",
                Component.translatableWithFallback(ResearchTopics.nameKey(topic), topic.toString()));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        ResourceLocation topic = stack.get(MiDataComponents.RESEARCH_TOPIC.get());
        if (topic == null) {
            tooltip.add(Component.translatable("item.mi.technical_dossier.blank").withStyle(ChatFormatting.GRAY));
            return;
        }
        tooltip.add(Component.translatableWithFallback(ResearchTopics.nameKey(topic) + ".desc", "").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.mi.technical_dossier.hint").withStyle(ChatFormatting.DARK_AQUA));
    }
}
