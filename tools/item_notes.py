"""中间物品的手写说明（物品提示框里名称下面那一两行灰字）。

每条 (英文, 中文)，"\\n" 分行；一行尽量不超过 24 个汉字 / 40 个英文字符，
免得提示框拉得太宽。写的是"这是什么、从哪来、拿去干什么"，
配方细节交给 JEI，不在这里重复。

运行 python3 tools/item_notes.py 把说明写进 zh_cn.json / en_us.json
（键 item.mi.<名字>.desc），再检查每个名字都是已注册的物品。
"""

import json
import os
import sys

NOTES = {
    # ---- 矿物 ----
    "bauxite": ("Aluminium ore. Crush, then wash it\nin the flotation plant.",
                "铝的矿石。破碎后进浮选机组洗矿"),
    "bituminous_coal": ("Coking coal. A coke oven turns it into\ncoke, coal tar and coke oven gas.",
                        "炼焦煤。焦炉里炼成焦炭，副产煤焦油和焦炉煤气"),
    "cassiterite": ("Tin ore. Crushed cassiterite smelts\nstraight to tin in a brick furnace.",
                    "锡的矿石。破碎后在砖砌熔炉里直接炼锡"),
    "chalcopyrite": ("Copper ore. Crush it, float it to\nconcentrate, then smelt.",
                     "铜的矿石。破碎、浮选成铜精矿再冶炼"),
    "chromite": ("Chromium ore. Crushed chromite and coke\nmake ferrochrome in the arc furnace.",
                 "铬的矿石。破碎后和焦炭进电弧炉炼高碳铬铁"),
    "cryolite": ("Flux for aluminium smelting. Melt it\nin the arc furnace for the pot line.",
                 "电解铝的熔剂。在电弧炉里熔化后送进铝电解槽"),
    "fluorite": ("Fluorine source. The alumina refinery\nturns it into cryolite.",
                 "氟的来源。氧化铝精炼厂用它做冰晶石"),
    "graphite": ("Pure carbon. Feeds tungsten carbide,\nbattery cells and diamond synthesis.",
                 "纯碳。做碳化钨、电池模块和人造金刚石"),
    "hematite": ("Iron ore, the red kind. Crushes to\ncrushed iron ore.",
                 "红色的铁矿石。破碎后就是碎铁矿"),
    "magnetite": ("Magnetic iron ore. Crushes to crushed\niron ore.",
                  "带磁性的铁矿石。破碎后就是碎铁矿"),
    "native_sulfur": ("Burn it in the copper-zinc plant\nfor sulfur dioxide, then acid.",
                      "在铜锌冶炼厂里烧成二氧化硫，再去制酸"),
    "pentlandite": ("Nickel ore. Its concentrate carries a\nlittle copper concentrate too.",
                    "镍的矿石。浮选时还会顺带出一点铜精矿"),
    "rock_salt": ("Salt. Dissolve it for brine, or use it\nto roast vanadium out of slag.",
                  "盐。溶成盐水，或拿去钠化焙烧提钒"),
    "sperrylite": ("Platinum ore. Smelt with coke to\nplatinum-group matte.",
                   "铂的矿石。和焦炭一起冶炼成铂族冰铜"),
    "sphalerite": ("Zinc ore. Its flotation also gives\ngalena concentrate for lead.",
                   "锌的矿石。浮选时顺带出方铅精矿，可以炼铅"),

    # ---- 破碎和选矿 ----
    "crushed_bauxite": ("Washing it gives bauxite concentrate,\nplus gallium slag and tailings.",
                        "洗矿得铝土精矿，顺带出镓渣和尾矿"),
    "crushed_chromite": ("Goes into the arc furnace with coke\nfor ferrochrome.",
                         "和焦炭一起进电弧炉炼高碳铬铁"),
    "crushed_copper_ore": ("Smelts directly in a brick furnace,\nor float it to copper concentrate.",
                           "能直接进砖砌熔炉，也可以先浮选成铜精矿"),
    "crushed_iron_ore": ("Smelts directly in a brick furnace,\nor float it to iron concentrate.",
                         "能直接进砖砌熔炉，也可以先浮选成铁精矿"),
    "crushed_nickel_ore": ("Float it to nickel concentrate.",
                           "浮选成镍精矿"),
    "crushed_tin_ore": ("Smelts to tin in a brick furnace, or\nwith crushed copper ore to bronze.",
                        "砖砌熔炉里炼锡；和碎铜矿一起炼青铜"),
    "crushed_wolframite": ("From ancient debris. Float it to\ntungsten concentrate.",
                           "远古残骸破碎所得。浮选成钨精矿"),
    "crushed_zinc_ore": ("Float it to zinc concentrate and\ngalena concentrate.",
                         "浮选成锌精矿和方铅精矿"),
    "iron_ore_slurry": ("Ground but not yet separated. Put it\nback in flotation when you have reagent.",
                        "磨好还没分选的矿浆。有浮选药剂后再进浮选机组"),
    "bauxite_concentrate": ("Bayer process feed for the alumina\nrefinery.",
                            "氧化铝精炼厂拜耳法的原料"),
    "copper_concentrate": ("Smelt in the copper-zinc plant to\ncopper anodes.",
                           "进铜锌冶炼厂炼成粗铜阳极板"),
    "galena_concentrate": ("Lead ore concentrate. Smelt it with\ncoke for lead ingots.",
                           "铅的精矿。和焦炭一起冶炼成铅锭"),
    "iron_concentrate": ("Blast furnace or direct reduction\nfeed.",
                         "高炉或直接还原竖炉的原料"),
    "nickel_concentrate": ("Electrowin it to nickel ingots.",
                           "电解沉积成镍锭"),
    "sulfur_concentrate": ("Pyrite. Roast it for sulfur dioxide.",
                           "硫铁矿。焙烧出二氧化硫"),
    "tungsten_concentrate": ("Leach it with caustic soda and\nammonia to ammonium paratungstate.",
                             "用烧碱和氨浸出成仲钨酸铵"),
    "zinc_concentrate": ("Roast it to zinc calcine.",
                         "焙烧成锌焙砂"),
    "tailings": ("Flotation waste. Crush it back to sand\nand gravel, or bury it in a tailings pond.",
                 "选矿废料。破碎回沙子砂砾，或送尾矿库"),
    "quartz_sand": ("Cleaned silica. Glass, industrial\nsilicon, ceramic shells, components.",
                    "洗净的硅砂。做玻璃、工业硅、型壳、电子元件"),
    "gallium_slag": ("Bauxite washing byproduct. Leach it\nfor gallium.",
                     "洗铝土矿的副产物。电解浸出镓"),
    "vanadium_titanium_slag": ("Iron ore byproduct with vanadium and\ntitanium in it.",
                               "选铁矿的副产物，含钒和钛"),

    # ---- 冶金中间品 ----
    "alumina": ("Aluminium oxide. Pot line feed; also\nused in ceramics and thermocouples.",
                "氧化铝。铝电解槽的原料，也做陶瓷和热电偶"),
    "ammonium_paratungstate": ("Calcine it in a brick furnace to\ntungsten oxide.",
                               "在砖砌熔炉里煅烧成氧化钨"),
    "tungsten_oxide": ("Reduce it with hydrogen to tungsten\ndust.",
                       "用氢气还原成钨粉"),
    "tungsten_carbide_dust": ("Sinter with nickel into carbide tools\nand dies.",
                              "和镍一起烧结成硬质合金刀具和拉拔模"),
    "vanadium_pentoxide": ("Catalyst beds, vanadium electrolyte,\nand the alloy in high-speed steel.",
                           "做催化床、钒电解液，也是高速钢的合金元素"),
    "coke": ("Fuel and reducing agent for the blast\nfurnace and arc furnace.",
             "高炉和电弧炉的燃料兼还原剂"),
    "coke_dust": ("Mix with coal tar in a coke oven for\nanodes and electrodes.",
                  "和煤焦油一起在焦炉里压成阳极和电极"),
    "carbon_anode": ("Consumed by the aluminium pot line.",
                     "铝电解槽的消耗件"),
    "carbon_electrode": ("Arc furnace and flow battery part.",
                         "电弧炉和液流电池的部件"),
    "copper_anode": ("Blister copper. Electrorefine it to\npure copper.",
                     "粗铜。电解精炼成纯铜"),
    "zinc_calcine": ("Electrowin it to zinc ingots.",
                     "电解沉积成锌锭"),
    "lead_ingot": ("Cable sheathing and lead-acid\nbattery modules.",
                   "做电缆铅护套和铅酸电池模块"),
    "ferrochrome": ("Chromium for stainless steel, alloy\nsteel and superalloy.",
                    "不锈钢、合金钢、高温合金里的铬从这里来"),
    "sponge_iron": ("Direct-reduced iron. Melt it to steel\nin the arc furnace.",
                    "直接还原铁。进电弧炉熔成钢水"),
    "titanium_sponge": ("Titanium for superconducting wire.",
                        "做超导线用的钛"),
    "pgm_matte": ("Refine it to platinum, rhodium and\niridium dust.",
                  "精炼出铂、铑、铱粉"),
    "metallurgical_silicon": ("Turn it into trichlorosilane on the\nway to polysilicon.",
                              "先做成三氯氢硅，再提纯成多晶硅"),
    "gallium": ("For gallium nitride LED chips.",
                "做氮化镓发光芯片"),
    "slag": ("Furnace waste. Grind it to slag\npowder for cement.",
             "炉子出的渣。磨成矿渣粉做水泥"),
    "slag_powder": ("Burn with limestone or ash in a brick\nfurnace for cement.",
                    "和石灰石或灰渣一起进砖砌熔炉烧水泥"),
    "steel_slag": ("Converter slag. Crush it into bone\nmeal.",
                   "转炉钢渣。破碎后能当骨粉"),
    "ash": ("Boiler ash. Cement filler, or bury it\nin a tailings pond.",
            "锅炉灰。掺进水泥，或送尾矿库"),
    "eaf_dust": ("Arc furnace dust. Recover the zinc in\na chemical reactor.",
                 "电弧炉烟尘。在反应釜里回收锌"),
    "red_mud": ("Bayer process residue. Bake it into\nbricks or store it in a tailings pond.",
                "拜耳法的残渣。烧砖，或送尾矿库"),
    "sludge": ("Water treatment residue. Store it in\na tailings pond.",
               "水处理留下的泥。送尾矿库"),
    "cement": ("Mix it into concrete powder.",
               "拌成混凝土粉"),
    "gypsum": ("Scrubber byproduct. Goes into soil\nconditioner.",
               "烟气脱硫的副产物。做土壤改良剂"),
    "soil_conditioner": ("Use on dirt or farmland to clean soil\npollution in that chunk.",
                         "对泥土或耕地用，减少所在区块的土壤污染"),
    "rock_wool": ("Insulation for hot facilities and\nsubstations.",
                  "高温设施和变电站用的保温材料"),
    "mixed_scrap": ("Shredded junk. Magnetic separation\nsplits iron, steel and nonferrous.",
                    "破碎的杂物。磁选分出铁、钢和有色废料"),
    "nonferrous_scrap": ("Eddy current separation sorts out\ncopper, aluminium, zinc, brass, plastic.",
                         "涡电流分选出铜、铝、锌、黄铜和塑料"),
    "galvanized_steel_plate": ("Zinc-coated steel plate. Another way\nto make machine casings.",
                               "镀锌的钢板。机器外壳的另一种做法"),

    # ---- 化工 ----
    "polyethylene": ("Plastic. Circuit boards, filters,\nor pyrolyse it back to naphtha.",
                     "塑料。做覆铜板和过滤器，也能裂解回石脑油"),
    "polypropylene": ("Plastic. Draw it into string.",
                      "塑料。拉成线"),
    "synthetic_rubber": ("Insulation for high-voltage cable.",
                         "高压导线的绝缘层"),
    "polymerization_catalyst": ("Usually comes back after a batch, but\nnot always. Keep a few spare.",
                                "多数批次会还回来，偶尔损耗，备几份"),
    "fe_ni_catalyst": ("Solvent for diamond synthesis. Usually\ncomes back after a press.",
                       "合成金刚石的触媒，压完多半会还回来"),
    "industrial_diamond": ("Crush it for diamond dust, or use it\nfor drawing dies.",
                           "破碎成金刚石粉，或做拉拔模"),
    "diamond_dust": ("Plated onto steel wire for diamond\nwire saws.",
                     "镀在钢丝上做金刚石线锯"),

    # ---- 半导体 ----
    "polysilicon": ("Grow it into a single-crystal boule.",
                    "拉成单晶硅棒"),
    "quartz_crucible": ("Holds the melt in the crystal puller.",
                        "单晶炉里装硅液的坩埚"),
    "silicon_boule": ("Slice it into wafers with a diamond\nwire saw.",
                      "用金刚石线锯切成晶圆"),
    "silicon_wafer": ("Base for every chip: circuits,\nprocessors, IGBT valves, LED chips.",
                      "所有芯片的底子：\n集成电路、处理器、IGBT、LED"),
    "diamond_wire": ("Slices boules into wafers.",
                     "把硅棒切成晶圆"),
    "gold_bonding_wire": ("Connects the die to its pins.",
                          "连接芯片和引脚"),
    "integrated_circuit": ("The chip in control boards and\nprogrammable controllers.",
                           "控制板和可编程控制器里的芯片"),
    "high_speed_processor": ("CISC II. Requires a tier II\nprocessor dossier.",
                             "CISC II 处理器，量产需要 II 级处理器资料"),
    "gan_led_chip": ("Package it with glowstone into a\nwhite LED.",
                     "和萤石粉一起封装成白光 LED"),
    "white_led": ("Light source for lamps, telemetry\nboards and microscopes.",
                  "灯、遥测看板和显微镜的光源"),
    "frequency_reference": ("Keeps distant devices in step. Used in\nPMUs and microwave relays.",
                            "让远处的设备对齐时间。用在 PMU 和微波中继"),
    "quartz_lens": ("Optics for the microscopy station.",
                    "显微观察台的镜片"),
    "thermoelectric_leg": ("Turns a temperature difference into\nvoltage.",
                           "把温差变成电压"),
    "pt_rh_thermocouple": ("Reads up to 1800 °C, for the hottest\nmachines.",
                           "量得到 1800 °C，用在最热的机器上"),

    # ---- 机械零件 ----
    "bolt": ("Fastener for assemblies.",
             "组件用的紧固件"),
    "bearing": ("Lets shafts spin. Motors and\nspindles.",
                "让轴转起来。电动机和主轴都要"),
    "steel_ball": ("Press into a steel pipe for a\nbearing.",
                   "压进钢管做轴承"),
    "bronze_bushing": ("Cheaper stand-in for a bearing in\nmotors and gearboxes.",
                       "电动机和齿轮箱里能代替轴承，便宜些"),
    "machined_shaft": ("Precision shaft for motors, pumps\nand agitators.",
                       "电动机、泵和搅拌器的精密轴"),
    "motor_housing": ("Shell of an electric motor.",
                      "电动机的外壳"),
    "motor_assembly": ("A finished motor. Drives pumps,\nagitators and reactors.",
                       "装好的电动机。带泵、搅拌器和反应釜"),
    "pump_casing": ("Shell of a centrifugal pump.",
                    "离心泵的外壳"),
    "pump_assembly": ("A finished pump. Most fluid\nfacilities need one.",
                      "装好的泵。多数流体设施都要"),
    "turbine_blade": ("Steel blade for steam turbines and\nagitators.",
                      "汽轮机和搅拌器的钢叶片"),
    "superalloy_turbine_blade": ("Survives gas turbine heat. Cast in a\nceramic shell.",
                                 "扛得住燃气轮机的高温。在陶瓷型壳里铸出"),
    "ceramic_shell": ("Investment casting mould for turbine\nblades.",
                      "铸透平叶片的熔模型壳"),
    "superconducting_wire": ("Zero-loss wire for superconducting\ncable and the factory controller.",
                             "零损耗导线。做超导电缆和工厂中控"),
    "arc_contact": ("Survives the arc when a UHV breaker\nopens.",
                    "UHV 断路器分闸时扛住电弧的触头"),

    # ---- 工具和模具 ----
    "carbon_tool_steel_tool": ("First cutting tool. Harden it in the\nheat treatment furnace to last longer.",
                               "最早的刀具。热处理淬硬后更耐用"),
    "hss_tool": ("High-speed steel. One tier above tool\nsteel; drawing dies need it.",
                 "高速钢。比碳素工具钢高一级，做拉拔模要用"),
    "carbide_tool": ("Hardest cutting tool. Lathes, mills,\ngrinders and drill presses need it.",
                     "最硬的刀具。车床、铣床、磨床、钻床都要"),
    "drawing_die": ("Drawing bench wear part. Wire and\nrod pass through it.",
                    "拉拔机的易损件，线材和棒材从这里拉出来"),
    "carbide_drawing_die": ("Carbide die that wears much slower.",
                            "硬质合金拉拔模，磨损慢得多"),
    "flat_roll": ("Rolling mill roll for plate.",
                  "轧板用的轧辊"),
    "groove_roll": ("Rolling mill roll for rod and wire.",
                    "轧棒材和线材的轧辊"),
    "piercing_roll": ("Rolling mill roll that pierces\nseamless pipe.",
                      "穿孔轧无缝管用的轧辊"),

    # ---- 电子 ----
    "electronic_component": ("Basic passive parts for control\nboards.",
                             "控制板上的基础元件"),
    "circuit_board": ("Copper-clad board. Etched into a\ncontrol board.",
                      "覆铜板。装上元件就是控制板"),
    "control_board": ("Brains of most machines. Upgrade it\nwith an integrated circuit.",
                      "多数机器的大脑。加集成电路升级"),
    "advanced_control_board": ("For the most complex machines and\nhigh-density batteries.",
                               "最复杂的机器和高能量密度电池要用"),

    # ---- 手持工具 ----
    "prospector": ("Right-click to find the nearest ore\ndeposit and oil reservoir.",
                   "右键找最近的矿床和地下油藏"),
    "network_monitor": ("Right-click a data cable to list the\nnetwork. Sneak on a controller for data.",
                        "右键数据线缆列出整个网络；\n潜行右键控制器看它的数据点"),
}

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LANG = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "assets", "mi", "lang")


def check_lengths():
    bad = []
    for name, (en, zh) in NOTES.items():
        for line in zh.split("\n"):
            if len(line) > 24:
                bad.append((name, line))
        for line in en.split("\n"):
            if len(line) > 42:
                bad.append((name, line))
    return bad


def main():
    bad = check_lengths()
    if bad:
        for n, l in bad:
            print("太长：", n, l)
        sys.exit(1)
    for code, idx in (("en_us", 0), ("zh_cn", 1)):
        path = os.path.join(LANG, code + ".json")
        with open(path, encoding="utf-8") as f:
            lang = json.load(f)
        missing = [n for n in NOTES if "item.mi." + n not in lang]
        if missing:
            print("这些名字没有物品名：", missing)
            sys.exit(1)
        for n, pair in NOTES.items():
            lang["item.mi." + n + ".desc"] = pair[idx]
        with open(path, "w", encoding="utf-8") as f:
            f.write(json.dumps(lang, indent=2, ensure_ascii=False) + "\n")
    print(f"写入 {len(NOTES)} 条物品说明（中英）")


if __name__ == "__main__":
    main()
