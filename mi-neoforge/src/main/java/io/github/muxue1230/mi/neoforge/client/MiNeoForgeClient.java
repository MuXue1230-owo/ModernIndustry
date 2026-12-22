package io.github.muxue1230.mi.neoforge.client;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.material.MiMaterials;
import io.github.muxue1230.mi.machines.power.LineBlock;
import io.github.muxue1230.mi.machines.power.ServiceProfile;
import io.github.muxue1230.mi.machines.power.ServiceUnit;
import io.github.muxue1230.mi.material.MaterialCatalogue;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.material.item.MaterialItem;
import io.github.muxue1230.mi.neoforge.NeoForgeFluidAccess;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

/** Client-only sign-in, tooltips and rendering. */
@EventBusSubscriber(modid = MiConstants.MOD_ID, value = Dist.CLIENT)
public final class MiNeoForgeClient {
    private MiNeoForgeClient() {}

    private static String number(String pattern, double value) {
        return String.format(java.util.Locale.ROOT, pattern, value);
    }

    /** Local chat only. Respawns and dimension changes do not fire LoggingIn. */
    @SubscribeEvent
    public static void welcome(ClientPlayerNetworkEvent.LoggingIn event) {
        boolean guides = ModList.get().isLoaded("patchouli");
        var message = Component.empty()
                .append(Component.translatable("mi.welcome").withStyle(ChatFormatting.GOLD))
                .append("\n")
                .append(Component.translatable(guides ? "mi.welcome.primer" : "mi.welcome.patchouli")
                        .withStyle(guides ? ChatFormatting.GREEN : ChatFormatting.AQUA));
        event.getPlayer().displayClientMessage(message, false);
    }

