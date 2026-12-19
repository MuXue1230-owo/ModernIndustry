package io.github.muxue1230.mi.machines;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.machines.logic.ProcessMachineLogic;
import io.github.muxue1230.mi.machines.logic.ResearchLabLogic;
import io.github.muxue1230.mi.energy.MiEnergy;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.material.MiMaterials;
import io.github.muxue1230.mi.multiblock.MiMultiblock;
import io.github.muxue1230.mi.process.MiProcess;

/**
 * 与加载器无关的总入口：按依赖方向初始化各模块。平台实现（mi-neoforge）在模组构造阶段调用一次。
 */
public final class MiCommon {
    private MiCommon() {}

    public static void init() {
        MiCore.init();
        MiMachinesContent.init();
        MiMaterials.init();
        MiMultiblock.init();
        MiProcess.init();
        MiEnergy.init();
        MiLogistics.init();
        MiApi.structures().registerLogicType(ProcessMachineLogic.TYPE, ProcessMachineLogic::new);
        MiApi.structures().registerLogicType(ResearchLabLogic.TYPE, ResearchLabLogic::new);
        io.github.muxue1230.mi.machines.control.plc.MiDataCommands.register();
        io.github.muxue1230.mi.machines.control.plc.PlcScans.register();
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.FluidTankLogic.TYPE, io.github.muxue1230.mi.machines.logic.FluidTankLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.line.LineStationLogic.TYPE, io.github.muxue1230.mi.machines.line.LineStationLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.SubstationLogic.TYPE, io.github.muxue1230.mi.machines.logic.SubstationLogic::new);
        io.github.muxue1230.mi.machines.effect.ContactHazards.init();
        io.github.muxue1230.mi.machines.logic.FacilityStorage.init();
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.PowerConversionLogic.TYPE, io.github.muxue1230.mi.machines.logic.PowerConversionLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.BatteryBankLogic.TYPE, io.github.muxue1230.mi.machines.logic.BatteryBankLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.GasTurbineLogic.TYPE, io.github.muxue1230.mi.machines.logic.GasTurbineLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.SteamTurbineLogic.TYPE, io.github.muxue1230.mi.machines.logic.SteamTurbineLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.PetrochemicalPlantLogic.TYPE, io.github.muxue1230.mi.machines.logic.PetrochemicalPlantLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.CopperZincPlantLogic.TYPE, io.github.muxue1230.mi.machines.logic.CopperZincPlantLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.MachiningCenterLogic.TYPE, io.github.muxue1230.mi.machines.logic.MachiningCenterLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.AssemblyStationLogic.TYPE, io.github.muxue1230.mi.machines.logic.AssemblyStationLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.OilPumpLogic.TYPE, io.github.muxue1230.mi.machines.logic.OilPumpLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.MiningRigLogic.TYPE, io.github.muxue1230.mi.machines.logic.MiningRigLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.SeawaterIntakeLogic.TYPE, io.github.muxue1230.mi.machines.logic.SeawaterIntakeLogic::new);
        MiApi.structures().registerLogicType(io.github.muxue1230.mi.machines.logic.SteamEngineLogic.TYPE, io.github.muxue1230.mi.machines.logic.SteamEngineLogic::new);
    }

    /** 设施内容的注册要先于方块实体类型（控制器列表），所以放在框架初始化之前。 */
    private static final class MiMachinesContent {
        static void init() {
            MiBlocks.init();
            MiItems.init();
            MiFluids.init();
            MiPower.init();
            MiLine.init();
            MiControl.init();
            MiTransport.init();
            MiWorldGen.init();
            io.github.muxue1230.mi.machines.env.MiEnvironment.init();
            io.github.muxue1230.mi.platform.MiPlatform.get().events().registerServerReloadListener(
                    io.github.muxue1230.mi.api.MiConstants.id("research_topics"), io.github.muxue1230.mi.machines.research.ResearchTopics.INSTANCE);
            io.github.muxue1230.mi.platform.MiPlatform.get().events().registerServerReloadListener(
                    io.github.muxue1230.mi.api.MiConstants.id("plc_library"), io.github.muxue1230.mi.machines.control.plc.PlcLibrary.INSTANCE);
            io.github.muxue1230.mi.platform.MiPlatform.get().events().registerServerReloadListener(
                    io.github.muxue1230.mi.api.MiConstants.id("plc_headers"), io.github.muxue1230.mi.machines.control.plc.PlcHeaders.INSTANCE);
            io.github.muxue1230.mi.platform.MiPlatform.get().events().registerServerReloadListener(
                    io.github.muxue1230.mi.api.MiConstants.id("plc_cpu_profiles"), io.github.muxue1230.mi.machines.control.plc.PlcCpuProfiles.INSTANCE);
            io.github.muxue1230.mi.machines.gui.MiMenus.init();
        }
    }
}
