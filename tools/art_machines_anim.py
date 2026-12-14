"""单方块机器的动画部件（第二批）：电动机、创造马达、鼓风机、水泵、齿轮箱、气体压缩机、直流发电机、手摇破碎机。

方块模型画不动的部分，部件模型（*_rotor / *_crank / *_piston …）由 Java 侧 KineticRenderers 按转速画。
坐标、朝向和方块模型一致；方块状态负责转到实际朝向（单方块机器北面朝 facing）。
"""
import math

import mi_style as ms
from mi_style import STEEL, STEEL_DK, GRAPHITE, GRAPHITE_DK, model, new, brushed, bevel, fill, circle, c4, tint
from art_kinetic import box, polar, ring

MB = "mi:block/"


# ---------------------------------------------------------------- 贴图
def t_fan_blade(color=(70, 76, 84)):
    img = new()
    brushed(img, (0, 0, 15, 15), color, 91, var=2)
    bevel(img, (0, 0, 15, 15), hi=24, lo=-30)
    return img


def t_end_bell(color):
    """电机端盖：同色铸件，一圈散热孔。"""
    img = new()
    brushed(img, (0, 0, 15, 15), tint(color, -18), 92, var=2)
    bevel(img, (0, 0, 15, 15), hi=18, lo=-28)
    px = img.load()
    for a in range(0, 360, 30):
        x = int(round(7.5 + 5 * math.cos(math.radians(a))))
        y = int(round(7.5 + 5 * math.sin(math.radians(a))))
        px[x, y] = c4(GRAPHITE_DK)
    circle(img, 7.5, 7.5, 0, 2.2, GRAPHITE)
    return img


def t_coupling():
    """联轴器：钢盘，两颗螺栓 + 一道黄色标记（看得出转动）。"""
    img = new()
    brushed(img, (0, 0, 15, 15), STEEL, 93, var=3)
    bevel(img, (0, 0, 15, 15), hi=22, lo=-30)
    ms.bolt(img, 3, 7)
    ms.bolt(img, 11, 7)
    fill(img, (7, 0, 8, 4), (230, 180, 40))
    return img


def t_crank():
    img = new()
    brushed(img, (0, 0, 15, 15), (190, 60, 50), 94, var=3)
    bevel(img, (0, 0, 15, 15), hi=24, lo=-34)
    return img


def t_grip():
    img = new()
    brushed(img, (0, 0, 15, 15), (110, 76, 46), 95, var=4)
    bevel(img, (0, 0, 15, 15), hi=16, lo=-24)
    return img


def t_vent_body(color, seed):
    """机身侧板：竖向散热筋。"""
    img = new()
    brushed(img, (0, 0, 15, 15), color, seed, var=3)
    px = img.load()
    for x in range(1, 15, 3):
        for y in range(2, 14):
            px[x, y] = c4(tint(color, 22))
            px[x + 1, y] = c4(tint(color, -26))
    bevel(img, (0, 0, 15, 15), hi=16, lo=-26)
    return img


def t_intake():
    """风机进风口里面：深色蜗壳内腔。"""
    img = new()
    brushed(img, (0, 0, 15, 15), GRAPHITE_DK, 96, var=2)
    circle(img, 7.5, 7.5, 6.5, 7.6, STEEL_DK)
    return img


# ---------------------------------------------------------------- 几何
def fan(x0, x1, c, r, tex="blade", hub="hub", axis="x", blades=8):
    """一圈扇叶：在 axis 方向厚 x0–x1 的平板，绕 c 均布；中间一个毂。"""
    e = []
    if axis == "x":
        e += ring(blades, (x0, c[1] - 0.75, c[2]), (x1, c[1] + 0.75, c[2] + r), tex, axis="x", center=c, offset=0)
        e.append(box((x0 - 0.3, c[1] - 1.2, c[2] - 1.2), (x1 + 0.3, c[1] + 1.2, c[2] + 1.2), hub))
    else:  # z
        e += ring(blades, (c[0] - 0.75, c[1], x0), (c[0] + 0.75, c[1] + r, x1), tex, axis="z", center=c, offset=0)
        e.append(box((c[0] - 1.2, c[1] - 1.2, x0 - 0.3), (c[0] + 1.2, c[1] + 1.2, x1 + 0.3), hub))
    return e