    /**
     * 中间物品的手写说明：语言文件里有 {@code item.mi.<名字>.desc} 就在名称下面加灰字，
     * 文本里的 {@code \n} 分成多行（说明由 tools/item_notes.py 写入）。
     */
    @SubscribeEvent
    public static void itemNoteTooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent event) {
        if (event.getItemStack().isEmpty()) return;
        ResourceLocation id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem());
        if (!MiConstants.MOD_ID.equals(id.getNamespace())) return;
        String key = "item." + id.getNamespace() + "." + id.getPath() + ".desc";
        if (!net.minecraft.client.resources.language.I18n.exists(key)) return;
        var lines = event.getToolTip();
        int at = Math.min(1, lines.size());
        for (String line : net.minecraft.client.resources.language.I18n.get(key).split("\n")) {
            lines.add(at++, net.minecraft.network.chat.Component.literal(line).withStyle(net.minecraft.ChatFormatting.GRAY));
        }
    }

    @SubscribeEvent
    public static void engineeringTooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent event) {
        var stack = event.getItemStack();
        var sheet = MaterialCatalogue.effective(stack);
        if (sheet == null) return;
        var lines = event.getToolTip();
        int band = MiDataComponents.workmanship(stack);
        if (stack.has(MiDataComponents.WORKMANSHIP.get())) {
            lines.add(Component.translatable(band == 0 ? "mi.quality.second" : "mi.quality.grade", band)
                    .withStyle(band == 0 ? ChatFormatting.RED : ChatFormatting.GREEN));
        }
        if (!net.minecraft.client.gui.screens.Screen.hasShiftDown()) {
            if (MiConstants.MOD_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace())) {
                lines.add(Component.translatable("mi.quality.hint").withStyle(ChatFormatting.DARK_GRAY));
            }
            return;
        }
        double ratedHours = 0;
        if (ServiceProfile.enabled() && stack.getItem() instanceof net.minecraft.world.item.BlockItem item) {
            var design = ServiceProfile.design(item.getBlock());
            if (design != null) {
                var unit = new ServiceUnit(design);
                unit.place(stack);
                var part = MaterialCatalogue.lookup(unit.stock());
                if (part != null && unit.rating() != null) {
                    sheet = part.effective(unit.grade(), unit.treatment());
                    if (unit.fitted()) ratedHours = unit.ratedHours();
                    lines.add(Component.translatable("mi.service.part_tooltip", unit.label()).withStyle(ChatFormatting.GOLD));
                    long tick = event.getEntity() == null ? 0 : event.getEntity().level().getGameTime();
                    if (item.getBlock() instanceof LineBlock line && line.tier() != null) {
                        lines.add(Component.translatable("mi.service.cable_tooltip",
                                number("%.4f", unit.resistance(line.ohmPerBlock(), tick) * 1000)).withStyle(ChatFormatting.YELLOW));
                    } else {
                        var percent = number("%.2f", unit.efficiency(1, tick) * 100);
                        boolean torque = design.role() == ServiceProfile.Role.GEARBOX || design.role() == ServiceProfile.Role.SHAFT;
                        lines.add((torque ? Component.translatable("mi.service.eff_tooltip", percent)
                                : Component.translatable("mi.service.rating_tooltip", percent,
                                number("%.1f", design.watts() * unit.throughput(tick) / 1000))).withStyle(ChatFormatting.YELLOW));
                        if (torque || design.role() == ServiceProfile.Role.MOTOR) {
                            lines.add(Component.translatable("mi.service.torque_tooltip",
                                    number("%.0f", unit.torque(0, tick))).withStyle(ChatFormatting.YELLOW));
                        }
                    }
                    if (unit.fitted()) lines.add(Component.translatable("mi.service.residual",
                            number("%.2f", unit.remaining() * 100), number("%.1f", unit.temperature(tick)))
                            .withStyle(unit.unavailable(tick) ? ChatFormatting.RED : ChatFormatting.GRAY));
                }
                lines.add(Component.translatable("mi.service.use." + design.role().name().toLowerCase(java.util.Locale.ROOT))
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
        }
        lines.add(Component.translatable("mi.quality.body", Component.translatable(sheet.translation()),
                sheet.density()).withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable("mi.quality.specific_heat", sheet.heatCapacity()).withStyle(ChatFormatting.GRAY));
        if (sheet.strength() > 0) {
            lines.add(Component.translatable("mi.quality.solid", sheet.strength(), sheet.toughness(),
                    sheet.hardness()).withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.translatable("mi.quality.thermal",
                java.math.BigDecimal.valueOf(sheet.thermal()).setScale(4, java.math.RoundingMode.HALF_UP)
                        .stripTrailingZeros().toPlainString()).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("mi.quality.electrical", sheet.conductivity()).withStyle(ChatFormatting.GRAY));
        if (sheet.solidusC() != 0) lines.add(Component.translatable("mi.quality.melt", sheet.solidusC())
                .withStyle(ChatFormatting.GRAY));
        if (sheet.boilingC() != 0) lines.add(Component.translatable("mi.quality.boil", sheet.boilingC())
                .withStyle(ChatFormatting.GRAY));
        if (ratedHours > 0) lines.add(Component.translatable("mi.service.hours_tooltip",
                number("%.2f", ratedHours)).withStyle(ChatFormatting.YELLOW));
        else if (band < 8) lines.add(Component.translatable("mi.quality.life",
                Math.round(100 * MiDataComponents.serviceFactor(band))).withStyle(ChatFormatting.YELLOW));
    }

    /** 热处理过的件：提示热处理状态、硬度等级变化和寿命倍数。 */
    @SubscribeEvent
    public static void heatTreatmentTooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent event) {
        int t = io.github.muxue1230.mi.core.registry.MiDataComponents.treatment(event.getItemStack());
        if (t == 0) return;
        event.getToolTip().add(net.minecraft.network.chat.Component.translatable("mi.tooltip.heat_treatment",
                net.minecraft.network.chat.Component.translatable("mi.heat_treatment." + t)).withStyle(net.minecraft.ChatFormatting.GOLD));
        int shift = io.github.muxue1230.mi.core.registry.MiDataComponents.hardnessShift(t);
        event.getToolTip().add(net.minecraft.network.chat.Component.translatable("mi.tooltip.hardness_shift",
                        (shift > 0 ? "+" : "") + shift,
                        String.format(java.util.Locale.ROOT, "%.2f", io.github.muxue1230.mi.core.registry.MiDataComponents.lifeFactor(event.getItemStack())).replaceAll("0+$", "").replaceAll("\\.$", ""))
                .withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    /** MI 的流体共用原版水的灰度贴图，按流体颜色着色。 */
    @SubscribeEvent
    public static void fluidExtensions(RegisterClientExtensionsEvent event) {
        ResourceLocation still = ResourceLocation.withDefaultNamespace("block/water_still");
        ResourceLocation flow = ResourceLocation.withDefaultNamespace("block/water_flow");
        for (var h : NeoForgeFluidAccess.handles()) {
            int color = h.spec().color();
            event.registerFluidType(new IClientFluidTypeExtensions() {
                @Override public ResourceLocation getStillTexture() { return still; }
                @Override public ResourceLocation getFlowingTexture() { return flow; }
                @Override public int getTintColor() { return color; }
            }, NeoForgeFluidAccess.type(h));
        }
    }

    @SubscribeEvent
    public static void clientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        io.github.muxue1230.mi.machines.gui.client.MiClientGui.init();
        BlueprintRenderer.init();
        MatrixTexture.init();
        io.github.muxue1230.mi.platform.MiPlatform.get().setClientHandler(io.github.muxue1230.mi.neoforge.MemberStatus.Reply.TYPE,
                io.github.muxue1230.mi.neoforge.MemberStatus::accept);
        if (net.neoforged.fml.ModList.get().isLoaded("ponder")) io.github.muxue1230.mi.neoforge.compat.ponder.MiPonderPlugin.init();
    }

    @SubscribeEvent
    public static void screens(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent event) {
        io.github.muxue1230.mi.machines.gui.client.MiClientGui.registerScreens(new io.github.muxue1230.mi.machines.gui.client.MiClientGui.ScreenSink() {
            @Override
            public <M extends net.minecraft.world.inventory.AbstractContainerMenu, S extends net.minecraft.client.gui.screens.Screen & net.minecraft.client.gui.screens.inventory.MenuAccess<M>> void register(
                    net.minecraft.world.inventory.MenuType<? extends M> type, io.github.muxue1230.mi.machines.gui.client.MiClientGui.ScreenFactory<M, S> ctor) {
                event.<M, S>register(type, ctor::create);
            }
        });
    }

    @SubscribeEvent
    public static void renderers(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(io.github.muxue1230.mi.machines.MiTransport.CONVEYOR_BLOCK_ENTITY.get(), ctx -> new TransportRenderers.Conveyor());
        event.registerBlockEntityRenderer(io.github.muxue1230.mi.machines.MiTransport.ARM_BLOCK_ENTITY.get(), ctx -> new TransportRenderers.Arm());
        event.registerBlockEntityRenderer(io.github.muxue1230.mi.machines.MiPower.SHAFT_BLOCK_ENTITY.get(), ctx -> new ShaftRenderer());
        event.registerBlockEntityRenderer(io.github.muxue1230.mi.machines.MiControl.DOT_MATRIX_BLOCK_ENTITY.get(), ctx -> new MatrixRenderer());
        KineticRenderers.register(event);
    }

    @SubscribeEvent
    public static void extraModels(net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional event) {
        event.register(TransportRenderers.ARM_HEAD);
        event.register(ShaftRenderer.ROD);
        KineticRenderers.MODELS_READY.run();
        KineticRenderer.MODELS.forEach(event::register);
    }

    /** 成型外壳换成连接纹理模型。 */
    @SubscribeEvent
    public static void connectedCasings(net.neoforged.neoforge.client.event.ModelEvent.ModifyBakingResult event) {
        ConnectedCasingModel.wrap(event.getModels(), event.getTextureGetter());
    }

    @SubscribeEvent
    public static void itemColors(RegisterColorHandlersEvent.Item event) {
        Item[] items = MiMaterials.items().values().stream()
                .flatMap(m -> m.values().stream())
                .map(ref -> (Item) ref.get())
                .toArray(Item[]::new);
        event.register((stack, tintIndex) -> tintIndex == 0 && stack.getItem() instanceof MaterialItem mi
                ? 0xFF000000 | mi.color() : 0xFFFFFFFF, items);
    }
}
