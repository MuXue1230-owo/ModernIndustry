package io.github.muxue1230.mi.neoforge.compat.jade;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.core.gui.GuiDevice;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import io.github.muxue1230.mi.machines.gui.FacilitySync;
import io.github.muxue1230.mi.multiblock.block.ControllerBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

import java.util.Locale;

/**
 * Jade：准星对着设施控制器显示运行状态、原因、进度、流体和关键数据；对着设备显示界面里的同一份信息
 * （由 {@link GuiDevice#writeGui} 提供，界面与 Jade 不会对不上）。
 */
@WailaPlugin
public class MiJadePlugin implements IWailaPlugin {
    static final ResourceLocation FACILITY = MiConstants.id("facility");
    static final ResourceLocation DEVICE = MiConstants.id("device");

    @Override
    public void register(IWailaCommonRegistration r) {
        r.registerBlockDataProvider(Facility.INSTANCE, ControllerBlockEntity.class);
        r.registerBlockDataProvider(Device.INSTANCE, BlockEntity.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration r) {
        r.registerBlockComponent(Facility.INSTANCE, ControllerBlock.class);
        r.registerBlockComponent(Device.INSTANCE, Block.class);
        r.registerBlockComponent(Pipe.INSTANCE, io.github.muxue1230.mi.logistics.pipe.PipeBlock.class);
        r.registerBlockComponent(Member.INSTANCE, Block.class);
    }

    /** 管道：耐温、耐压、额定流量，腐蚀等级（只读方块状态，不需要服务端数据）。 */
    enum Pipe implements IBlockComponentProvider {
        INSTANCE;

        @Override
        public void appendTooltip(ITooltip t, BlockAccessor accessor, IPluginConfig config) {
            if (!(accessor.getBlock() instanceof io.github.muxue1230.mi.logistics.pipe.PipeBlock pipe)) return;
            t.add(Component.translatable("mi.jade.pipe_rating", Math.round(Temperature.toCelsius(pipe.maxTemperature())),
                    Math.round(io.github.muxue1230.mi.api.unit.Units.toBar(pipe.maxPressure())), pipe.mbPerSecond()).withStyle(ChatFormatting.GRAY));
            if (pipe.corrosionResistant()) {
                t.add(Component.translatable("mi.jade.corrosion_resistant").withStyle(ChatFormatting.AQUA));
            } else {
                int c = accessor.getBlockState().getValue(io.github.muxue1230.mi.logistics.pipe.PipeBlock.CORROSION);
                if (c > 0) t.add(Component.translatable("mi.jade.corrosion", c).withStyle(c >= 3 ? ChatFormatting.RED : ChatFormatting.GOLD));
            }
        }

        @Override
        public ResourceLocation getUid() {
            return MiConstants.id("pipe");
        }
    }

    static Component parse(String json, HolderLookup.Provider registries) {
        try {
            Component c = Component.Serializer.fromJson(json, registries);
            if (c == null) return Component.empty();
            // 客户端配置的显示单位（°C / K、bar / kPa）
            if (!io.github.muxue1230.mi.core.config.MiClientConfig.convertsUnits()) return c;
            String text = c.getString();
            String converted = io.github.muxue1230.mi.core.config.MiClientConfig.convertUnits(text);
            return converted.equals(text) ? c : Component.literal(converted).withStyle(c.getStyle());
        } catch (RuntimeException e) {
            return Component.literal(json);
        }
    }

    static Component fluidLine(Component name, CompoundTag f) {
        MutableComponent line = name.copy().append(": ");
        if (!f.contains("fluid") || f.getLong("amount") <= 0) return line.append(Component.translatable("mi.gui.empty").withStyle(ChatFormatting.DARK_GRAY));
        Fluid fluid = BuiltInRegistries.FLUID.get(ResourceLocation.parse(f.getString("fluid")));
        return line.append(new FluidStack(fluid, 1).getHoverName())
                .append(String.format(Locale.ROOT, " %,d / %,d mB · ", f.getLong("amount"), f.getLong("cap"))
                        + io.github.muxue1230.mi.core.config.MiClientConfig.temperature(Temperature.toCelsius(f.getInt("temp")), 0));
    }

    static void progress(ITooltip t, double p) {
        if (p >= 0) t.add(Component.translatable("mi.gui.progress").append(": " + Math.round(p * 100) + "%"));
    }

    enum Facility implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public void appendServerData(CompoundTag data, BlockAccessor accessor) {
            if (accessor.getBlockEntity() instanceof ControllerBlockEntity be && be.getLevel() != null) {
                data.put("mi_facility", FacilitySync.build(be));
            }
        }

        @Override
        public void appendTooltip(ITooltip t, BlockAccessor accessor, IPluginConfig config) {
            appendFacility(t, accessor.getServerData().getCompound("mi_facility"), accessor.getLevel().registryAccess());
        }

        /** 设施状态（控制器和结构里其他格子共用）。 */
        static void appendFacility(ITooltip t, CompoundTag d, HolderLookup.Provider reg) {
            if (d.isEmpty()) return;
            if (!"formed".equals(d.getString("state"))) {
                t.add(Component.translatable("mi.gui.unformed").withStyle(ChatFormatting.RED));
                ListTag errors = d.getList("errors", Tag.TAG_STRING);
                if (!errors.isEmpty()) t.add(parse(errors.getString(0), reg).copy().withStyle(ChatFormatting.GRAY));
                return;
            }
            String status = d.getString("status");
            ChatFormatting color = switch (status) {
                case "running" -> ChatFormatting.GREEN;
                case "blocked" -> ChatFormatting.GOLD;
                case "fault" -> ChatFormatting.RED;
                default -> ChatFormatting.GRAY;
            };
            MutableComponent line = Component.translatable("mi.machine_status." + status).withStyle(color);
            String reason = d.getString("reason");
            if (!reason.isEmpty() && !reason.endsWith(".none")) line.append(Component.literal(" · ").withStyle(ChatFormatting.GRAY))
                    .append(Component.translatable(reason).withStyle(ChatFormatting.GRAY));
            t.add(line);
            if (d.contains("progress")) progress(t, d.getDouble("progress"));
            for (Tag x : d.getList("fluids", Tag.TAG_COMPOUND)) {
                CompoundTag f = (CompoundTag) x;
                if (f.getLong("amount") > 0) t.add(fluidLine(Component.translatable(f.getString("block")), f));
            }
            ListTag dp = d.getList("dp", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(4, dp.size()); i++) {
                CompoundTag p = dp.getCompound(i);
                t.add(Component.translatableWithFallback("mi.datapoint." + p.getString("k"), p.getString("k"))
                        .withStyle(ChatFormatting.GRAY).append(": " + p.getString("v")));
            }
        }

        @Override
        public ResourceLocation getUid() {
            return FACILITY;
        }
    }