def motor_static():
    return [box((1, 0, 2), (15, 2, 14), "base"),
            box((3, 3, 4), (13, 13, 12), "body", over={"east": "end", "west": "end"}),
            box((3, 4, 3), (13, 12, 13), "body", over={"east": "end", "west": "end"}),
            box((4, 2, 5), (12, 3, 11), "base"),
            box((6, 13, 6), (10, 15, 10), "box", uv_full=True),
            # 尾端风罩：四根撑条托住，风扇在里面转
            box((13, 3, 7), (15, 4, 9), "base"), box((13, 12, 7), (15, 13, 9), "base"),
            box((13, 7, 3), (15, 9, 4), "base"), box((13, 7, 12), (15, 9, 13), "base"),
            box((15, 6.5, 6.5), (15.5, 9.5, 9.5), "base")]


def motor_rotor():
    c = (8, 8, 8)
    return ([box((0, 7, 7), (15.2, 9, 9), "shaft", uv_full=True),
             box((0.2, 6, 6), (2, 10, 10), "coupling", uv_full=True)]
            + fan(13.4, 14.2, c, 3.8))


def creative_static():
    return ms.creative()[:-1]


def creative_rotor():
    return [box((3, 3, 3), (13, 13, 13), "core", uv_full=True),
            polar((4.5, 4.5, 4.5), (11.5, 11.5, 11.5), "core", 45, axis="y", uv_full=True)]


def blower_static():
    # 蜗壳：前面开一圈进风口，叶轮在口里转
    return [box((1, 0, 1), (15, 2, 15), "base"),
            box((2, 2, 4), (14, 12, 14), "body", over={"north": "intake"}),
            box((2, 2, 2), (14, 3, 4), "body"), box((2, 11, 2), (14, 12, 4), "body"),
            box((2, 3, 2), (3, 11, 4), "body"), box((13, 3, 2), (14, 11, 4), "body"),
            box((5, 12, 5), (11, 15, 11), "motor", uv_full=True)]


def blower_rotor():
    return fan(2.6, 3.6, (8, 7, 8), 3.6, axis="z", blades=8)


def pump_static():
    return [box((1, 0, 1), (15, 2, 15), "base"),
            box((3, 2, 2), (13, 11, 11), "body", over={"north": "fan"}),
            box((6, 4, 0), (10, 8, 2), "pipe", uv_full=True), box((6, 11, 4.5), (10, 16, 8.5), "pipe", uv_full=True),
            box((5, 4, 13.5), (11, 10, 16), "motor", uv_full=True),
            box((6.5, 2, 13.5), (9.5, 4, 15.5), "base")]


def pump_rotor():
    return [box((7, 6, 10.5), (9, 8, 14), "shaft", uv_full=True),
            box((5.5, 4.5, 11.6), (10.5, 9.5, 12.8), "coupling", uv_full=True)]


def gearbox_static():
    return [box((2, 2, 2), (14, 14, 14), "body", over={"north": "hatch"}),
            box((1, 0, 1), (15, 2, 15), "base"),
            box((5, 5, 1.2), (11, 11, 2), "base"), box((5, 5, 14), (11, 11, 14.8), "base")]


def gearbox_out():
    return [box((6, 6, -0.4), (10, 10, 1.4), "shaft", uv_full=True),
            box((4.8, 4.8, 0.2), (11.2, 11.2, 1.0), "coupling", uv_full=True)]


def gearbox_in():
    return [box((6, 6, 14.6), (10, 10, 16.4), "shaft", uv_full=True),
            box((4.8, 4.8, 15.0), (11.2, 11.2, 15.8), "coupling", uv_full=True)]


CRANK_C = (8, 5.5, 8)


def compressor_static():
    """立式单缸压缩机：曲轴箱 + 十字头导框 + 气缸 + 缸盖；北面出气，南面进气，南面曲轴箱上一块压力表。"""
    e = [box((1, 0, 2), (15, 2, 14), "base"),
         box((3, 2, 4), (13, 8.5, 12), "body"),
         box((5, 3, 12), (11, 8, 12.6), "front", uv_full=True),
         box((4.5, 11, 4.5), (11.5, 15, 11.5), "cylinder"),
         box((5, 15, 5), (11, 16, 11), "head"),
         box((7, 12, 0), (9, 14, 4.5), "pipe", uv_full=True), box((7, 12, 11.5), (9, 14, 16), "pipe", uv_full=True),
         box((6.5, 11.6, -0.2), (9.5, 14.4, 0.6), "head")]
    for x, z in ((5, 5), (10, 5), (5, 10), (10, 10)):
        e.append(box((x, 8.5, z), (x + 1, 11, z + 1), "head", uv_full=True))
    return e


