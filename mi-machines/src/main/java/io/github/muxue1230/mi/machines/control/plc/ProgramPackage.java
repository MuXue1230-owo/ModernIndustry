package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.control.DataLabeled;
import io.github.muxue1230.mi.logistics.pipe.ValveBlock;
import io.github.muxue1230.mi.machines.control.SensorBlock;
import io.github.muxue1230.mi.machines.power.BreakerBlock;
import io.github.muxue1230.mi.machines.power.GearboxBlock;
import io.github.muxue1230.mi.machines.power.WaterPumpBlock;
import io.github.muxue1230.mi.machines.transport.ConveyorBlock;
import io.github.muxue1230.mi.machines.transport.FunnelBlock;
import io.github.muxue1230.mi.machines.transport.RoboticArmBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.plc.frontend.ProgramText;

import java.util.List;

/** 游戏侧程序包入口。文本格式和匹配算法由 mi-plc 实现，实体识别留在宿主。 */
public final class ProgramPackage extends ProgramText {
    public static final ProgramPackage EMPTY = new ProgramPackage(ProgramText.EMPTY);

    private ProgramPackage(ProgramText text) {
        super(text.formatVersion(), text.name(), text.author(), text.license(), text.target(),
                text.requires(), text.kind(), text.binds(), text.params(), text.uses(), text.language(), text.isa());
    }

    public ProgramPackage(int formatVersion, String name, String author, String license, String target,
                          String requires, String kind, List<BindSpec> binds, List<ParamSpec> params, List<String> uses) {
        super(formatVersion, name, author, license, target, requires, kind, binds, params, uses);
    }

    public static ProgramPackage parse(String source) {
        ProgramText text = ProgramText.parse(source);
        return text == ProgramText.EMPTY ? EMPTY : new ProgramPackage(text);
    }

    /** 返回数据网络设备的标准化类型标识（多方块为结构 ID，单方块为设备类别名）。 */
    public static String deviceType(DataLabeled d) {
        if (d instanceof ControllerBlockEntity c) {
            return c.definitionId() != null ? c.definitionId().toString() : "controller";
        }
        if (d instanceof ValveBlock.ValveBlockEntity) return "valve";
        if (d instanceof SensorBlock.SensorBlockEntity) return "sensor";
        if (d instanceof ConveyorBlock.ConveyorBlockEntity) return "conveyor";
        if (d instanceof FunnelBlock.FunnelBlockEntity) return "funnel";
        if (d instanceof RoboticArmBlock.ArmBlockEntity) return "arm";
        if (d instanceof WaterPumpBlock.PumpBlockEntity) return "pump";
        if (d instanceof BreakerBlock.BreakerBlockEntity) return "breaker";
        if (d instanceof GearboxBlock.GearboxBlockEntity) return "gearbox";
        if (d instanceof PlcBlock.PlcBlockEntity p) return p.central() ? "central" : "plc";
        return "device";
    }
}