    /** 结构里除控制器以外的任意一格：显示它属于哪个设施和设施的状态（向服务端按格子查询，见 MemberStatus）。 */
    enum Member implements IBlockComponentProvider {
        INSTANCE;

        @Override
        public void appendTooltip(ITooltip t, BlockAccessor accessor, IPluginConfig config) {
            if (accessor.getBlock() instanceof ControllerBlock) return;
            var r = io.github.muxue1230.mi.neoforge.MemberStatus.get(accessor.getPosition());
            if (r == null || !r.member()) return;
            t.add(Component.translatable("mi.jade.member_of", Component.translatable(r.nameKey())).withStyle(ChatFormatting.AQUA));
            Facility.appendFacility(t, r.facility(), accessor.getLevel().registryAccess());
        }

        @Override
        public ResourceLocation getUid() {
            return MiConstants.id("member");
        }
    }

    enum Device implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public void appendServerData(CompoundTag data, BlockAccessor accessor) {
            if (accessor.getBlockEntity() instanceof GuiDevice d && accessor.getLevel() != null) {
                GuiWriter w = new GuiWriter(accessor.getLevel().registryAccess());
                d.writeGui(w);
                data.put("mi_device", w.build());
            }
        }

        @Override
        public boolean shouldRequestData(BlockAccessor accessor) {
            return accessor.getBlockEntity() instanceof GuiDevice;
        }

        @Override
        public void appendTooltip(ITooltip t, BlockAccessor accessor, IPluginConfig config) {
            CompoundTag d = accessor.getServerData().getCompound("mi_device");
            if (d.isEmpty()) return;
            var reg = accessor.getLevel().registryAccess();
            for (Tag x : d.getList("widgets", Tag.TAG_COMPOUND)) {
                CompoundTag w = (CompoundTag) x;
                switch (w.getString("w")) {
                    case "value" -> t.add(parse(w.getString("name"), reg).copy().withStyle(ChatFormatting.GRAY)
                            .append(": ").append(parse(w.getString("value"), reg).copy().withStyle(ChatFormatting.WHITE)));
                    case "line" -> t.add(parse(w.getString("text"), reg));
                    case "bar" -> t.add(parse(w.getString("name"), reg).copy().withStyle(ChatFormatting.GRAY)
                            .append(": ").append(parse(w.getString("tip"), reg)));
                    case "fluid" -> t.add(fluidLine(parse(w.getString("name"), reg), w));
                    default -> {}
                }
            }
            progress(t, d.getDouble("progress"));
        }

        @Override
        public ResourceLocation getUid() {
            return DEVICE;
        }
    }
}