def compressor_crank():
    c = CRANK_C
    a = 3.0
    s8 = a * math.tan(math.pi / 8)
    e = [box((1.5, c[1] - 0.8, c[2] - 0.8), (14.6, c[1] + 0.8, c[2] + 0.8), "shaft", uv_full=True)]
    for th in (0, 45, 90, 135):
        e.append(polar((13.2, c[1] - a, c[2] - s8), (14.6, c[1] + a, c[2] + s8), "wheel", th, axis="x", center=c,
                       over={"east": "wheel_face", "west": "wheel_face"}))
    for th in (0, 45, 90, 135):
        e.append(polar((1.4, c[1] - a, c[2] - s8), (2.8, c[1] + a, c[2] + s8), "wheel", th, axis="x", center=c,
                       over={"east": "wheel_face", "west": "wheel_face"}))
    return e


def compressor_crosshead():
    # 画在最低位（曲柄朝下）；Java 侧按曲柄相位往上推 2 像素
    return [box((6.5, 8.5, 6.5), (9.5, 9.5, 9.5), "cross"),
            box((7.5, 9.5, 7.5), (8.5, 11, 8.5), "shaft", uv_full=True)]


def dcgen_static():
    """直流发电机：卧式，前面（北）出线，后面（南）进轴。机座 + 定子 + 端盖 + 顶上接线盒。"""
    return [box((1, 0, 2), (15, 2, 14), "base"),
            box((4, 2, 4), (12, 3, 12), "base"),
            box((3, 3, 2), (13, 13, 12), "body", over={"north": "end", "south": "end"}),
            box((4, 2.2, 1.5), (12, 13.8, 12.5), "body", over={"north": "end", "south": "end"}),
            box((5, 13, 4), (11, 15.5, 9), "box", over={"north": "front"}),
            box((6.5, 6.5, 12), (9.5, 9.5, 13), "base"),
            # 后端风罩撑条
            box((7, 3, 12), (9, 4, 14.5), "base"), box((7, 12, 12), (9, 13, 14.5), "base"),
            box((3, 7, 12), (4, 9, 14.5), "base"), box((12, 7, 12), (13, 9, 14.5), "base")]


def dcgen_rotor():
    c = (8, 8, 8)
    return [box((7, 7, 12.6), (9, 9, 16.4), "shaft", uv_full=True),
            box((5.6, 5.6, 15.2), (10.4, 10.4, 16.0), "coupling", uv_full=True)] + fan(13.3, 14.1, c, 3.6, axis="z")


CRUSHER_C = (16, 6, 8)


def crusher_static():
    return [box((1, 0, 1), (15, 10, 15), "side", over={"up": "top"}),
            box((3, 10, 3), (13, 14, 13), "hopper"),
            box((15, 4.5, 6.5), (15.6, 7.5, 9.5), "crank", uv_full=True)]


def crusher_crank():
    c = CRUSHER_C
    return [box((15.4, c[1] - 1, c[2] - 1), (16.6, c[1] + 1, c[2] + 1), "crank", uv_full=True),
            box((16, c[1] - 0.6, c[2] - 0.6), (17, c[1] + 6.6, c[2] + 0.6), "crank", uv_full=True),
            box((17, c[1] + 5, c[2] - 0.8), (19.6, c[1] + 6.6, c[2] + 0.8), "grip", uv_full=True)]


# ---------------------------------------------------------------- 写出
def hfacing(name, model_name=None):
    m = MB + (model_name or name)
    return {"variants": {f"facing={f}": dict({"model": m}, **({"y": y} if y else {}))
                         for f, y in {"north": 0, "east": 90, "south": 180, "west": 270}.items()}}


def rot6(m):
    r = {"north": {}, "east": {"y": 90}, "south": {"y": 180}, "west": {"y": 270}, "up": {"x": 270}, "down": {"x": 90}}
    return {"variants": {f"facing={f}": dict({"model": m}, **v) for f, v in r.items()}}


def emit(w, name, tm, static, parts, item=True):
    """写方块模型（静止部分）、各部件模型和物品模型（静止 + 部件合在一起）。"""
    tm = dict(tm)
    tm.setdefault("particle", next(v for k, v in tm.items() if k in ("body", "side", "frame", "base")))
    w.json(f"models/block/{name}.json", model(tm, static))
    full = list(static)
    for suffix, geo in parts.items():
        w.json(f"models/block/{name}_{suffix}.json", model(tm, geo))
        full += geo
    w.json(f"models/block/{name}_full.json", model(tm, full))
    if item:
        w.json(f"models/item/{name}.json", {"parent": f"mi:block/{name}_full"})


