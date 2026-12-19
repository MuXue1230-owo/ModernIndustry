package io.github.muxue1230.mi.neoforge.client;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.material.MiMaterials;
import io.github.muxue1230.mi.material.item.MaterialItem;
import io.github.muxue1230.mi.neoforge.NeoForgeFluidAccess;
import net.minecraft.ChatFormatting;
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
                        String.format(java.util.Locale.ROOT, "%.2f", io.github.muxue1230.mi.core.registry.MiDataComponents.lifeFactor(t)).replaceAll("0+$", "").replaceAll("\\.$", ""))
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
        DevGuiCheck.init();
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
