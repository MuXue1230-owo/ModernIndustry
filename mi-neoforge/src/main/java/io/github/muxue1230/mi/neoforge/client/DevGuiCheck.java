package io.github.muxue1230.mi.neoforge.client;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.core.gui.GuiDevices;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.control.DataNetwork;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.multiblock.StructureRegistry;
import io.github.muxue1230.mi.multiblock.Transform;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.multiblock.definition.BlockMatcher;
import io.github.muxue1230.mi.multiblock.definition.Cell;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.io.File;
import java.util.Arrays;

/**
 * 开发用：带 {@code -Dmi.guiCheck=true} 启动客户端（gradle 任务 runGuiCheck）时，进世界后自动搭一座电解车间、
 * 放阀门和基础控制器，依次打开设施界面、设备界面、Jade 提示、JEI 配方和结构分类并截图到 run/screenshots，然后退出。
 * 正常游戏不会触发。
 */
@EventBusSubscriber(modid = MiConstants.MOD_ID, value = Dist.CLIENT)
public final class DevGuiCheck {
    private static int tick = -1;
    private static BlockPos base;

    private DevGuiCheck() {}

    @SubscribeEvent
    public static void init(FMLClientSetupEvent event) {
        if (!Boolean.getBoolean("mi.guiCheck")) return;
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> tick());
    }

    static void server(java.util.function.BiConsumer<ServerLevel, ServerPlayer> task) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayer(mc.player.getUUID());
            if (sp != null) task.accept(sp.serverLevel(), sp);
        });
    }

    static void shot(String name) {
        var mc = Minecraft.getInstance();
        try (NativeImage img = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            File dir = new File(mc.gameDirectory, "screenshots");
            dir.mkdirs();
            img.writeToFile(new File(dir, "mi_" + name + ".png"));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to capture " + name, ex);
        }
    }

    private static void tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            autoCreateWorld(mc);
            return;
        }
        if (mc.getOverlay() != null && ("plc_editor".equals(System.getenv("MI_GUICHECK_SCENE"))
                || "audio".equals(System.getenv("MI_GUICHECK_SCENE"))
                || "plc_room".equals(System.getenv("MI_GUICHECK_SCENE"))
                || "manual".equals(System.getenv("MI_GUICHECK_SCENE"))
                || "matrix_input".equals(System.getenv("MI_GUICHECK_SCENE"))
                || "matrix".equals(System.getenv("MI_GUICHECK_SCENE"))
                || "builder".equals(System.getenv("MI_GUICHECK_SCENE"))
                || "lab".equals(System.getenv("MI_GUICHECK_SCENE")))) return;
        tick++;
        mc.options.pauseOnLostFocus = false;
        String lang = System.getenv("MI_GUICHECK_LANG");  // 例如 en_us：截图前切换语言
        if (lang != null && tick == 1 && !lang.equals(mc.options.languageCode)) {
            mc.options.languageCode = lang;
            mc.getLanguageManager().setSelected(lang);
            mc.reloadResourcePacks();
        }
        if ("audio".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            DevGuiCheckAudio.tick(mc, tick);
            return;
        }
        if ("builder".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            builderScene(mc);
            return;
        }
        if ("transport".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            transportScene(mc);
            return;
        }
        if ("lab".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            labScene(mc);
            return;
        }
        if ("plc_room".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            roomScene(mc);
            return;
        }
        if ("plc_editor".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            String station = System.getenv("MI_GUICHECK_STATION_ROM");
            if (station != null) DevGuiCheckStation.run(mc, tick, java.nio.file.Path.of(station));
            else editorScene(mc);
            return;
        }
        if ("matrix_input".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            DevGuiCheckInput.tick(mc, tick);
            return;
        }
        if ("matrix".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            matrixScene(mc);
            return;
        }
        if ("plc".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            plcScene(mc);
            return;
        }
        if ("manual".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            manualScene(mc);
            return;
        }
        if ("compat".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            compatScene(mc);
            return;
        }
        if ("effects".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            effectsScene(mc);
            return;
        }
        if ("acdc".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            acdcScene(mc);
            return;
        }
        if ("factory".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            factoryScene(mc);
            return;
        }
        if ("gallery".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            galleryScene(mc);
            return;
        }
        if ("ponder".equals(System.getenv("MI_GUICHECK_SCENE"))) {
            ponderScene(mc);
            return;
        }
        switch (tick) {
            case 40 -> server((level, sp) -> {
                sp.setGameMode(GameType.CREATIVE);
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
                base = sp.blockPosition().offset(0, 0, -6);
                buildPlant(level, base);
            });
            case 100 -> server((level, sp) -> {
                if (level.getBlockEntity(base) instanceof ControllerBlockEntity be) {
                    be.tryForm(null, true);
                    ControllerBlockEntity.menuOpener.accept(sp, be);
                }
            });
            case 160 -> { shot("facility"); mc.player.closeContainer(); }
            case 180 -> server((level, sp) -> {
                BlockPos v = base.offset(4, 0, 4);
                level.setBlock(v, MiLogistics.VALVE.get().defaultBlockState(), 3);
                GuiDevices.open(sp, level.getBlockEntity(v));
            });
            case 230 -> { shot("valve"); mc.player.closeContainer(); }
            case 250 -> server((level, sp) -> {
                BlockPos c = base.offset(-4, 0, 4);
                level.setBlock(c, MiControl.BASIC_CONTROLLER.get().defaultBlockState(), 3);
                if (level.getBlockEntity(c) instanceof io.github.muxue1230.mi.machines.control.BasicControllerBlock.ControllerBE be) {
                    be.setProgram("if tank.temp > 80 then valve = 0\nif tank.temp < 60 then valve = 100\n");
                }
                GuiDevices.open(sp, level.getBlockEntity(c));
            });
            case 300 -> { shot("controller"); mc.player.closeContainer(); }
            case 302 -> server((level, sp) -> sp.teleportTo(level, base.getX() - 4.5, base.getY() + 3, base.getZ() - 5.5, -35f, 25f));
            case 316 -> shot("formed_world");
            case 320 -> server((level, sp) -> {
                // 看向控制器，让 Jade 显示
                sp.teleportTo(level, base.getX() + 0.5, base.getY(), base.getZ() - 3.5, 0f, 20f);
            });
            case 380 -> shot("jade");
            case 390 -> server((level, sp) -> {
                // 没有物品端口的设施：储罐，界面应把流体与数据排进主面板
                BlockPos t = base.offset(10, 0, 0);
                var def = StructureRegistry.INSTANCE.get(MiConstants.id("fluid_tank")).orElseThrow();
                Transform tf = new Transform(Direction.NORTH, false);
                int ports = 0;
                for (Cell c : def.layout(new int[]{1})) {
                    BlockState st = stateFor(c.matcher(), Direction.NORTH);
                    if (c.matcher() instanceof BlockMatcher.Port && ports++ < 2) {
                        st = (ports == 1 ? MiLogistics.FLUID_INPUT_PORT : MiLogistics.FLUID_OUTPUT_PORT).get().defaultBlockState();
                    }
                    level.setBlock(tf.apply(t, c.x(), c.y(), c.z()), st, 3);
                }
                sp.teleportTo(level, t.getX() + 0.5, t.getY(), t.getZ() - 3.5, 0f, 20f);
                if (level.getBlockEntity(t) instanceof ControllerBlockEntity be) {
                    be.tryForm(null, true);
                    ControllerBlockEntity.menuOpener.accept(sp, be);
                }
            });
            case 440 -> { shot("facility_compact"); mc.player.closeContainer(); }
            case 445 -> shot("tank_world");
            case 450 -> server((level, sp) -> {
                BlockPos p = base.offset(-8, 0, 0);
                sp.teleportTo(level, p.getX() + 0.5, p.getY(), p.getZ() - 3.5, 0f, 20f);
                level.setBlock(p, MiPower.WATER_PUMP.get().defaultBlockState(), 3);
                GuiDevices.open(sp, level.getBlockEntity(p));
            });
            case 490 -> { shot("pump"); mc.player.closeContainer(); }
            case 500 -> showJei(MiConstants.id("electrolysis"));
            case 540 -> shot("jei_process");
            case 550 -> showJei(MiConstants.id("machining_center"));
            case 590 -> shot("jei_machining");
            case 600 -> showJei(null);
            case 640 -> shot("jei_structure");
            case 700 -> shot("jei_structure2");
            case 720 -> mc.stop();
            default -> {}
        }
    }

    /** 只截传送带与机械臂动画（环境变量 MI_GUICHECK_SCENE=transport）。 */
    private static void transportScene(Minecraft mc) {
        switch (tick) {
            case 40 -> server((level, sp) -> {
                sp.setGameMode(GameType.CREATIVE);
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
                base = sp.blockPosition().offset(0, 0, -5);
                var conveyor = io.github.muxue1230.mi.machines.MiTransport.CONVEYOR.get().defaultBlockState()
                        .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
                // 一条朝东的传送带，西端箱子由机械臂往带上放物品
                for (int i = 0; i < 6; i++) level.setBlock(base.offset(i, 0, 0), conveyor, 3);
                BlockPos arm = base.offset(-1, 0, 0);
                level.setBlock(arm, io.github.muxue1230.mi.machines.MiTransport.ROBOTIC_ARM.get().defaultBlockState()
                        .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), 3);
                level.setBlock(base.offset(-2, 0, 0), Blocks.CHEST.defaultBlockState(), 3);
                if (level.getBlockEntity(base.offset(-2, 0, 0)) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest) {
                    for (int i = 0; i < 27; i++) chest.setItem(i, new ItemStack(i % 2 == 0 ? net.minecraft.world.item.Items.IRON_INGOT : net.minecraft.world.item.Items.COPPER_INGOT, 1));
                }
                level.setBlock(arm.below(), MiPower.LV_CABLE.get().defaultBlockState(), 3);
                level.setBlock(arm.below(2), MiPower.CREATIVE_GENERATOR.get().defaultBlockState(), 3);
                level.setBlock(base.offset(6, 0, 0), io.github.muxue1230.mi.machines.MiTransport.FUNNEL.get().defaultBlockState()
                        .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, Direction.EAST), 3);
                level.setBlock(base.offset(7, 0, 0), Blocks.CHEST.defaultBlockState(), 3);
                sp.teleportTo(level, base.getX() + 2.5, base.getY() + 2.2, base.getZ() + 4.5, 180f, 35f);
            });
            case 120 -> shot("transport_1");
            case 124 -> shot("transport_2");
            case 128 -> shot("transport_3");
            case 131 -> shot("transport_4");
            case 160 -> mc.stop();
            default -> {}
        }
    }

    /** Exercise the builder tabs and dynamic pump controls without re-opening either menu. */
    private static void builderScene(Minecraft mc) {
        mc.getToasts().clear();
        switch (tick) {
            case 35 -> server((level, sp) -> {
                sp.setGameMode(GameType.CREATIVE);
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
                base = new BlockPos(24, 245, 24);
                sp.teleportTo(level, base.getX() + 2, base.getY() + 2, base.getZ() + 5.5, 180, 32);
            });
            case 62 -> server((level, sp) -> {
                var src = base.north(5);
                var blocks = java.util.List.of(MiPower.WATER_PUMP.get(), MiControl.DATA_CABLE.get(),
                        MiControl.PLC.get(), Blocks.GLASS, MiPower.LV_CABLE.get(), Blocks.BARREL);
                for (int z = -5; z <= 3; z++) for (int x = 0; x < 6; x++)
                    level.setBlock(base.offset(x, 0, z), Blocks.AIR.defaultBlockState(), 3);
                level.setBlock(base.below(), Blocks.AIR.defaultBlockState(), 3);
                level.setBlock(base.below(), Blocks.BARREL.defaultBlockState(), 3);
                level.setBlock(base, MiControl.FACTORY_BUILDER.get().defaultBlockState(), 3);
                var box = (net.minecraft.world.Container) level.getBlockEntity(base.below());
                for (int i = 0; i < blocks.size(); i++) {
                    level.setBlock(src.east(i), blocks.get(i).defaultBlockState(), 3);
                    if (i != 1) box.setItem(i, new ItemStack(blocks.get(i)));
                }
                var plc = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(src.east(2));
                plc.setItem(plc.mainRomSlot(), new ItemStack(MiItems.ROM_1.get()));
                plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_1.get()));
                plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_2.get()));
                plc.setRunning(false);
                plc.writeProgramToRom("n := 1;");
                var builder = (io.github.muxue1230.mi.machines.blueprint.FactoryBuilderBlock.Builder) level.getBlockEntity(base);
                sp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(MiItems.FACTORY_BLUEPRINT.get()));
                builder.loadPlan(sp, io.github.muxue1230.mi.machines.blueprint.FactoryPlan.survey(level, sp, src, src.east(5)), "B_");
            });
            case 90 -> shot("builder_preview");
            case 96 -> server((level, sp) -> GuiDevices.open(sp, level.getBlockEntity(base)));
            case 122 -> shot("builder");
            case 126 -> press(mc, Component.translatable("mi.factory.layout").getString());
            case 133 -> press(mc, Component.translatable("mi.factory.shell").getString());
            case 150 -> shot("builder_layout");
            case 153 -> press(mc, Component.translatable("mi.factory.materials").getString());
            case 164 -> shot("builder_parts");
            case 166 -> press(mc, Component.translatable("mi.factory.page", 1, 2).getString());
            case 181 -> shot("builder_parts_next");
            case 185 -> press(mc, Component.translatable("mi.factory.work").getString());
            case 189 -> server((level, sp) -> ((net.minecraft.world.Container) level.getBlockEntity(base.below()))
                    .setItem(1, new ItemStack(MiControl.DATA_CABLE.get())));
            case 195 -> press(mc, Component.translatable("mi.factory.start").getString());
            case 224 -> shot("builder_done");
            case 230 -> server((level, sp) -> {
                var b = (io.github.muxue1230.mi.machines.blueprint.FactoryBuilderBlock.Builder) level.getBlockEntity(base);
                System.out.println("[mi-guicheck] builder " + b.status() + " placed=" + b.placed() + " pending=" + b.pending());
                GuiDevices.open(sp, level.getBlockEntity(base.south()));
            });
            case 258 -> press(mc, Component.translatable("mi.drain.supply").getString());
            case 274 -> press(mc, Component.translatable("mi.drain.arm").getString());
            case 295 -> shot("builder_pump");
            case 303 -> mc.stop();
            default -> {}
        }
    }

    /** Exercise the real lab menu, paid trials and all ten subject tabs. */
    private static void labScene(Minecraft mc) {
        mc.getToasts().clear();
        var screen = mc.screen;
        int w = Math.min(mc.getWindow().getGuiScaledWidth() - 6, 500);
        int h = Math.min(mc.getWindow().getGuiScaledHeight() - 6, 344);
        int x = (mc.getWindow().getGuiScaledWidth() - w) / 2, y = (mc.getWindow().getGuiScaledHeight() - h) / 2;
        int start = DevGuiCheckLab.RAM ? 86 : 362;
        if (tick >= start) {
            DevGuiCheckLab.tick(mc, base, tick - start, x, y, w, h);
            return;
        }
        switch (tick) {
            case 35 -> server((level, sp) -> {
                sp.setGameMode(GameType.CREATIVE);
                base = sp.blockPosition().offset(0, 0, -5);
                var def = StructureRegistry.INSTANCE.get(MiConstants.id("reverse_engineering_lab")).orElseThrow();
                var t = new Transform(Direction.NORTH, false);
                level.setBlock(base, Blocks.AIR.defaultBlockState(), 3);
                for (Cell cell : def.layout(new int[0])) level.setBlock(t.apply(base, cell.x(), cell.y(), cell.z()),
                        galleryState(cell.matcher(), Direction.NORTH), 3);
                var at = t.apply(base, 2, 0, 0);
                level.setBlock(at, MiPower.HV_ENERGY_PORT.get().defaultBlockState(), 3);
                var be = (ControllerBlockEntity) level.getBlockEntity(base);
                if (!be.tryForm(null, true)) throw new IllegalStateException(be.lastErrors().toString());
                ((io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity) level.getBlockEntity(at)).buffer().insert(3_400_000, false);
                var lab = (io.github.muxue1230.mi.machines.logic.ResearchLabLogic) be.logic();
                if (DevGuiCheckLab.RAM) {
                    var storage = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(level, base);
                    storage.itemIn().clearContent();
                    storage.itemOut().clearContent();
                    ControllerBlockEntity.menuOpener.accept(sp, be);
                    return;
                }
                for (var s : io.github.muxue1230.mi.machines.research.Prototype.Subject.values()) {
                    if (s.ordinal() != 0 && !s.industrial()) lab.project(s).start();
                }
                var in = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(level, base).itemIn();
                in.setItem(0, new ItemStack(net.minecraft.world.item.Items.NETHER_STAR));
                in.setItem(1, new ItemStack(io.github.muxue1230.mi.machines.MiBlocks.BATTERY_MODULE.get(), 2));
                in.setItem(2, new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(MiConstants.id("nickel_plate")), 2));
                in.setItem(3, new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(MiConstants.id("graphite")), 2));
                in.setItem(4, new ItemStack(MiItems.ADVANCED_CONTROL_BOARD.get()));
                ControllerBlockEntity.menuOpener.accept(sp, be);
            });
            case 70 -> shot("lab_storage");
            case 75 -> press(mc, Component.translatable("mi.lab.open").getString());
            case 86 -> shot("lab_sample");
            case 90, 158 -> screen.mouseClicked(x + w - 28, y + h - 14, 0);
            case 106, 177 -> {
                int ph = tick == 106 ? 163 : 203;
                screen.mouseClicked(x + w / 2 + 70, y + (h - ph) / 2 + ph - 15, 0);
            }
            case 120 -> shot("lab_cell");
            case 123 -> screen.keyPressed(66, 0, 0);
            case 128, 132, 136 -> {
                int lw = w - Math.clamp(w / 3, 98, 153) - 20;
                int rail = Math.clamp(lw / 6, 31, 48);
                int ch = (Math.clamp((h - 91) * 54 / 100, 70, h - 156) - 9) / 2;
                int col = (tick - 128) / 4;
                screen.mouseClicked(x + 7 + rail + 11 + col * ((lw - 2 * rail - 12) / 3), y + 65 + 2 * ch - 2, 0);
            }
            case 141 -> {
                screen.keyPressed(268, 0, 0);
                for (int i = 0; i < 4; i++) screen.keyPressed(262, 0, 0);
            }
            case 150 -> shot("lab_overlay");
            case 172 -> shot("lab_confirm");
            case 191 -> shot("lab_verified");
            case 196 -> screen.keyPressed(50, 0, 0);
            case 210 -> shot("lab_igbt");
            case 215 -> screen.keyPressed(51, 0, 0);
            case 230 -> shot("lab_spindle");
            case 235 -> screen.keyPressed(52, 0, 0);
            case 239 -> screen.keyPressed(77, 0, 0);
            case 254 -> shot("lab_cpu");
            case 260 -> screen.keyPressed(53, 0, 0);
            case 275 -> shot("lab_network");
            case 280 -> screen.keyPressed(77, 0, 0);
            case 295 -> shot("lab_radio");
            case 298, 301, 304, 307 -> {
                // Reduce ingress, raise egress and enable flow control and antenna diversity.
                int lw = w - Math.clamp(w / 3, 98, 153) - 20;
                int dh = Math.clamp((h - 91) * 54 / 100, 70, h - 156);
                int px = switch (tick) {
                    case 298 -> lw / 6;
                    case 301 -> lw * 5 / 6;
                    case 304 -> lw / 4;
                    default -> lw * 3 / 4;
                };
                screen.mouseClicked(x + 7 + px, y + 65 + (tick < 304 ? 9 : dh - 9), tick == 298 ? 1 : 0);
            }
            case 315 -> screen.keyPressed(32, 0, 0);
            case 354 -> shot("lab_radio_adjusted");
            default -> {}
        }
    }

    // The integrated server owns the chips. Only the final verdict crosses to the render thread.
    private static final byte[][] beforeRoom = new byte[4][];
    private static byte[] roomImage;
    private static volatile boolean roomVerified;

    private static void verifyRoom(ServerLevel level, ServerPlayer sp) {
        var hub = (PlcBlockEntity) level.getBlockEntity(base);
        var menu = hub.room().view(sp);
        var rows = menu.getList("rows", net.minecraft.nbt.Tag.TAG_COMPOUND);
        if (menu.getInt("queue") != 0 || rows.size() != 3 || !Arrays.equals(beforeRoom[0], hub.installedImage())
                || !Arrays.equals(roomImage, PlcRomItem.readImage(hub.getItem(hub.libRomSlot())))) return;
        int seen = 0;
        for (int row = 0; row < rows.size(); row++) {
            var info = rows.getCompound(row);
            int slot = switch (info.getString("label")) {
                case "Pump A" -> 1;
                case "Pump B" -> 2;
                case "Feeder" -> 3;
                default -> 0;
            };
            if (slot == 0 || (seen & (1 << slot)) != 0) return;
            seen |= 1 << slot;
            var pos = base.east(slot).north(2);
            var station = (PlcBlockEntity) level.getBlockEntity(pos);
            boolean write = slot != 3;
            boolean ok = info.getLong("pos") == pos.asLong() && info.getBoolean("live") && info.getBoolean("access")
                    && info.getBoolean("control") == (slot == 2) && info.getInt("rate") == DataNetwork.FAST
                    && info.getString("result").equals(write ? "written" : "isa")
                    && !station.running() && station.scans() == 0
                    && !Arrays.equals(beforeRoom[slot], roomImage)
                    && Arrays.equals(station.installedImage(), write ? roomImage : beforeRoom[slot]);
            System.out.println("[mi-guicheck] room " + info.getString("label") + " result=" + info.getString("result")
                    + " control=" + info.getBoolean("control") + " rate=" + info.getInt("rate")
                    + " scans=" + station.scans() + " verified=" + ok);
            if (!ok) return;
        }
        roomVerified = true;
    }

    private static void watchCounter(Minecraft mc) {
        for (var widget : mc.screen.children()) {
            if (widget instanceof net.minecraft.client.gui.components.EditBox edit) {
                edit.setValue("counter");
                press(mc, Component.translatable("mi.plc.probe.apply").getString());
                return;
            }
        }
        throw new IllegalStateException("Missing station watch field");
    }

    private static void checkProbe(Minecraft mc, boolean after) {
        if (!(mc.player.containerMenu instanceof io.github.muxue1230.mi.machines.gui.DeviceMenu menu))
            throw new IllegalStateException("Room menu closed");
        var data = menu.data().getCompound("plc_room");
        var rows = data.getList("rows", net.minecraft.nbt.Tag.TAG_COMPOUND);
        if (rows.size() != 3 || !data.getString("watch").equals("counter"))
            throw new IllegalStateException("No watch response");
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.getCompound(i);
            var sample = row.getCompound("probe");
            String expected = !after ? "0" : row.getString("label").equals("Feeder") ? "1" : "2";
            if (!sample.getString("v0").equals(expected) || sample.getLong("scans") != (after ? 1 : 0)
                    || row.getBoolean("running")) throw new IllegalStateException("Wrong single-step sample " + row);
        }
        System.out.println("[mi-guicheck] probe tick=" + data.getLong("sample_tick") + " rows=3 stepped=" + after + " verified=true");
    }

    /** Real room packets, one flash and a confirmed step followed by a fresh watch request. */
    private static void roomScene(Minecraft mc) {
        switch (tick) {
            case 35 -> server((level, sp) -> {
                sp.setGameMode(GameType.CREATIVE);
                base = sp.blockPosition().offset(-2, 1, -2);
                for (int i = 0; i <= 3; i++) {
                    var pos = i == 0 ? base : base.east(i).north(2);
                    if (i > 0) {
                        level.setBlock(base.east(i), MiControl.FAST_NETWORK_SWITCH.get().defaultBlockState(), 3);
                        level.setBlock(base.east(i).north(), MiControl.FAST_NETWORK_PORT.get().defaultBlockState()
                                .setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, Direction.Axis.Z), 3);
                    }
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    level.setBlock(pos, (i == 0 ? MiControl.FACTORY_CONTROLLER : MiControl.PLC).get().defaultBlockState(), 3);
                    var plc = (PlcBlockEntity) level.getBlockEntity(pos);
                    plc.setLabel(new String[]{"Mill", "Pump A", "Pump B", "Feeder"}[i]);
                    plc.setItem(plc.mainRomSlot(), new ItemStack(MiItems.ROM_2.get()));
                    plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
                    plc.setItem(plc.cpuSlot(), new ItemStack(i == 3 ? MiItems.HIGH_SPEED_PROCESSOR.get() : MiItems.RISC_CPU_2.get()));
                    plc.accept(20_000, 0);
                    plc.setRunning(false);
                    if (!plc.writeProgramToRom("counter := counter + 1;")) throw new IllegalStateException(plc.buildError());
                    beforeRoom[i] = plc.installedImage();
                    if (i == 0) {
                        plc.setItem(io.github.muxue1230.mi.machines.control.plc.PlcSocket.X0.ordinal(),
                                new ItemStack(MiItems.FAST_NETWORK_CARD.get()));
                        var source = new ItemStack(MiItems.ROM_2.get());
                        var image = io.github.muxue1230.mi.plc.codegen.PlcToolchain.compile(
                                plc.model().hardware, "#!MI-PLC 2\n#@target plc\ncounter := counter + 2;").image();
                        if (!PlcRomItem.writeImage(source, image, "")) throw new IllegalStateException("Missing LIB image");
                        roomImage = image;
                        plc.setItem(plc.libRomSlot(), source);
                    } else if (i != 2) {
                        var candidates = plc.room().view(sp).getList("rows", net.minecraft.nbt.Tag.TAG_COMPOUND);
                        plc.room().action(sp, "pair " + candidates.getCompound(0).getString("ref"));
                    }
                }
                GuiDevices.open(sp, level.getBlockEntity(base.east(2).north(2)));
            });
            case 72 -> mc.getToasts().clear();
            case 78 -> press(mc, Component.translatable("mi.plc.room.link").getString());
            case 93 -> {
                int x = Math.max(10, (mc.screen.width - 522) / 2);
                int y = Math.max(9, (mc.screen.height - 356) / 2);
                mc.screen.mouseClicked(x + 12, y + 62, 0);
            }
            case 101 -> shot("room_pair");
            case 105 -> press(mc, Component.translatable("mi.plc.room.control").getString());
            case 111 -> shot("room_grant");
            case 114, 201 -> press(mc, Component.translatable("gui.yes").getString());
            case 129 -> shot("room_linked");
            case 134 -> server((level, sp) -> GuiDevices.open(sp, level.getBlockEntity(base)));
            case 152 -> press(mc, Component.translatable("mi.plc.room.title").getString());
            case 165 -> press(mc, Component.translatable("mi.plc.room.page").getString());
            case 177 -> shot("room");
            case 184 -> press(mc, Component.translatable("mi.plc.room.flash").getString());
            case 195 -> shot("room_confirm");
            case 234 -> {
                shot("room_results");
                server(DevGuiCheck::verifyRoom);
            }
            case 243, 322 -> press(mc, Component.translatable("mi.plc.room.watch").getString());
            case 253, 334 -> watchCounter(mc);
            case 268 -> {
                checkProbe(mc, false);
                press(mc, Component.translatable("mi.plc.probe.pin").getString());
            }
            case 271 -> shot("room_probe");
            case 275, 366 -> mc.screen.onClose();
            case 285 -> press(mc, Component.translatable("mi.plc.room.page").getString());
            case 290 -> press(mc, Component.translatable("mi.plc.room.step").getString());
            case 299 -> shot("room_step");
            case 303 -> press(mc, Component.translatable("gui.yes").getString());
            case 352 -> {
                checkProbe(mc, true);
                shot("room_probe_result");
            }
            case 372 -> {
                mc.screen.onClose();
                mc.options.hideGui = true;
                server(DevGuiCheck::showNetwork);
            }
            case 418 -> {
                if (!roomVerified) throw new IllegalStateException("PLC room receipt, authorization or ROM mismatch");
                shot("room_links");
            }
            case 422 -> {
                mc.options.hideGui = false;
                server((level, sp) -> {
                    sp.setGameMode(GameType.CREATIVE);
                    sp.teleportTo(level, base.getX() + 2, base.getY() - 1, base.getZ() + 2, 180, 0);
                });
            }
            case 434 -> mc.stop();
            default -> {}
        }
    }

    private static void showNetwork(ServerLevel level, ServerPlayer sp) {
        var start = base.above(12).west(2);
        sp.setGameMode(GameType.SPECTATOR);
        level.setDayTime(1000);
        level.setWeatherParameters(5000, 0, false, false);
        for (int x = -6; x <= 14; x++) for (int z = -6; z <= 10; z++) {
            var pos = start.offset(x, -1, z);
            level.setBlock(pos, ((x + z) % 2 == 0 ? Blocks.POLISHED_ANDESITE : Blocks.SMOOTH_STONE).defaultBlockState(), 3);
            for (int y = 1; y <= 5; y++) level.setBlock(pos.above(y), Blocks.AIR.defaultBlockState(), 3);
        }
        for (int i = 0; i <= 1; i++) {
            var first = start.south(2 * i);
            boolean fast = i == 1;
            level.setBlock(first, MiControl.FACTORY_CONTROLLER.get().defaultBlockState(), 3);
            var axis = net.minecraft.world.level.block.RotatedPillarBlock.AXIS;
            var port = (fast ? MiControl.FAST_NETWORK_PORT : MiControl.NETWORK_PORT).get().defaultBlockState();
            var trunk = (fast ? MiControl.OPTICAL_TRUNK : MiControl.NETWORK_TRUNK).get().defaultBlockState();
            var router = (fast ? MiControl.FAST_NETWORK_SWITCH : MiControl.NETWORK_SWITCH).get().defaultBlockState();
            var radio = (fast ? MiControl.FAST_WIRELESS_BRIDGE : MiControl.MICROWAVE_RELAY).get().defaultBlockState();
            var front = net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
            level.setBlock(first.east(), port.setValue(axis, Direction.Axis.X), 3);
            level.setBlock(first.east(2), trunk.setValue(axis, Direction.Axis.X), 3);
            level.setBlock(first.east(3), router, 3);
            level.setBlock(first.east(4), radio.setValue(front, Direction.EAST), 3);
            level.setBlock(first.east(6), radio.setValue(front, Direction.WEST), 3);
            level.setBlock(first.east(7), port.setValue(axis, Direction.Axis.X), 3);
            level.setBlock(first.east(8), MiControl.PLC.get().defaultBlockState(), 3);
        }
        sp.teleportTo(level, start.getX() + 6.1, start.getY() + 2.4, start.getZ() + 7.6, 165, 29);
    }

    private static volatile byte[] editorImage;

    private static void editorScene(Minecraft mc) {
        switch (tick) {
            case 2 -> {
                mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
            }
            case 35 -> server((level, sp) -> {
                sp.setGameMode(GameType.CREATIVE);
                base = sp.blockPosition().offset(0, 0, -3);
                level.setBlock(base, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                level.setBlock(base, MiControl.PLC.get().defaultBlockState(), 3);
                var plc = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                plc.setItem(plc.mainRomSlot(), new ItemStack(MiItems.ROM_1.get()));
                plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_1.get()));
                plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_2.get()));
                plc.insertHardware(new ItemStack(MiItems.PLC_BACKPLANE.get()));
                plc.insertHardware(new ItemStack(MiItems.PLC_UPS.get()));
                plc.insertHardware(new ItemStack(MiItems.RAM_32.get()));
                plc.insertHardware(new ItemStack(MiItems.RAM_128.get()));
                plc.insertHardware(new ItemStack(MiItems.EEPROM_2.get()));
                plc.insertHardware(new ItemStack(MiItems.FRAM_4.get()));
                plc.accept(20_000, 0);
                GuiDevices.open(sp, plc);
            });
            case 78 -> mc.getToasts().clear();
            case 82 -> shot("editor_device");
            case 90 -> press(mc, Component.translatable("mi.plc.editor_button").getString());
            case 110 -> press(mc, "RISC ASM");
            case 120 -> press(mc, Component.translatable("mi.plc.editor.build").getString());
            case 147 -> shot("editor_risc");
            case 150 -> press(mc, "CISC ASM");
            case 158 -> press(mc, Component.translatable("mi.plc.editor.build").getString());
            case 181 -> shot("editor_mismatch");
            case 188 -> server((level, sp) -> {
                var plc = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                editorImage = plc.installedImage();
                System.out.println("[mi-guicheck] RISC bytes=" + plc.romUsed() + " rejection=" + plc.buildError());
            });
            case 195 -> press(mc, Component.translatable("mi.plc.editor.export").getString());
            case 215 -> shot("editor_export");
            case 220 -> {
                if (editorImage == null || mc.screen == null) break;
                String id = io.github.muxue1230.mi.plc.runtime.Binary.digest(editorImage).substring(0, 16);
                mc.screen.onFilesDrop(java.util.List.of(mc.gameDirectory.toPath().resolve("mi-plc/plc-" + id + ".mirm")));
            }
            case 233 -> shot("editor_confirm");
            case 240 -> press(mc, Component.translatable("mi.plc.editor.burn_image").getString());
            case 264 -> shot("editor_loaded");
            case 269 -> server((level, sp) -> {
                var plc = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                System.out.println("[mi-guicheck] same ROM=" + java.util.Arrays.equals(editorImage, plc.installedImage())
                        + " source=" + plc.programSource().length() + " running=" + plc.running());
            });
            case 279 -> press(mc, "C");
            case 285 -> {
                try {
                    var dir = java.nio.file.Files.createTempDirectory("mi-gui-");
                    var file = dir.resolve("plant.h");
                    try {
                        java.nio.file.Files.writeString(file, """
                                #define HIGH 20.f

                                static int ratio(int volume, int seconds) {
                                    return volume / seconds;
                                }
                                """);
                        mc.screen.onFilesDrop(java.util.List.of(file));
                    } finally {
                        java.nio.file.Files.deleteIfExists(file);
                        java.nio.file.Files.deleteIfExists(dir);
                    }
                } catch (java.io.IOException ex) { throw new RuntimeException(ex); }
            }
            case 307 -> shot("editor_headers");
            case 311 -> press(mc, Component.translatable("mi.plc.editor.header_use").getString());
            case 316 -> press(mc, Component.translatable("mi.plc.editor.tab_headers").getString());
            case 333 -> press(mc, Component.translatable("mi.plc.editor.header_view").getString(), 1);
            case 351 -> shot("editor_header_view");
            case 356 -> mc.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0);
            case 362 -> press(mc, Component.translatable("mi.plc.editor.header_use").getString(), 1);
            case 368 -> {
                for (var child : mc.screen.children()) {
                    if (child instanceof net.minecraft.client.gui.components.MultiLineEditBox edit) {
                        edit.setValue(edit.getValue().replace("void scan(void) {\n    \n}", """
                                static bool running;
                                void scan(void) {
                                    float level = mi_read("tank.level");
                                    running = mi_hysteresis(running, level, 5.f, HIGH);
                                    mi_write_bool("pump.run", running);
                                }"""));
                    }
                }
            }
            case 374 -> press(mc, Component.translatable("mi.plc.editor.build").getString());
            case 395 -> shot("editor_c");
            case 405 -> server((level, sp) -> {
                var plc = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                var project = io.github.muxue1230.mi.plc.c.CProject.unpack(plc.programSource());
                System.out.println("[mi-guicheck] C bytes=" + plc.romUsed() + " local=" + project.local().keySet()
                        + " shared=" + project.source().contains("mi:control/hysteresis.h")
                        + " program=" + project.source().contains("mi_hysteresis(") + " error=" + plc.buildError());
            });
            case 416, 496 -> {
                String source = tick == 416 ? """
                        #!MI-PLC 2
                        #@language c
                        #include "plant.h"

                        int seconds, flow;
                        void scan(void) {
                            flow = ratio(120, seconds);
                        }
                        """ : """
                        #!MI-PLC 2
                        #@language c
                        #@name Tank flow test

                        int inlet;
                        int outlet;
                        int seconds;
                        int flow;
                        int peak;
                        int samples;

                        static int tank_delta(int before, int after) {
                            if (after < before) {
                                return 0;
                            }
                            return after - before;
                        }

                        void scan(void) {
                            // Simulate a tank filling from 30 to 150 litres.
                            inlet = 30;
                            outlet = 150;
                            int volume = tank_delta(inlet, outlet);
                            if (volume == 0) {
                                flow = 0;
                                return;
                            }

                            // The timer still reads zero on the first scan. Check its value before calculating litres per second.
                            flow = volume / seconds;
                            if (flow > peak) {
                                peak = flow;
                            }
                            samples = samples + 1;
                        }
                        """;
                for (var child : mc.screen.children()) {
                    if (child instanceof net.minecraft.client.gui.components.MultiLineEditBox edit) edit.setValue(source);
                }
            }
            case 420, 500 -> press(mc, Component.translatable("mi.plc.editor.build").getString());
            case 440, 520 -> server((level, sp) -> {
                var plc = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                plc.setRunning(false);
                plc.step(level);
                var gui = new io.github.muxue1230.mi.core.gui.GuiWriter(level.registryAccess());
                plc.writeGui(gui);
                System.out.println("[mi-guicheck] position=" + gui.build().getCompound("plc_meta").get("errors")
                        + " build=" + plc.buildError() + " fault=" + plc.bootFault());
            });
            case 471, 551 -> mc.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_F8, 0, 0);
            case 484 -> shot("editor_fault_header");
            case 490 -> press(mc, Component.translatable("mi.plc.editor.tab_code").getString());
            case 565 -> shot("editor_fault_main");
            case 570 -> {
                for (var child : mc.screen.children()) {
                    if (child instanceof net.minecraft.client.gui.components.MultiLineEditBox edit)
                        edit.setValue(edit.getValue().replace("volume / seconds", "volume / 10"));
                }
                mc.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_F8, 0, 0);
            }
            case 578 -> shot("editor_fault_changed");
            case 584 -> mc.stop();
            default -> {}
        }
    }

    static void press(Minecraft mc, String label) { press(mc, label, 0); }

    private static void press(Minecraft mc, String label, int skip) {
        if (mc.screen != null) {
            for (var child : mc.screen.children()) {
                if (child instanceof net.minecraft.client.gui.components.Button button && button.active && button.visible
                        && label.equals(button.getMessage().getString()) && skip-- == 0) {
                    button.onPress();
                    return;
                }
            }
        }
        System.out.println("[mi-guicheck] missing button " + label + " on " + mc.screen);
    }

    private static volatile boolean biosSourceOk, biosErrorOk, biosBinaryOk, biosRecoveryOk;

    private static void biosScene(Minecraft mc) {
        switch (tick) {
            case 65 -> shot("bios_basic");
            case 69 -> {
                mc.options.hideGui = false;
                server((level, sp) -> GuiDevices.open(sp,
                        (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base)));
            }
            case 95 -> shot("bios_hub");
            case 100 -> press(mc, "BIOS");
            case 117 -> press(mc, Component.translatable("mi.plc.bios.example").getString());
            case 127 -> shot("bios_source");
            case 131 -> press(mc, Component.translatable("mi.plc.bios.build").getString());
            case 155 -> {
                shot("bios_saved");
                server((level, sp) -> {
                    var host = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                    editorImage = host.installedBios();
                    biosSourceOk = editorImage.length > 0 && !host.biosSource().isEmpty() && host.bootFault().isEmpty();
                    System.out.println("[mi-guicheck] BIOS bytes=" + editorImage.length + " source=" + host.biosSource().length()
                            + " main=" + host.romUsed() + " fault=" + host.bootFault());
                });
            }
            case 158 -> press(mc, Component.translatable("mi.plc.editor.export").getString());
            case 177 -> press(mc, "C");
            case 182 -> {
                for (var child : mc.screen.children()) {
                    if (child instanceof net.minecraft.client.gui.components.MultiLineEditBox edit) edit.setValue("""
                            #!MI-PLC 2
                            #@target bios
                            #@language c
                            #include <miplcstd.h>

                            int modules;
                            int bytes_per_module;

                            void scan(void) {
                                // Count the two physical expansion slots.
                                int cards = mi_bios_info(MI_HW_EXPANSION_MASK);
                                if (cards & 1) modules = modules + 1;
                                if (cards & 2) modules = modules + 1;
                                int bytes = mi_bios_info(MI_HW_INSTALLED_RAM);
                                bytes_per_module = bytes / modules;
                            }
                            """);
                }
            }
            case 186 -> press(mc, Component.translatable("mi.plc.bios.build").getString());
            case 212 -> mc.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_F8, 0, 0);
            case 226 -> {
                shot("bios_fault");
                server((level, sp) -> {
                    var host = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                    var writer = new io.github.muxue1230.mi.core.gui.GuiWriter(level.registryAccess());
                    host.writeGui(writer);
                    var data = writer.build().getCompound("plc_meta");
                    biosErrorOk = java.util.Arrays.equals(editorImage, host.installedBios())
                            && !data.getList("bios_errors", net.minecraft.nbt.Tag.TAG_COMPOUND).isEmpty();
                    System.out.println("[mi-guicheck] BIOS unchanged=" + java.util.Arrays.equals(editorImage, host.installedBios())
                            + " position=" + data.get("bios_errors") + " text=" + data.getInt("bios_text"));
                });
            }
            case 242 -> {
                if (editorImage == null || mc.screen == null) break;
                String id = io.github.muxue1230.mi.plc.runtime.Binary.digest(editorImage).substring(0, 16);
                var file = mc.gameDirectory.toPath().resolve("mi-plc/bios-" + id + ".mirm");
                try (var in = java.nio.file.Files.newInputStream(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    if (!java.util.Arrays.equals(editorImage, in.readNBytes(editorImage.length + 1)))
                        throw new IllegalStateException("Exported BIOS differs from the installed chip");
                } catch (java.io.IOException e) {
                    throw new IllegalStateException("Missing BIOS export", e);
                }
                mc.screen.onFilesDrop(java.util.List.of(file));
            }
            case 251 -> shot("bios_confirm");
            case 256 -> press(mc, Component.translatable("mi.plc.editor.burn_image").getString());
            case 275 -> shot("bios_binary");
            case 283 -> press(mc, Component.translatable("gui.back").getString());
            case 291 -> {
                if (mc.screen != null) mc.screen.onClose();
                mc.options.hideGui = true;
                server((level, sp) -> {
                    var host = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                    biosBinaryOk = java.util.Arrays.equals(editorImage, host.installedBios())
                            && host.biosSource().isEmpty() && host.bootFault().isEmpty();
                    System.out.println("[mi-guicheck] BIOS roundtrip=" + java.util.Arrays.equals(editorImage, host.installedBios())
                            + " source=" + host.biosSource().length() + " main=" + host.romUsed() + " fault=" + host.bootFault());
                    host.setRunning(true);
                });
            }
            case 305 -> shot("bios_scroll_start");
            case 341 -> shot("bios_scroll_end");
            case 346 -> server((level, sp) -> {
                var host = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                System.out.println("[mi-guicheck] diagnostic scans=" + host.scans() + " fault=" + host.bootFault());
                boolean running = host.running() && host.scans() >= 26 && host.bootFault().isEmpty();
                host.removeItem(host.biosSlot(), 1);
                biosRecoveryOk = running && host.installedBios().length == 0
                        && host.runtime() != null && host.bootFault().isEmpty();
            });
            case 366 -> {
                if (!biosSourceOk || !biosErrorOk || !biosBinaryOk || !biosRecoveryOk) {
                    throw new IllegalStateException("BIOS source/error/binary/recovery " + biosSourceOk
                            + "/" + biosErrorOk + "/" + biosBinaryOk + "/" + biosRecoveryOk);
                }
                shot("bios_recovery");
            }
            case 370 -> {
                mc.options.hideGui = false;
                mc.stop();
            }
        }
    }

    /** A single board drives all four panel rotations. Capture the live ROM and a real C program. */
    private static int waitForPanel;

    private static void matrixScene(Minecraft mc) {
        boolean gbr = "1".equals(System.getenv("MI_GUICHECK_GBR"));
        boolean bios = !gbr && "1".equals(System.getenv("MI_GUICHECK_BIOS"));
        if (tick == 20) {
            mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            mc.getToasts().clear();
            mc.options.hideGui = true;
            server((level, player) -> {
                player.setGameMode(GameType.CREATIVE);
                level.setDayTime(1000);
                base = new BlockPos(16, -58, 16);
                if (level.getBlockEntity(base) instanceof io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity old) {
                    old.clearContent();
                }
                level.setBlock(base, Blocks.AIR.defaultBlockState(), 3);
                for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) {
                    level.setBlock(base.offset(x, -2, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
                    if (Math.abs(x) + Math.abs(z) <= 1) level.setBlock(base.offset(x, -1, z), Blocks.POLISHED_DEEPSLATE.defaultBlockState(), 3);
                }
                level.setBlock(base, (bios ? MiControl.FACTORY_CONTROLLER.get() : MiControl.PLC.get()).defaultBlockState(), 3);
                for (Direction face : Direction.Plane.HORIZONTAL) {
                    level.setBlock(base.relative(face), MiControl.DOT_MATRIX.get().defaultBlockState()
                            .setValue(HorizontalDirectionalBlock.FACING, face), 3);
                }
                var plc = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
                plc.accept(20000, 0);
                if (gbr) {
                    plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_1M.get()));
                    plc.setItem(plc.biosSlot(), new ItemStack(MiItems.ROM_2.get()));
                    try {
                        var path = java.nio.file.Path.of(System.getProperty("mi.gbrExample"));
                        String result = plc.installBios(java.nio.file.Files.readString(path));
                        if (!result.isEmpty()) throw new IllegalStateException("B firmware " + result);
                    } catch (java.io.IOException missing) {
                        throw new IllegalStateException(missing);
                    }
                    return;
                }
                plc.setItem(plc.mainRomSlot(), new ItemStack(MiItems.ROM_2.get()));
                plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
                if (bios) {
                    plc.setItem(plc.biosSlot(), new ItemStack(MiItems.ROM_1.get()));
                    if (!plc.writeProgramToRom("""
                            #!MI-PLC 2
                            #@language c
                            #@target central
                            #include <miplcstd.h>
                            MI_SCAN(1);
                            static int row;
                            void scan(void) {
                                if (row < 26) {
                                    mi_print("LINE ");
                                    mi_putc(65 + row);
                                    mi_print("   /   OK\\n");
                                    row = row + 1;
                                }
                            }
                            """)) throw new IllegalStateException(plc.buildError());
                    plc.setRunning(true);
                    return;
                }
                if (!plc.writeProgramToRom("""
                        #!MI-PLC 2
                        #@language c
                        #@target plc
                        #include <miplcstd.h>
                        static int scans;
                        void scan(void) {
                            scans = scans + 1;
                            if (scans == 4) mi_print("Cooling loop online.\\n");
                            if (scans == 6) mi_print("Pump 1   /   ready\\n");
                            if (scans == 8) mi_print("Waiting for input...\\n");
                        }
                        """)) throw new IllegalStateException(plc.buildError());
                plc.setRunning(true);
            });
        }
        if (tick >= 32 && mc.screen == null) {
            if (mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.releaseMouse();
            var dir = bios ? Direction.NORTH : new Direction[]{Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}[Math.min(3, (tick - 32) / 24)];
            double distance = dir == Direction.SOUTH ? 3.1 : 2.18;
            float yaw = dir.getOpposite().toYRot();
            float pitch = dir == Direction.SOUTH ? 2f : 4.7f;
            if (tick < 128 && (tick - 32) % 24 == 0) {
                server((level, player) -> player.teleportTo(level, base.getX() + .5 + distance * dir.getStepX(),
                        base.getY() - 1, base.getZ() + .5 + distance * dir.getStepZ(), yaw, pitch));
            }
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
        }
        if (bios) {
            biosScene(mc);
            return;
        }
        if (gbr) {
            // Test the actual client data, not a second renderer or a prefilled image.
            if (tick == 52 && !(mc.level.getBlockEntity(base.north()) instanceof
                    io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel panel && panel.frame().color())) {
                if (++waitForPanel > 240) throw new IllegalStateException("No GBR signal from B");
                tick--;
                return;
            }
            switch (tick) {
                case 54 -> {
                    var panel = (io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel)
                            mc.level.getBlockEntity(base.north());
                    var frame = panel.frame();
                    if (frame.abgr(0, 0) != 0xff00ff00 || frame.abgr(80, 0) != 0xffff0000
                            || frame.abgr(160, 0) != 0xff0000ff || frame.abgr(639, 359) != 0xffffffff
                            || frame.abgr(0, 240) != 0xff000000) throw new IllegalStateException("GBR bars");
                    shot("matrix_gbr_block");
                }
                case 62 -> {
                    mc.options.hideGui = false;
                    if (mc.level.getBlockEntity(base.north()) instanceof
                            io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel panel)
                        mc.setScreen(new MatrixScreen(panel));
                }
                case 76 -> shot("matrix_gbr_full");
                case 82 -> mc.stop();
            }
            return;
        }
        switch (tick) {
            case 54 -> shot("matrix_north");
            case 78 -> shot("matrix_east");
            case 102 -> shot("matrix_south");
            case 126 -> shot("matrix_west");
            case 131 -> {
                mc.options.hideGui = false;
                if (mc.level.getBlockEntity(base.west()) instanceof io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel panel) {
                    mc.setScreen(new MatrixScreen(panel));
                }
            }
            case 151 -> shot("matrix_full");
            case 156 -> server((level, player) -> {
                var plc = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                if (!plc.writeProgramToRom("""
                        #!MI-PLC 2
                        #@language c
                        #@target plc
                        #include <miplcstd.h>

                        static int row;
                        void scan(void) {
                            if (row == 0) mi_screen(MI_SCREEN_CLEAR);
                            for (int i = 0; i < 3; i = i + 1) {
                                if (row < 96) {
                                    int y = 132 + row;
                                    mi_hline(152, y, 247, true);
                                    mi_hline(272, y, 367, true);
                                    if (row > 0 && row < 95) mi_hline(273, y, 366, false);
                                    mi_pixel(272 + row, y, true);
                                    mi_pixel(367 - row, y, true);
                                    int x = 392 + (row / 16 % 2) * 16;
                                    mi_hline(x, y, x + 15, true);
                                    mi_hline(x + 32, y, x + 47, true);
                                    mi_hline(x + 64, y, x + 79, true);
                                    row = row + 1;
                                }
                            }
                        }
                        """)) throw new IllegalStateException(plc.buildError());
                plc.setRunning(true);
            });
            case 209 -> shot("matrix_squares");
            case 212 -> {
                mc.setScreen(null);
                mc.options.hideGui = true;
            }
            case 222 -> shot("matrix_squares_block");
            case 225 -> {
                mc.options.hideGui = false;
                if (mc.level.getBlockEntity(base.west()) instanceof io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel panel) {
                    mc.setScreen(new MatrixScreen(panel));
                }
            }
            case 234 -> server((level, player) -> {
                var plc = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                if (!plc.writeProgramToRom("""
                        #!MI-PLC 2
                        #@language risc_asm
                        #@isa risc
                        .global main
                        main:
                            MOV R0, #0x33333333
                            MOV R1, #0xaaaaaaaa
                            MOV R2, #0x00ff00ff
                            MOV R3, #0x55555555
                            MOV R4, #0x77777777
                            MOV R5, #0xff00ff00
                            MOV R6, #0xcccccccc
                            MOV R7, #0xf0f0f0f0
                            MOV R8, #513
                            MOV R9, #1
                        fill:
                            PUSH {R0,R1,R2,R3,R4,R5,R6,R7}
                            SUB.S R8, R8, R9
                            BNE fill
                            HLT
                        """)) throw new IllegalStateException(plc.buildError());
                plc.setRunning(true);
            });
            case 259 -> shot("matrix_overrun");
            case 261 -> {
                mc.setScreen(null);
                mc.options.hideGui = true;
            }
            case 273 -> shot("matrix_overrun_block");
            case 278 -> server((level, player) -> {
                var plc = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(base);
                plc.setDebugEnabled(false);
            });
            case 292 -> shot("matrix_off");
            case 298 -> {
                mc.options.hideGui = false;
                mc.stop();
            }
        }
    }

    /** PLC 界面与程序图（环境变量 MI_GUICHECK_SCENE=plc）。 */
    private static void plcScene(Minecraft mc) {
        switch (tick) {
            case 40 -> server((level, sp) -> {
                sp.setGameMode(GameType.CREATIVE);
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
                base = sp.blockPosition().offset(0, 0, -4);
                level.setBlock(base, MiControl.PLC.get().defaultBlockState(), 3);
                level.setBlock(base.east(), MiControl.DATA_CABLE.get().defaultBlockState(), 3);
                level.setBlock(base.west(), io.github.muxue1230.mi.machines.MiTransport.FUNNEL.get().defaultBlockState(), 3);
                if (level.getBlockEntity(base) instanceof io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity p) {
                    p.setProgram("""
                            # 补水泵自锁 + 延时
                            ([启动] | [运行]) [/停止] [/故障.Q] -> (运行) (泵.run)
                            [罐.level < 1000] [运行] -> {TON 补水延时 PT := 5s}
                            [补水延时.Q] -> (S 补水) (进水阀.open := 100)
                            [P 满罐] -> (R 补水)
                            温控 := PID(PV := 锅炉, SP := 300, KP := 2, KI := 0.1)
                            故障 := ALARM(IN := 锅炉 > 450, ACK := 复位)
                            STEP 进料 INITIAL : 进料阀.open := 100
                            STEP 加热 : 加热器.run := 1
                            TRANS 进料 -> 加热 : 罐.level >= 8000
                            TRANS 加热 -> 进料 : 加热.T >= 30s
                            """);
                }
                GuiDevices.open(sp, level.getBlockEntity(base));
            });
            case 100 -> shot("plc");
            case 105 -> {
                if (mc.screen instanceof io.github.muxue1230.mi.machines.gui.client.DeviceScreen ds) {
                    mc.setScreen(new io.github.muxue1230.mi.machines.gui.client.PlcDiagramScreen(ds));
                }
            }
            case 130 -> { shot("plc_diagram"); mc.player.closeContainer(); }
            case 140 -> server((level, sp) -> sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1.2, base.getZ() + 2.8, 180f, 25f));
            case 170 -> shot("plc_world");
            case 180 -> mc.stop();
            default -> {}
        }
    }

    /** MI_GUICHECK_PAGES accepts book/category/entry:page, or book/-:0 for the landing page. */
    private static void manualScene(Minecraft mc) {
        String spec = System.getenv().getOrDefault("MI_GUICHECK_PAGES",
                "primer/-:0,primer/basics/books:0,manual/-:0,manual/facilities/02:2,manual/processors/risc_3:0,"
                        + "plc_design/-:0,plc_design/diagrams/ladder:0,plc_advanced/-:0,plc_advanced/spi/keyboard:0,"
                        + "plc_c/-:0,plc_c/c/scan:0,plc_cisc/-:0,plc_cisc/cisc_ops/0f90:0,"
                        + "plc_risc/-:0,plc_risc/native/risc:0");
        String[] shots = spec.split(",");
        if (tick == 30) shot("welcome");
        if (tick == 31) mc.gui.getChat().clearMessages(false);
        if (tick < 40 || !net.neoforged.fml.ModList.get().isLoaded("patchouli")) {
            if (tick == 40) mc.stop();
            return;
        }
        if (tick == 40) server((level, player) -> {
            var type = net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_TYPE
                    .get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("patchouli", "book"));
            var gift = level.getServer().getAdvancements().get(MiConstants.id("guides/first_join"));
            long copies = player.getInventory().items.stream()
                    .filter(stack -> type != null && "mi:primer".equals(String.valueOf(stack.get(type))))
                    .mapToLong(ItemStack::getCount).sum();
            System.out.println("[MI-GUIDE] " + player.getUUID() + " primer=" + copies + " awarded="
                    + (gift != null && player.getAdvancements().getOrStartProgress(gift).isDone()));
        });
        int i = (tick - 40) / 30;
        int phase = (tick - 40) % 30;
        if (i >= shots.length) {
            if (phase == 0) mc.stop();
            return;
        }
        io.github.muxue1230.mi.neoforge.compat.patchouli.DevManualCheck.show(mc, shots[i], phase, i == 0);
        if (phase == 20) shot("manual_" + i);
    }

    /** 工厂中控与遥测看板（环境变量 MI_GUICHECK_SCENE=factory）。 */
    private static void factoryScene(Minecraft mc) {
        switch (tick) {
            case 40 -> server((level, sp) -> {
                sp.setGameMode(GameType.CREATIVE);
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
                base = sp.blockPosition().offset(0, 0, -4);
                level.setBlock(base, MiControl.FACTORY_CONTROLLER.get().defaultBlockState(), 3);
                level.setBlock(base.east(), MiControl.DATA_CABLE.get().defaultBlockState(), 3);
                level.setBlock(base.east().east(), MiControl.TELEMETRY_BOARD.get().defaultBlockState()
                        .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING, net.minecraft.core.Direction.SOUTH), 3);
                level.setBlock(base.east().above(), MiControl.FLOW_SENSOR.get().defaultBlockState(), 3);
                level.setBlock(base.east().below(), io.github.muxue1230.mi.machines.MiTransport.CONVEYOR.get().defaultBlockState(), 3);
                if (level.getBlockEntity(base.east().below()) instanceof io.github.muxue1230.mi.machines.transport.ConveyorBlock.ConveyorBlockEntity c) c.setLabel("带1");
                if (level.getBlockEntity(base) instanceof io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity p) {
                    p.setLabel("中控");
                    p.addOrder("minecraft:iron_ingot 64 5 30");
                    p.addOrder("mi:crushed_iron_ore 128 2");
                    p.addOrder("minecraft:gold_ingot 16");
                    p.setProgram("""
                            SCAN 4
                            单数 := CALL("mi:order_count")
                            首单 := CALL("mi:order_read", INDEX := 0)
                            节拍 := TON(IN := NOT 节拍.Q, PT := 3s)
                            计数 := CTU(CU := 节拍.Q, PV := 1000)
                            负荷 := 50 + 40 * SEL(计数.CV MOD 2, 0, 1)
                            [节拍.Q] -> (带1.run := 1)
                            """);
                }
                if (level.getBlockEntity(base.east().east()) instanceof io.github.muxue1230.mi.machines.control.TelemetryBoardBlock.BoardBlockEntity b) {
                    b.setConfig("SAMPLE 5t\n中控.负荷 > 80\n中控.计数.CV\n带1.run < 1");
                }
                GuiDevices.open(sp, level.getBlockEntity(base));
            });
            case 100 -> { shot("factory"); mc.player.closeContainer(); }
            case 105 -> server((level, sp) -> GuiDevices.open(sp, level.getBlockEntity(base.east().east())));
            case 330 -> shot("coupler_world");
            case 340 -> server((level, sp) -> sp.teleportTo(level, base.getX() + 1.5, base.getY() + 0.8, base.getZ() + 3.2, 180f, 10f));
            case 370 -> shot("factory_world");
            case 380 -> mc.stop();
            default -> {}
        }
    }

    /** Ponder 演示截图（环境变量 MI_GUICHECK_SCENE=ponder）。 */
    /** 兼容：创建世界界面「更多」页的按钮、平衡方式选择界面、并网变流器界面。用 -Pwith_compat 运行。 */
    private static void compatScene(Minecraft mc) {
        switch (tick) {
            case 40 -> net.minecraft.client.gui.screens.worldselection.CreateWorldScreen.openFresh(mc, null);
            case 120 -> {
                if (mc.screen instanceof net.minecraft.client.gui.screens.worldselection.CreateWorldScreen s) {
                    try {
                        var f = s.getClass().getDeclaredField("tabNavigationBar");
                        f.setAccessible(true);
                        ((net.minecraft.client.gui.components.tabs.TabNavigationBar) f.get(s)).selectTab(2, false);
                    } catch (ReflectiveOperationException e) {
                        throw new RuntimeException(e);
                    }
                }
            }
            case 140 -> shot("compat_more_tab");
            case 150 -> {
                if (mc.screen instanceof net.minecraft.client.gui.screens.worldselection.CreateWorldScreen s) {
                    mc.setScreen(new io.github.muxue1230.mi.neoforge.compat.balance.CompatBalanceScreen(s));
                }
            }
            case 170 -> shot("compat_balance");
            case 180 -> mc.setScreen(null);
            case 200 -> server((level, sp) -> {
                BlockPos c = sp.blockPosition().offset(0, 0, -3);
                level.setBlock(c, MiPower.GRID_TIE_CONVERTER.get().defaultBlockState(), 3);
                GuiDevices.open(sp, level.getBlockEntity(c));
            });
            case 240 -> shot("grid_tie");
            case 250 -> {
                mc.setScreen(null);
                if (io.github.muxue1230.mi.neoforge.compat.MiCompat.active("create")) server(DevGuiCheck::couplerScene);
            }
            case 330 -> {
                shot("coupler_world");
                server((level, sp) -> {
                    var be = level.getBlockEntity(couplerPos);
                    var motor = level.getBlockEntity(couplerPos.west(2));
                    var net = io.github.muxue1230.mi.machines.power.LineNetworks.get(level).netAt(couplerPos.west());
                    io.github.muxue1230.mi.core.MiCore.LOGGER.info("GUICHECK net size={} rpm={} power={} paused={} time={}", net == null ? -1 : net.size(), net == null ? 0 : net.lastRpm(), net == null ? 0 : net.lastPower(), level.getServer().isPaused(), level.getGameTime());
                    io.github.muxue1230.mi.core.MiCore.LOGGER.info("GUICHECK coupler {} speed={} motor={} shaft={}", be,
                            be instanceof io.github.muxue1230.mi.neoforge.compat.create.PowerCouplerBlockEntity c ? c.getSpeed() + "/" + c.miRpm() : "-",
                            motor, level.getBlockState(couplerPos.west()));
                });
            }
            case 340 -> server((level, sp) -> GuiDevices.open(sp, level.getBlockEntity(couplerPos)));
            case 380 -> shot("coupler_gui");
            case 390 -> {
                mc.setScreen(null);
                if (io.github.muxue1230.mi.neoforge.compat.MiCompat.active("mekanism")) server(DevGuiCheck::mekanismScene);
            }
            case 400 -> server((level, sp) -> GuiDevices.open(sp, level.getBlockEntity(converterPos)));
            case 425 -> shot("mekanism_converter");
            case 430 -> {
                mc.setScreen(null);
                mc.options.hideGui = true;
                server((level, sp) -> sp.teleportTo(level, converterPos.getX() - 1.0, converterPos.getY() + 1.2, converterPos.getZ() - 2.6, 0f, 28f));
            }
            case 460 -> shot("compat_blocks");
            case 465 -> mc.options.hideGui = false;
            case 530 -> mc.stop();
            default -> {}
        }
    }

    private static BlockPos acdcBase = BlockPos.ZERO;

    /** 运行中设施的装饰效果（环境变量 MI_GUICHECK_SCENE=effects）：夜里一排运行中的控制器，各类各一台。 */
    private static void effectsScene(Minecraft mc) {
        switch (tick) {
            case 40 -> server((level, sp) -> {
                sp.setGameMode(GameType.CREATIVE);
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
                level.setDayTime(18000);
                BlockPos p = sp.blockPosition().offset(300, 0, 0);
                sp.teleportTo(level, p.getX() + 0.5, p.getY() + 2, p.getZ() + 0.5, 0f, 12f);
            });
            case 80 -> server((level, sp) -> {
                BlockPos b0 = sp.blockPosition().offset(-9, 0, 6);
                BlockPos base = new BlockPos(b0.getX(), level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, b0.getX(), b0.getZ()), b0.getZ());
                acdcBase = base;
                for (int x = -3; x < 22; x++) for (int z = -3; z < 6; z++) for (int y = 0; y < 5; y++) {
                    level.setBlock(base.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
                net.minecraft.world.level.block.Block[] row = {
                        io.github.muxue1230.mi.machines.MiBlocks.BLAST_FURNACE_CONTROLLER.get(),
                        io.github.muxue1230.mi.machines.MiBlocks.ELECTRIC_ARC_FURNACE_CONTROLLER.get(),
                        io.github.muxue1230.mi.machines.MiBlocks.SMALL_BOILER_CONTROLLER.get(),
                        io.github.muxue1230.mi.machines.MiBlocks.STEAM_TURBINE_CONTROLLER.get(),
                        io.github.muxue1230.mi.machines.MiBlocks.GAS_TURBINE_CONTROLLER.get(),
                        io.github.muxue1230.mi.machines.MiBlocks.SUBSTATION_CONTROLLER.get(),
                        io.github.muxue1230.mi.machines.MiBlocks.ELECTROLYSIS_PLANT_CONTROLLER.get(),
                        io.github.muxue1230.mi.machines.MiBlocks.PETROCHEMICAL_PLANT_CONTROLLER.get(),
                        io.github.muxue1230.mi.machines.MiBlocks.JAW_CRUSHER_CONTROLLER.get(),
                        io.github.muxue1230.mi.machines.MiBlocks.CRYSTAL_PULLER_CONTROLLER.get()};
                for (int i = 0; i < row.length; i++) {
                    level.setBlock(base.offset(i * 2, 0, 0), row[i].defaultBlockState()
                            .setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, net.minecraft.core.Direction.NORTH)
                            .setValue(io.github.muxue1230.mi.multiblock.block.MiBlockStateProperties.ACTIVE, true), 3);
                }
                // 第二排：创造模式电动机带三节传动轴（在转）、运行中的电动机、鼓风机、水泵
                BlockPos r2 = base.offset(4, 0, -3);
                level.setBlock(r2, io.github.muxue1230.mi.machines.MiPower.CREATIVE_MOTOR.get().defaultBlockState(), 3);
                for (int k = 1; k <= 3; k++) level.setBlock(r2.east(k), io.github.muxue1230.mi.machines.MiPower.SHAFT.get().defaultBlockState()
                        .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS, net.minecraft.core.Direction.Axis.X), 3);
                var pw = net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED;
                level.setBlock(r2.east(6), io.github.muxue1230.mi.machines.MiPower.ELECTRIC_MOTOR.get().defaultBlockState().setValue(pw, true), 2);
                level.setBlock(r2.east(8), io.github.muxue1230.mi.machines.MiPower.AIR_BLOWER.get().defaultBlockState().setValue(pw, true), 2);
                level.setBlock(r2.east(10), io.github.muxue1230.mi.machines.MiPower.WATER_PUMP.get().defaultBlockState().setValue(pw, true), 2);
                System.out.println("[mi-effects] " + level.getBlockState(base) + " light " + level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, base.north()));
                sp.teleportTo(level, base.getX() + 9.5, base.getY() + 3.2, base.getZ() - 6.5, 0f, 20f);
            });
            case 160 -> mc.options.hideGui = true;
            case 180 -> shot("effects_night");
            case 182 -> shot("effects_night_b");
            case 190 -> mc.stop();
            default -> {
            }
        }
    }

    /** 交直流电网（环境变量 MI_GUICHECK_SCENE=acdc）：新方块一排、整流柜界面、电流类型不匹配提示。 */
    private static void acdcScene(Minecraft mc) {
        var hf = net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        switch (tick) {
            case 40 -> server((level, sp) -> {
                sp.setGameMode(GameType.CREATIVE);
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
                level.setDayTime(6000);
                BlockPos base = sp.blockPosition().offset(-4, 0, 4);
                acdcBase = base;
                for (int x = -2; x < 14; x++) for (int z = -2; z < 10; z++) for (int y = 0; y < 4; y++) {
                    level.setBlock(base.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
                var reg = net.minecraft.core.registries.BuiltInRegistries.BLOCK;
                java.util.function.Function<String, net.minecraft.world.level.block.state.BlockState> b =
                        id -> reg.get(net.minecraft.resources.ResourceLocation.parse("mi:" + id)).defaultBlockState();
                // 展示一排（正面朝北，朝着相机）
                String[] row = {"rectifier_cabinet", "inverter_cabinet", "dc_generator", "dc_generator", "power_valve",
                        "rectifier_station_controller", "hvdc_converter_station_controller"};
                for (int i = 0; i < row.length; i++) {
                    var st = b.apply(row[i]);
                    if (st.hasProperty(hf)) st = st.setValue(hf, i == 3 ? Direction.SOUTH : Direction.NORTH);
                    level.setBlock(base.offset(i, 0, 0), st, 3);
                }
                String[] breakers = {"lv_breaker", "lv_dc_breaker", "mv_dc_breaker", "hv_dc_breaker", "ehv_dc_breaker"};
                for (int i = 0; i < breakers.length; i++) level.setBlock(base.offset(i + 1, 1, 0), b.apply(breakers[i]), 3);
                // 工作链：交流 → 整流柜 → 并网变流器（直流送出）
                BlockPos w = base.offset(0, 0, 4);
                level.setBlock(w, MiPower.CREATIVE_GENERATOR.get().defaultBlockState(), 3);
                if (level.getBlockEntity(w) instanceof io.github.muxue1230.mi.machines.power.CreativeSourceBlock.CreativeSourceBlockEntity c)
                    c.setCurrent(io.github.muxue1230.mi.api.energy.CurrentType.AC);
                level.setBlock(w.east(1), MiPower.LV_CABLE.get().defaultBlockState(), 3);
                level.setBlock(w.east(2), b.apply("rectifier_cabinet").setValue(hf, Direction.EAST), 3);
                level.setBlock(w.east(3), MiPower.LV_CABLE.get().defaultBlockState(), 3);
                level.setBlock(w.east(4), MiPower.GRID_TIE_CONVERTER.get().defaultBlockState(), 3);
                if (level.getBlockEntity(w.east(4)) instanceof io.github.muxue1230.mi.machines.power.GridTieConverterBlock.ConverterBlockEntity c) {
                    c.guiButton(sp, 2);
                    c.guiButton(sp, 3);
                }
                // 接错：直流电源 → 并网变流器（交流送出）
                BlockPos m = base.offset(0, 0, 7);
                level.setBlock(m, MiPower.CREATIVE_GENERATOR.get().defaultBlockState(), 3);
                if (level.getBlockEntity(m) instanceof io.github.muxue1230.mi.machines.power.CreativeSourceBlock.CreativeSourceBlockEntity c)
                    c.setCurrent(io.github.muxue1230.mi.api.energy.CurrentType.DC);
                level.setBlock(m.east(1), MiPower.LV_CABLE.get().defaultBlockState(), 3);
                level.setBlock(m.east(2), MiPower.GRID_TIE_CONVERTER.get().defaultBlockState(), 3);
                if (level.getBlockEntity(m.east(2)) instanceof io.github.muxue1230.mi.machines.power.GridTieConverterBlock.ConverterBlockEntity c) c.guiButton(sp, 2);
                sp.teleportTo(level, base.getX() + 3.5, base.getY() + 1.8, base.getZ() - 4.0, 0f, 15f);
            });
            case 60 -> mc.options.hideGui = true;
            case 100 -> shot("acdc_blocks");
            case 105 -> {
                mc.options.hideGui = false;
                server((level, sp) -> sp.teleportTo(level, acdcBase.getX() + 2.5, acdcBase.getY() + 1.0, acdcBase.getZ() + 5.5, 0f, 30f));
            }
            case 110 -> server((level, sp) -> GuiDevices.open(sp, level.getBlockEntity(acdcBase.offset(2, 0, 4))));
            case 150 -> shot("acdc_rectifier");
            case 155 -> server((level, sp) -> GuiDevices.open(sp, level.getBlockEntity(acdcBase.offset(4, 0, 4))));
            case 190 -> shot("acdc_converter_dc");
            case 195 -> server((level, sp) -> GuiDevices.open(sp, level.getBlockEntity(acdcBase.offset(2, 0, 7))));
            case 230 -> shot("acdc_mismatch");
            // 同期：两个交流电源隔着断开的断路器，旁边同步表；另一侧移相 40°、频率高 0.3 Hz
            case 235 -> server((level, sp) -> {
                mc.execute(() -> mc.setScreen(null));
                BlockPos s = acdcBase.offset(8, 0, 4);
                var hf2 = net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN;
                level.setBlock(s, MiPower.CREATIVE_GENERATOR.get().defaultBlockState(), 3);
                level.setBlock(s.east(1), MiPower.LV_CABLE.get().defaultBlockState(), 3);
                level.setBlock(s.east(2), io.github.muxue1230.mi.machines.MiControl.LV_BREAKER.get().defaultBlockState()
                        .setValue(io.github.muxue1230.mi.machines.power.BreakerBlock.OPEN, true), 3);
                level.setBlock(s.east(3), MiPower.LV_CABLE.get().defaultBlockState(), 3);
                level.setBlock(s.east(4), MiPower.CREATIVE_GENERATOR.get().defaultBlockState(), 3);
                level.setBlock(s.east(2).north(), MiPower.SYNCHROSCOPE.get().defaultBlockState(), 3);
                level.setBlock(s.east(2).above(), io.github.muxue1230.mi.machines.MiControl.SYNC_CHECK_RELAY.get().defaultBlockState(), 3);
                level.setBlock(s.above(), io.github.muxue1230.mi.machines.MiControl.GENERATOR_PROTECTION.get().defaultBlockState(), 3);
                for (BlockPos g : new BlockPos[]{s, s.east(4)}) {
                    if (level.getBlockEntity(g) instanceof io.github.muxue1230.mi.machines.power.CreativeSourceBlock.CreativeSourceBlockEntity c)
                        c.setCurrent(io.github.muxue1230.mi.api.energy.CurrentType.AC);
                }
                if (level.getBlockEntity(s.east(4)) instanceof io.github.muxue1230.mi.machines.power.CreativeSourceBlock.CreativeSourceBlockEntity c) {
                    c.shiftPhase(40);
                    c.setFrequencyOffset(0.3);
                }
                sp.teleportTo(level, s.getX() + 2.5, s.getY() + 1.6, s.getZ() - 3.2, 0f, 22f);
            });
            case 270 -> mc.options.hideGui = true;
            case 290 -> shot("acdc_sync_blocks");
            case 295 -> {
                mc.options.hideGui = false;
                server((level, sp) -> GuiDevices.open(sp, level.getBlockEntity(acdcBase.offset(10, 0, 3))));
            }
            case 330 -> shot("acdc_synchroscope");
            case 340 -> mc.stop();
            default -> {}
        }
    }

    private static BlockPos couplerPos = BlockPos.ZERO;

    /** 创造模式电动机 → 现代工业传动轴 → 动力耦合器 → Create 传动杆、齿轮和辊压机。 */
    private static void couplerScene(net.minecraft.server.level.ServerLevel level, net.minecraft.server.level.ServerPlayer sp) {
        level.setDayTime(6000);
        BlockPos base = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                level.getSharedSpawnPos().offset(40, 0, 40));
        for (int x = -12; x < 20; x++) for (int z = -16; z < 16; z++) for (int y = 0; y < 4; y++) {
            level.setBlock(base.offset(x, y, z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        }
        var east = net.minecraft.core.Direction.EAST;
        var facing = net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
        var axis = net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS;
        level.setBlock(base, MiPower.CREATIVE_MOTOR.get().defaultBlockState(), 3);
        level.setBlock(base.east(1), MiPower.SHAFT.get().defaultBlockState().trySetValue(axis, net.minecraft.core.Direction.Axis.X), 3);
        couplerPos = base.east(2);
        level.setBlock(couplerPos, io.github.muxue1230.mi.neoforge.compat.create.CreateCompat.POWER_COUPLER.get().defaultBlockState()
                .setValue(facing, east), 3);
        var reg = net.minecraft.core.registries.BuiltInRegistries.BLOCK;
        java.util.function.Function<String, net.minecraft.world.level.block.Block> b = id -> reg.get(net.minecraft.resources.ResourceLocation.parse(id));
        level.setBlock(base.east(3), b.apply("create:shaft").defaultBlockState().setValue(axis, net.minecraft.core.Direction.Axis.X), 3);
        level.setBlock(base.east(4), b.apply("create:cogwheel").defaultBlockState().setValue(axis, net.minecraft.core.Direction.Axis.X), 3);
        level.setBlock(base.east(5), b.apply("create:shaft").defaultBlockState().setValue(axis, net.minecraft.core.Direction.Axis.X), 3);
        level.setBlock(base.east(6), b.apply("create:gearbox").defaultBlockState().setValue(axis, net.minecraft.core.Direction.Axis.Y), 3);
        level.setBlock(base.east(6).north(), b.apply("create:large_cogwheel").defaultBlockState().setValue(axis, net.minecraft.core.Direction.Axis.Z), 3);
        sp.teleportTo(level, base.getX() + 3.5, base.getY() + 2.4, base.getZ() - 4.5, 0f, 25f);
    }

    private static BlockPos converterPos = BlockPos.ZERO;

    /** 现代工业创造模式发电机 → 并网变流器（送出）→ Mekanism 通用线缆。 */
    private static void mekanismScene(net.minecraft.server.level.ServerLevel level, net.minecraft.server.level.ServerPlayer sp) {
        level.setDayTime(6000);
        BlockPos base = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                level.getSharedSpawnPos().offset(40, 0, 40)).offset(0, 0, 8);
        level.setBlock(base, MiPower.CREATIVE_GENERATOR.get().defaultBlockState(), 3);
        converterPos = base.east();
        level.setBlock(converterPos, MiPower.GRID_TIE_CONVERTER.get().defaultBlockState(), 3);
        if (level.getBlockEntity(converterPos) instanceof io.github.muxue1230.mi.machines.power.GridTieConverterBlock.ConverterBlockEntity c) c.guiButton(sp, 2);
        for (int i = 1; i <= 6; i++) {
            level.setBlock(converterPos.east(i), net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                    net.minecraft.resources.ResourceLocation.parse("mekanism:ultimate_universal_cable")).defaultBlockState(), 3);
        }
        // 美术核对：变流器旁边摆两个动力耦合器（一个正面朝相机、一个背面朝相机）
        if (io.github.muxue1230.mi.neoforge.compat.MiCompat.active("create")) {
            var coupler = io.github.muxue1230.mi.neoforge.compat.create.CreateCompat.POWER_COUPLER.get().defaultBlockState();
            var facing = net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
            level.setBlock(base.west(2), coupler.setValue(facing, net.minecraft.core.Direction.NORTH), 3);
            level.setBlock(base.west(3), coupler.setValue(facing, net.minecraft.core.Direction.SOUTH), 3);
        }
        sp.teleportTo(level, base.getX() + 1.5, base.getY() + 1.6, base.getZ() - 3.5, 0f, 20f);
    }

    private static void ponderScene(Minecraft mc) {
        if (!ModList.get().isLoaded("ponder")) {
            if (tick == 40) mc.stop();
            return;
        }
        net.minecraft.world.level.ItemLike[] items = {io.github.muxue1230.mi.machines.MiTransport.ROBOTIC_ARM.get(),
                io.github.muxue1230.mi.machines.MiBlocks.FLUID_TANK_CONTROLLER.get(), MiPower.WATER_PUMP.get()};
        String only = System.getenv("MI_GUICHECK_PONDER");  // 例如 mi:coke_oven_controller,mi:wafer_fab_controller
        if (only != null) {
            items = java.util.Arrays.stream(only.split(","))
                    .map(id -> (net.minecraft.world.level.ItemLike) net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(id.trim())))
                    .toArray(net.minecraft.world.level.ItemLike[]::new);
        }
        int[] shots = {120, 300, 520};
        int span = 600;
        int start = 40;
        if (tick < start) return;
        int i = (tick - start) / span;
        int local = (tick - start) % span;
        if (i >= items.length) {
            if (local == 10) mc.stop();
            return;
        }
        if (local == 0) io.github.muxue1230.mi.neoforge.compat.ponder.MiPonderPlugin.openForDev(items[i]);
        for (int k = 0; k < shots.length; k++) if (local == shots[k]) shot("ponder_" + i + "_" + k);
    }

    private static void showJei(net.minecraft.resources.ResourceLocation process) {
        if (!ModList.get().isLoaded("jei")) return;
        io.github.muxue1230.mi.neoforge.compat.jei.MiJeiPlugin.showForDev(process);
    }

    /** 与游戏内测试相同的电解车间：2 个电解槽，进料口、出料口、硫酸口、低压能源口 + 创造发电机。 */
    private static void buildPlant(ServerLevel level, BlockPos ctrl) {
        var def = StructureRegistry.INSTANCE.get(MiConstants.id("electrolysis_plant")).orElseThrow();
        Direction f = Direction.NORTH;
        Transform t = new Transform(f, false);
        for (Cell c : def.layout(new int[]{2})) level.setBlock(t.apply(ctrl, c.x(), c.y(), c.z()), stateFor(c.matcher(), f), 3);
        level.setBlock(t.apply(ctrl, -2, 0, 0), MiLogistics.ITEM_INPUT_PORT.get().defaultBlockState(), 3);
        level.setBlock(t.apply(ctrl, -1, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get().defaultBlockState(), 3);
        level.setBlock(t.apply(ctrl, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get().defaultBlockState(), 3);
        level.setBlock(t.apply(ctrl, -1, 1, 0), MiPower.LV_ENERGY_PORT.get().defaultBlockState(), 3);
        level.setBlock(t.apply(ctrl, -1, 1, -1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState(), 3);
        if (level.getBlockEntity(t.apply(ctrl, -2, 0, 0)) instanceof ItemPortBlockEntity in) in.setItem(0, new ItemStack(MiItems.COPPER_ANODE.get(), 16));
        if (level.getBlockEntity(t.apply(ctrl, 1, 0, 0)) instanceof FluidPortBlockEntity acid) {
            acid.tank().fill(new TemperedFluid(MiFluids.SULFURIC_ACID.get(), 8000, Temperature.ofCelsius(25)), false);
        }
    }

    private static BlockState stateFor(BlockMatcher m, Direction facing) {
        return switch (m) {
            case BlockMatcher.Controller ctrl -> ctrl.block().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, facing);
            case BlockMatcher.BlockIs b -> b.block().defaultBlockState();
            case BlockMatcher.TagIs tag -> io.github.muxue1230.mi.machines.MiBlocks.MACHINE_CASING.get().defaultBlockState();
            case BlockMatcher.Port port -> stateFor(port.orElse(), facing);
            default -> Blocks.AIR.defaultBlockState();
        };
    }

    // ---------------------------------------------------------------- 没有存档时自动建一个超平坦世界（CI 上用）

    private static boolean createRequested;
    private static int createWait;

    /** 环境变量 MI_GUICHECK_CREATE=1 时：快速游戏找不到 mi_guicheck 存档，就用创建世界界面建一个超平坦创造模式世界。 */
    private static void autoCreateWorld(Minecraft mc) {
        if (System.getenv("MI_GUICHECK_CREATE") == null || mc.getOverlay() != null) return;
        // In a fresh test directory this screen precedes Quick Play. Use its normal Continue action
        // so the next launch can reopen the same test world without waiting for a click.
        if (("plc_editor".equals(System.getenv("MI_GUICHECK_SCENE")) || "plc_room".equals(System.getenv("MI_GUICHECK_SCENE"))
                || "audio".equals(System.getenv("MI_GUICHECK_SCENE"))
                || "matrix_input".equals(System.getenv("MI_GUICHECK_SCENE"))
                || "matrix".equals(System.getenv("MI_GUICHECK_SCENE")) || "lab".equals(System.getenv("MI_GUICHECK_SCENE")))
                && mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen welcome) {
            welcome.onClose();
            return;
        }
        if (mc.screen instanceof net.minecraft.client.gui.screens.worldselection.CreateWorldScreen cws) {
            if (++createWait < 20) return;
            createWait = -100000;
            var ui = cws.getUiState();
            ui.setName("mi_guicheck");
            ui.setGameMode(net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.SelectedGameMode.CREATIVE);
            ui.setGenerateStructures(false);
            for (var e : ui.getNormalPresetList()) {
                if (e.preset() != null && e.preset().is(net.minecraft.world.level.levelgen.presets.WorldPresets.FLAT)) ui.setWorldType(e);
            }
            try {
                var m = net.minecraft.client.gui.screens.worldselection.CreateWorldScreen.class.getDeclaredMethod("onCreate");
                m.setAccessible(true);
                m.invoke(cws);
            } catch (ReflectiveOperationException ex) {
                ex.printStackTrace();
                mc.stop();
            }
            return;
        }
        if (createRequested || mc.screen == null) return;
        if (mc.getLevelSource().levelExists("mi_guicheck")) return;
        createRequested = true;
        System.out.println("[mi-guicheck] creating flat world mi_guicheck");
        net.minecraft.client.gui.screens.worldselection.CreateWorldScreen.openFresh(mc, new net.minecraft.client.gui.screens.TitleScreen());
    }

    // ---------------------------------------------------------------- Modrinth 画廊（MI_GUICHECK_SCENE=gallery）

    /** 一组并排摆的设施：结构 id 与段数；extra 在设施前面再摆几个单方块。 */
    private record Group(String name, String[] structures, int[] segments, net.minecraft.world.level.block.Block[] extra) {}

    private static final int SPAN = 140;
    private static final java.util.List<BlockPos> groupControllers = new java.util.ArrayList<>();

    private static Group[] galleryGroups() {
        return new Group[]{
                new Group("ironworks", new String[]{"hot_stove", "blast_furnace", "hot_stove"}, new int[]{0, 0, 0}, new net.minecraft.world.level.block.Block[0]),
                new Group("environment", new String[]{"flue_gas_scrubber", "water_treatment_plant", "tailings_pond", "seawater_intake"}, new int[]{0, 0, 0, 0}, new net.minecraft.world.level.block.Block[0]),
                new Group("metalworking", new String[]{"heat_treatment_furnace", "forge_press", "drawing_bench", "cubic_press"}, new int[]{0, 0, 0, 0}, new net.minecraft.world.level.block.Block[0]),
                new Group("uhv", new String[]{"uhv_substation"}, new int[]{0},
                        new net.minecraft.world.level.block.Block[]{MiPower.FLYWHEEL.get(), MiPower.LV_SUPERCAPACITOR.get(), MiPower.MV_SUPERCAPACITOR.get(),
                                MiPower.UHV_CABLE.get(), MiPower.HEAT_PIPE.get()}),
                new Group("re_lab", new String[]{"reverse_engineering_lab"}, new int[]{0}, new net.minecraft.world.level.block.Block[0]),
                new Group("steam_age", new String[]{"steam_engine", "steam_hammer"}, new int[]{0, 0},
                        new net.minecraft.world.level.block.Block[]{MiPower.WATER_WHEEL.get(), MiPower.DC_GENERATOR.get()}),
        };
    }

    private static void galleryScene(Minecraft mc) {
        // 本地玩家的移动由客户端说了算：每 tick 保持飞行、不动，不然传送到半空后会掉回地面
        if (tick > 20) {
            mc.player.getAbilities().flying = true;
            mc.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        }
        if (tick == 2) {
            mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
        }
        if (tick == 20) server((level, sp) -> {
            sp.setGameMode(GameType.CREATIVE);
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            level.setDayTime(6000);
            level.setWeatherParameters(100000, 0, false, false);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE).set(false, level.getServer());
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
            base = sp.blockPosition();
        });
        if (tick < 40) return;
        Group[] groups = galleryGroups();
        int g = (tick - 40) / SPAN;
        int local = (tick - 40) % SPAN;
        if (g < groups.length) {
            Group grp = groups[g];
            BlockPos origin = base.offset(g * 96, 0, 24);
            if (local == 0) {
                mc.options.hideGui = false;
                server((level, sp) -> sp.teleportTo(level, origin.getX() + 0.5, origin.getY() + 4, origin.getZ() - 20.5, 0f, 15f));
            }
            if (local == 15) server((level, sp) -> buildGroup(level, sp, grp, origin));
            if (local == 45) server((level, sp) -> {
                for (BlockPos c : groupControllers) {
                    if (level.getBlockEntity(c) instanceof ControllerBlockEntity be) {
                        boolean ok = be.tryForm(null, true);
                        System.out.println("[mi-gallery] " + grp.name() + " " + level.getBlockState(c).getBlock() + " formed=" + ok);
                    }
                }
            });
            if (local == 100) {
                mc.options.hideGui = true;
                mc.getToasts().clear();
            }
            if (local == 125) shot("gallery_" + grp.name());
            return;
        }
        int t = tick - 40 - groups.length * SPAN;
        switch (t) {
            case 0 -> {
                mc.options.hideGui = false;
                server((level, sp) -> {
                    BlockPos p = base.offset(-12, 0, 0);
                    sp.teleportTo(level, p.getX() + 0.5, p.getY(), p.getZ() - 3.5, 0f, 20f);
                    level.setBlock(p, MiControl.PLC.get().defaultBlockState(), 3);
                    level.setBlock(p.east(), MiControl.DATA_CABLE.get().defaultBlockState(), 3);
                    if (level.getBlockEntity(p) instanceof io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity plc) {
                        plc.setProgram("""
                                # Batching: fill each component up to its recipe amount in turn
                                Target[0] := 400
                                Target[1] := 250
                                Target[2] := 120
                                Total := 0
                                FOR i := 0 TO 2 DO
                                    Total := Total + Target[i]
                                END_FOR
                                CASE Step OF
                                    0..2:
                                        Filled[Step] := Filled[Step] + 10;
                                        IF Filled[Step] >= Target[Step] THEN
                                            Step := Step + 1
                                        END_IF
                                ELSE
                                    Done := 1
                                END_CASE
                                """);
                    }
                    GuiDevices.open(sp, level.getBlockEntity(p));
                });
            }
            case 60 -> shot("gallery_st");
            case 65 -> {
                if (mc.screen instanceof io.github.muxue1230.mi.machines.gui.client.DeviceScreen ds) {
                    mc.setScreen(new io.github.muxue1230.mi.machines.gui.client.PlcDiagramScreen(ds));
                }
            }
            case 95 -> { shot("gallery_st_diagram"); mc.player.closeContainer(); }
            case 100 -> server((level, sp) -> {
                var all = level.getServer().getAdvancements().getAllAdvancements();
                for (var h : all) {
                    String path = h.id().getPath();
                    if (!h.id().getNamespace().equals(MiConstants.MOD_ID)) continue;
                    if (!(path.startsWith("t0/") || path.startsWith("t1/") || path.startsWith("t2/") || path.equals("t3/root"))) continue;
                    for (String c : h.value().criteria().keySet()) sp.getAdvancements().award(h, c);
                }
            });
            case 160 -> {
                var adv = mc.player.connection.getAdvancements();
                var node = adv.getTree().get(MiConstants.id("t1/root"));
                mc.setScreen(new net.minecraft.client.gui.screens.advancements.AdvancementsScreen(adv));
                if (node != null) adv.setSelectedTab(node.holder(), true);
            }
            case 200 -> mc.getToasts().clear();
            case 210 -> shot("gallery_advancements");
            case 220 -> mc.stop();
            default -> {}
        }
    }

    /** 按结构定义把一组设施并排摆在 origin 东边，控制器朝北（朝相机），设施前面再摆 extra 方块。 */
    private static void buildGroup(ServerLevel level, ServerPlayer sp, Group grp, BlockPos origin) {
        groupControllers.clear();
        // 先把这一片清空、铺平（超平坦世界的地面就在 origin 下面一格）
        for (int x = -8; x < 60; x++) for (int z = -40; z < 20; z++) for (int y = 0; y < 24; y++) {
            BlockPos q = origin.offset(x, y, z);
            if (!level.getBlockState(q).isAir()) level.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
        }
        Direction f = Direction.NORTH;
        Transform t = new Transform(f, false);
        int cursor = 0, maxH = 1;
        for (int i = 0; i < grp.structures().length; i++) {
            var def = StructureRegistry.INSTANCE.get(MiConstants.id(grp.structures()[i])).orElseThrow();
            var cells = def.layout(new int[]{grp.segments()[i]});
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
            for (Cell c : cells) {
                BlockPos p = t.apply(BlockPos.ZERO, c.x(), c.y(), c.z());
                minX = Math.min(minX, p.getX());
                maxX = Math.max(maxX, p.getX());
                maxH = Math.max(maxH, p.getY() + 1);
            }
            BlockPos ctrl = origin.offset(cursor - minX, 0, 0);
            for (Cell c : cells) level.setBlock(t.apply(ctrl, c.x(), c.y(), c.z()), galleryState(c.matcher(), f), 3);
            placeRequiredPorts(level, def, cells, t, ctrl, grp.structures()[i]);
            groupControllers.add(ctrl);
            cursor += maxX - minX + 1 + 2;
        }
        for (int k = 0; k < grp.extra().length; k++) {
            level.setBlock(origin.offset(cursor + k * 2, 0, 0), grp.extra()[k].defaultBlockState(), 3);
        }
        int width = cursor - 2 + (grp.extra().length > 0 ? grp.extra().length * 2 : 0);
        // 相机：16:9 画面，竖直半视角 35°（tan≈0.70）、水平半视角 tan≈1.24，按宽和高取能装下的距离，再留些边
        double d = Math.max(width / 2.0 / 1.24 * 1.02, maxH / 2.0 / 0.70 * 1.25) + 1.5;
        double pitch = maxH > 6 ? 12 : 22;
        double camY = origin.getY() + maxH * 0.5 + d * Math.tan(Math.toRadians(pitch));
        sp.teleportTo(level, origin.getX() + width / 2.0, camY, origin.getZ() - d, 0f, (float) pitch);
    }

    private static BlockState galleryState(BlockMatcher m, Direction facing) {
        if (m instanceof BlockMatcher.Slot slot) {
            for (var id : slot.moduleTypes()) {
                var b = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(id);
                if (b.isPresent()) return b.get().defaultBlockState();
            }
            return galleryState(slot.orElse(), facing);
        }
        if (m instanceof BlockMatcher.AnyOf any) return any.options().isEmpty() ? Blocks.AIR.defaultBlockState() : galleryState(any.options().getFirst(), facing);
        return stateFor(m, facing);
    }

    /** 按结构的端口下限把必需的端口（能源口、传动轴口等）装到能放端口的格子上，成型才过得去。 */
    private static void placeRequiredPorts(ServerLevel level, io.github.muxue1230.mi.multiblock.definition.StructureDefinition def,
                                           java.util.List<Cell> cells, Transform t, BlockPos ctrl, String structure) {
        java.util.Set<Cell> used = new java.util.HashSet<>();
        for (var e : def.ports().entrySet()) {
            var type = e.getKey();
            var c = e.getValue();
            java.util.List<io.github.muxue1230.mi.api.multiblock.PortRole> needs = new java.util.ArrayList<>();
            int byRole = 0;
            for (var r : c.minByRole().entrySet()) {
                for (int k = 0; k < r.getValue(); k++) needs.add(r.getKey());
                byRole += r.getValue();
            }
            for (int k = byRole; k < c.min(); k++) needs.add(null);
            for (var role : needs) {
                BlockState port = portBlock(type, role, structure);
                if (port == null) continue;
                for (Cell cell : cells) {
                    if (used.contains(cell) || !(cell.matcher() instanceof BlockMatcher.Port pm) || !pm.types().contains(type)) continue;
                    used.add(cell);
                    level.setBlock(t.apply(ctrl, cell.x(), cell.y(), cell.z()), port, 3);
                    break;
                }
            }
        }
    }

    private static BlockState portBlock(io.github.muxue1230.mi.api.multiblock.PortType type, io.github.muxue1230.mi.api.multiblock.PortRole role, String structure) {
        String tier = structure.startsWith("uhv") ? "uhv_" : structure.startsWith("ehv") ? "ehv_" : structure.startsWith("hv") ? "hv_" : "lv_";
        BlockState best = null;
        int bestScore = Integer.MIN_VALUE;
        for (var b : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            if (!(b instanceof io.github.muxue1230.mi.api.multiblock.PortBlock pb)) continue;
            BlockState st = b.defaultBlockState();
            if (!pb.portType(st).equals(type)) continue;
            var fixed = pb.fixedRole(st);
            if (role != null && fixed.isPresent() && fixed.get() != role) continue;
            var id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b);
            int score = 0;
            if (id.getNamespace().equals(MiConstants.MOD_ID)) score += 10;
            if (id.getPath().startsWith(tier)) score += 5;
            if (id.getPath().contains("output")) score -= 2;
            if (score > bestScore) {
                bestScore = score;
                best = st;
            }
        }
        return best;
    }
}