def apply(w):
    shaft = MB + "shaft"
    base = MB + "machine_base"
    blade = w.tex("fan_blade", t_fan_blade())
    hub = MB + "pipe_flange"
    coupling = w.tex("shaft_coupling", t_coupling())
    motor_body = MB + "electric_motor_body"

    # 电动机：尾端风扇 + 轴 + 联轴器转
    tm = {"base": base, "body": motor_body, "end": w.tex("electric_motor_end_bell", t_end_bell((60, 110, 150))),
          "box": MB + "electric_motor_box", "shaft": shaft, "blade": blade, "hub": hub, "coupling": coupling}
    emit(w, "electric_motor", tm, motor_static(), {"rotor": motor_rotor()})
    w.json("blockstates/electric_motor.json", {"variants": {"": {"model": MB + "electric_motor"}}})

    for name in ("creative_motor", "creative_generator"):
        tm = {"frame": MB + name + "_frame", "core": MB + name + "_core"}
        emit(w, name, tm, creative_static(), {"rotor": creative_rotor()})
        w.json(f"blockstates/{name}.json", {"variants": {"": {"model": MB + name}}})

    tm = {"base": base, "body": MB + "air_blower_body", "intake": w.tex("air_blower_intake", t_intake()),
          "motor": MB + "air_blower_motor", "blade": blade, "hub": hub}
    emit(w, "air_blower", tm, blower_static(), {"rotor": blower_rotor()})
    w.json("blockstates/air_blower.json", {"variants": {"": {"model": MB + "air_blower"}}})

    for name in ("water_pump", "seawater_pump"):
        tm = {"base": base, "body": MB + name + "_body", "fan": MB + name + "_fan", "pipe": MB + name + "_pipe",
              "motor": MB + name + "_motor", "shaft": shaft, "coupling": coupling}
        emit(w, name, tm, pump_static(), {"rotor": pump_rotor()})
        w.json(f"blockstates/{name}.json", {"variants": {"": {"model": MB + name}}})

    tm = {"body": MB + "gearbox_body", "hatch": MB + "gearbox_hatch", "base": base, "shaft": shaft, "coupling": coupling}
    emit(w, "gearbox", tm, gearbox_static(), {"out": gearbox_out(), "in": gearbox_in()})
    w.json("blockstates/gearbox.json", rot6(MB + "gearbox"))

    tm = {"base": base, "body": w.tex("gas_compressor_body", t_vent_body((90, 150, 190), 97)),
          "front": MB + "gas_compressor_front", "cylinder": w.tex("gas_compressor_cylinder", t_vent_body((150, 156, 164), 98)),
          "head": MB + "pipe_flange", "pipe": MB + "steel_fluid_pipe", "shaft": shaft,
          "wheel": w.tex("gas_compressor_wheel", ms.plain_steel(STEEL_DK, 99)), "wheel_face": MB + "flywheel_disc",
          "cross": coupling}
    emit(w, "gas_compressor", tm, compressor_static(), {"crank": compressor_crank(), "crosshead": compressor_crosshead()})
    w.json("blockstates/gas_compressor.json", hfacing("gas_compressor"))

    tm = {"base": base, "body": w.tex("dc_generator_body", t_vent_body((210, 120, 60), 100)),
          "end": w.tex("dc_generator_end_bell", t_end_bell((210, 120, 60))), "box": MB + "dc_generator",
          "front": MB + "dc_generator_front", "shaft": shaft, "coupling": coupling, "blade": blade, "hub": hub}
    emit(w, "dc_generator", tm, dcgen_static(), {"rotor": dcgen_rotor()})
    w.json("blockstates/dc_generator.json", hfacing("dc_generator"))

    tm = {"side": MB + "hand_crusher_side", "top": MB + "hand_crusher_top", "hopper": MB + "hand_crusher_hopper",
          "crank": MB + "hand_crusher_crank", "grip": w.tex("hand_crusher_grip", t_grip())}
    emit(w, "hand_crusher", tm, crusher_static(), {"handle": crusher_crank()})
    # 手摇破碎机原来没有朝向：方块状态保持一个变体
    w.json("blockstates/hand_crusher.json", {"variants": {"": {"model": MB + "hand_crusher"}}})
