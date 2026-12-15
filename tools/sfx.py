"""《现代工业》音效：每个音效是一段手写的合成配方（numpy），逐个调参，输出单声道 OGG（游戏里按方块位置定位）。

用法：python tools/sfx.py 写进 mi-machines 的 assets/mi/sounds（连同 sounds.json 和中英文字幕）；
      python tools/sfx.py 目录  只把 OGG 写到那个目录试听。
全部声音由本脚本从零合成，不含外部采样，随仓库同许可证发布。
"""
import json
import os
import subprocess
import sys
import wave

import numpy as np

SR = 44100
RNG = np.random.default_rng(1230)


def t_axis(sec):
    return np.arange(int(SR * sec)) / SR


def noise(n):
    return RNG.standard_normal(n)


def lowpass(x, cutoff):
    # 一阶 RC 低通，够做"闷"的效果
    a = np.exp(-2 * np.pi * cutoff / SR)
    y = np.empty_like(x)
    acc = 0.0
    for i, v in enumerate(x):
        acc = (1 - a) * v + a * acc
        y[i] = acc
    return y


def lp3(x, cutoff):
    """三阶低通（三个 RC 串联），压掉"闷声"里残留的嘶嘶高频。"""
    return lowpass(lowpass(lowpass(x, cutoff), cutoff), cutoff)


def bed(n, cutoff):
    """低通噪声底，归一到均方根 1，方便按响度直接配比。"""
    y = lp3(noise(n), cutoff)
    return y / np.sqrt(np.mean(y ** 2))


def highpass(x, cutoff):
    return x - lowpass(x, cutoff)


def env_ad(n, attack, decay):
    t = np.arange(n) / SR
    e = np.minimum(1, t / max(attack, 1e-4)) * np.exp(-np.maximum(0, t - attack) / decay)
    return e


def loop_seal(x, fade=0.05):
    """循环音：尾部交叉淡入到头部，首尾无缝。"""
    k = int(SR * fade)
    head, tail = x[:k].copy(), x[-k:]
    w = np.linspace(0, 1, k)
    x = x[:-k].copy()
    x[:k] = head * w + tail * (1 - w)
    return x


# ---------------------------------------------------------------- 配方
def motor_run():
    """电动机运转（循环 2 s）：50 Hz 电磁嗡声的 100/200/300 Hz 谐波 + 转子 1480 rpm 的轻微拍频 + 轴承高频沙沙声。"""
    t = t_axis(2.05)
    hum = (0.55 * np.sin(2 * np.pi * 100 * t) + 0.25 * np.sin(2 * np.pi * 200 * t + 0.4)
           + 0.12 * np.sin(2 * np.pi * 300 * t + 1.1) + 0.05 * np.sin(2 * np.pi * 600 * t))
    hum *= 1 + 0.08 * np.sin(2 * np.pi * 24.6 * t)          # 转速 24.6 r/s 的拍
    whine = 0.06 * np.sin(2 * np.pi * 1840 * t + 2 * np.sin(2 * np.pi * 3 * t))
    hiss = 0.05 * highpass(lowpass(noise(len(t)), 5000), 1500)
    return loop_seal(hum + whine + hiss)


def breaker_trip():
    """断路器跳闸：弹簧机构"咔哒"（两次瞬态）+ 一小段电弧噼啪，再落到金属余振。"""
    n = int(SR * 0.9)
    x = np.zeros(n)
    for at, amp, ring in ((0.0, 1.0, 1150), (0.035, 0.7, 860)):
        i = int(SR * at)
        m = n - i
        tt = np.arange(m) / SR
        click = noise(m) * env_ad(m, 0.0005, 0.006)
        body = np.sin(2 * np.pi * ring * tt) * env_ad(m, 0.001, 0.09) * 0.5
        x[i:] += amp * (click + body)
    # 电弧：稀疏随机脉冲
    i0, i1 = int(SR * 0.01), int(SR * 0.16)
    pulses = (RNG.random(i1 - i0) < 0.02) * noise(i1 - i0) * np.linspace(0.9, 0.1, i1 - i0)
    x[i0:i1] += 0.8 * highpass(pulses, 2000)
    # 柜体低频余振
    tt = np.arange(n) / SR
    x += 0.25 * np.sin(2 * np.pi * 140 * tt) * env_ad(n, 0.002, 0.25)
    return x


def bandpass(x, lo, hi):
    return highpass(lowpass(x, hi), lo)


def fade(x, a=0.15, b=0.35):
    """一次性环境音：淡入淡出，随机触发时不"咔"一声起头。"""
    n = len(x)
    e = np.ones(n)
    ka, kb = int(SR * a), int(SR * b)
    e[:ka] = np.linspace(0, 1, ka)
    e[n - kb:] = np.linspace(1, 0, kb)
    return x * e


def sweep(t, f0, f1):
    """频率从 f0 线性滑到 f1 的正弦（相位积分，没有跳变）。"""
    f = f0 + (f1 - f0) * t / t[-1]
    return np.sin(2 * np.pi * np.cumsum(f) / SR)


def hit(n, at, amp, freqs, decay, click=0.006):
    """在 at 秒处敲一下：一下噪声瞬态 + 几个衰减的金属共振。"""
    x = np.zeros(n)
    i = int(SR * at)
    if i >= n:
        return x
    m = n - i
    tt = np.arange(m) / SR
    y = noise(m) * env_ad(m, 0.0004, click)
    for k, f in enumerate(freqs):
        y += np.sin(2 * np.pi * f * tt + k) * env_ad(m, 0.0008, decay / (1 + 0.4 * k)) * (0.6 / (1 + k))
    x[i:] = amp * y
    return x


def pump():
    """水泵（2 s）：电机低嗡 + 叶轮每转一次的水流涌动（低通噪声按 3 Hz 起伏）。"""
    t = t_axis(2.0)
    hum = 0.4 * np.sin(2 * np.pi * 100 * t) + 0.15 * np.sin(2 * np.pi * 200 * t)
    surge = 0.5 + 0.5 * np.sin(2 * np.pi * 3 * t) ** 2
    water = bed(len(t), 700) * surge * 0.35
    gate = lp3((RNG.random(len(t)) < 0.002).cumsum() % 2 * 1.0, 15)   # 随机开合的气泡段（平滑，免得咔咔响）
    gurgle = highpass(bed(len(t), 900), 250) * gate * 0.12
    return fade(hum + water + gurgle)


def blower():
    """鼓风机（2 s）：宽带风声 + 叶片通过频率 180 Hz 的周期起伏。"""
    t = t_axis(2.0)
    air = bed(len(t), 1400) * 0.45
    air *= 1 + 0.25 * np.sin(2 * np.pi * 180 * t)
    tone = 0.12 * np.sin(2 * np.pi * 180 * t) + 0.05 * np.sin(2 * np.pi * 360 * t)
    return fade(air + tone)


def furnace_roar():
    """燃料炉（2.5 s）：低频燃烧轰鸣（300 Hz 以下的噪声，慢速起伏）+ 零星的燃料爆裂。"""
    t = t_axis(2.5)
    n = len(t)
    roar = bed(n, 300) * 0.5
    roar *= 1 + 0.3 * np.sin(2 * np.pi * 1.3 * t) + 0.15 * np.sin(2 * np.pi * 4.7 * t)
    pops = np.zeros(n)
    for at in (0.31, 0.62, 1.15, 1.48, 1.9, 2.2):
        pops += hit(n, at + RNG.random() * 0.05, 0.25 + 0.2 * RNG.random(), [], 0.01, click=0.004)
    return fade(roar + highpass(pops, 1500))


def arc_furnace():
    """电弧炉（2 s）：50 Hz 电弧的 100 Hz 嗡响被削顶变成刺耳的方波感 + 密集噼啪。"""
    t = t_axis(2.0)
    n = len(t)
    buzz = np.sin(2 * np.pi * 100 * t) + 0.5 * np.sin(2 * np.pi * 300 * t + 0.3)
    buzz *= 1 + 0.25 * bed(n, 8)                 # 弧长抖动
    buzz = np.tanh(2.5 * buzz) * 0.5
    crackle = highpass((RNG.random(n) < 0.004) * noise(n), 1800) * 1.2
    rumble = bed(n, 200) * 0.25
    return fade(buzz + crackle + rumble)


def steam_turbine():
    """汽轮机（2.5 s）：高速转子的尖啸（1.2 kHz 及谐波，轻微摆动）+ 蒸汽嘶声。"""
    t = t_axis(2.5)
    wob = 1 + 0.004 * np.sin(2 * np.pi * 0.7 * t)
    whine = (0.25 * np.sin(2 * np.pi * 1200 * wob * t) + 0.12 * np.sin(2 * np.pi * 2400 * wob * t)
             + 0.1 * np.sin(2 * np.pi * 300 * t))
    hiss = highpass(noise(len(t)), 2500) * 0.25
    body = bed(len(t), 250) * 0.2
    return fade(whine + hiss + body)


def steam_engine():
    """小型蒸汽机（2 s）：每转两次排汽的"嚓"声（带通噪声快速衰减）+ 十字头的轻敲。"""
    n = int(SR * 2.0)
    x = np.zeros(n)
    for k in range(6):
        at = k * 0.33
        i = int(SR * at)
        m = min(n - i, int(SR * 0.25))
        chuff = bandpass(noise(m), 500, 3200) * env_ad(m, 0.008, 0.06) * (1.0 if k % 2 == 0 else 0.7)
        x[i:i + m] += chuff
        x += hit(n, at + 0.16, 0.25, [520, 1310], 0.04)
    x += bed(n, 150) * 0.15
    return fade(x, 0.02, 0.2)


def steam_hammer():
    """蒸汽锤（1.6 s）：锤头砸下的闷响（55 Hz 往下掉）+ 砧子的金属余振 + 排汽嘶声。"""
    n = int(SR * 1.6)
    t = np.arange(n) / SR
    thump = sweep(t[:int(SR * 0.4)], 70, 40) * env_ad(int(SR * 0.4), 0.002, 0.12)
    x = np.zeros(n)
    x[:len(thump)] += 1.2 * thump
    x += hit(n, 0.0, 0.9, [420, 1130, 2210], 0.35)
    i = int(SR * 0.35)
    m = n - i
    x[i:] += highpass(noise(m), 1800) * env_ad(m, 0.05, 0.3) * 0.35
    return x


def gas_turbine():
    """燃气轮机（2.5 s）：压气机的高音尖啸（2.4 kHz + 4.8 kHz）+ 燃烧室低频轰鸣。"""
    t = t_axis(2.5)
    n = len(t)
    whine = 0.18 * np.sin(2 * np.pi * 2400 * t) + 0.08 * np.sin(2 * np.pi * 4800 * t + 1) + 0.1 * np.sin(2 * np.pi * 800 * t)
    roar = bed(n, 500) * 0.4
    jet = bandpass(noise(n), 1000, 6000) * 0.25
    return fade(whine + roar + jet)


def transformer_hum():
    """变压器（2.5 s）：铁芯磁致伸缩的 100 Hz 嗡声和它的谐波，轻得像背景。"""
    t = t_axis(2.5)
    hum = (0.6 * np.sin(2 * np.pi * 100 * t) + 0.3 * np.sin(2 * np.pi * 200 * t + 0.5)
           + 0.15 * np.sin(2 * np.pi * 300 * t + 1.2) + 0.08 * np.sin(2 * np.pi * 400 * t))
    hum *= 1 + 0.05 * np.sin(2 * np.pi * 0.5 * t)
    fan = bed(len(t), 600) * 0.12
    return fade(hum + fan, 0.4, 0.6)


def crusher():
    """颚式破碎机（2 s）：动颚的低频隆隆 + 石块被咬碎的咔嚓（每秒三四下）。"""
    n = int(SR * 2.0)
    x = bed(n, 120) * 0.4
    t = np.arange(n) / SR
    x *= 1 + 0.5 * np.sin(2 * np.pi * 4 * t)                   # 偏心轴每秒 4 转
    for at in (0.1, 0.38, 0.55, 0.9, 1.21, 1.4, 1.72):
        x += hit(n, at + 0.03 * RNG.random(), 0.5 + 0.4 * RNG.random(), [180, 460], 0.05, click=0.012)
    return fade(x, 0.05, 0.25)


def rolling_mill():
    """轧机、飞剪、卷取（2 s）：轧辊滚动的低隆隆 + 机架间隔的钢件撞击声。"""
    n = int(SR * 2.0)
    t = np.arange(n) / SR
    x = bed(n, 180) * 0.35 + 0.15 * np.sin(2 * np.pi * 60 * t)
    for at in (0.2, 0.7, 1.2, 1.7):
        x += hit(n, at, 0.6, [310, 870, 1650], 0.12)
    return fade(x, 0.05, 0.25)


def machining():
    """加工中心、装配站（2 s）：伺服电机升降调的呜呜声 + 刀具切削的带通沙沙声。"""
    t = t_axis(2.0)
    n = len(t)
    servo = 0.2 * np.where(t < 1.0, sweep(t, 700, 1500), np.sin(2 * np.pi * 1500 * t)) * (t < 1.4)
    servo2 = 0.18 * sweep(t, 1500, 800) * (t >= 1.4)
    cut = bandpass(noise(n), 2500, 7000) * (0.4 + 0.3 * np.sin(2 * np.pi * 11 * t)) * ((t > 0.3) & (t < 1.3))
    return fade(servo + servo2 + cut, 0.05, 0.25)


def pumpjack():
    """抽油机（2.4 s）：游梁一上一下两声吱呀（带抖动的锯齿摩擦音）+ 底部的闷响。"""
    n = int(SR * 2.4)
    t = np.arange(n) / SR
    x = np.zeros(n)
    for at, f in ((0.15, 330), (1.35, 290)):
        i = int(SR * at)
        m = int(SR * 0.55)
        tt = np.arange(m) / SR
        jit = np.cumsum(RNG.standard_normal(m)) * 0.02
        saw = ((f * tt + jit) % 1.0) * 2 - 1
        x[i:i + m] += bandpass(saw, 400, 3000) * np.sin(np.pi * tt / tt[-1]) * 0.6
        x += hit(n, at + 0.5, 0.4, [90, 140], 0.15, click=0.02)
    return fade(x, 0.05, 0.25)


def clean_hum():
    """单晶炉、晶圆线（2.5 s）：洁净室风机的柔和气流声 + 很轻的 120 Hz。"""
    t = t_axis(2.5)
    return fade(bed(len(t), 900) * 0.4 + 0.1 * np.sin(2 * np.pi * 120 * t), 0.5, 0.7)


def hand_crusher():
    """手摇破碎（0.8 s）：摇一圈，碎石在齿板间被碾的粗糙沙沙声，中途一下咔。"""
    n = int(SR * 0.8)
    t = np.arange(n) / SR
    grit = bandpass(noise(n), 800, 5000) * (0.5 + 0.5 * np.abs(np.sin(2 * np.pi * 9 * t))) * 0.7
    grit *= np.sin(np.pi * t / t[-1])
    x = grit + hit(n, 0.33, 0.6, [380, 950], 0.05, click=0.01)
    return x


def breaker_close():
    """断路器合闸：比跳闸更"实"的一下咔（储能弹簧把触头压到位）+ 柜体低频余振，没有电弧。"""
    n = int(SR * 0.6)
    x = hit(n, 0.0, 1.0, [640, 1480], 0.07, click=0.004)
    t = np.arange(n) / SR
    x += 0.45 * np.sin(2 * np.pi * 110 * t) * env_ad(n, 0.002, 0.12)
    return x


def structure_formed():
    """结构成型：两下锁紧的咔哒，接一个上行的两音金属提示（C5 → G5），让人知道搭对了。"""
    n = int(SR * 1.4)
    x = hit(n, 0.0, 0.6, [700, 1600], 0.05) + hit(n, 0.09, 0.5, [820, 1900], 0.05)
    t = np.arange(n) / SR
    for at, f in ((0.22, 523.25), (0.42, 783.99)):
        i = int(SR * at)
        m = n - i
        tt = np.arange(m) / SR
        tone = (np.sin(2 * np.pi * f * tt) + 0.35 * np.sin(2 * np.pi * 2 * f * tt) + 0.15 * np.sin(2 * np.pi * 3.01 * f * tt))
        x[i:] += 0.45 * tone * env_ad(m, 0.005, 0.35)
    return x


RECIPES = {
    # 名字: (配方, 峰值)；环境音峰值压低，免得盖过一次性音效
    "machine/motor_run": (lambda: fade(motor_run()), 0.4),
    "machine/pump": (pump, 0.4),
    "machine/blower": (blower, 0.35),
    "machine/furnace_roar": (furnace_roar, 0.5),
    "machine/arc_furnace": (arc_furnace, 0.55),
    "machine/steam_turbine": (steam_turbine, 0.4),
    "machine/steam_engine": (steam_engine, 0.55),
    "machine/steam_hammer": (steam_hammer, 0.85),
    "machine/gas_turbine": (gas_turbine, 0.45),
    "machine/transformer_hum": (transformer_hum, 0.35),
    "machine/crusher": (crusher, 0.6),
    "machine/rolling_mill": (rolling_mill, 0.6),
    "machine/machining": (machining, 0.45),
    "machine/pumpjack": (pumpjack, 0.5),
    "machine/clean_hum": (clean_hum, 0.25),
    "machine/hand_crusher": (hand_crusher, 0.7),
    "machine/structure_formed": (structure_formed, 0.7),
    "electric/breaker_trip": (breaker_trip, 0.85),
    "electric/breaker_close": (breaker_close, 0.8),
}


# 字幕（开了"显示字幕"时屏幕右下角的文字）：名字 → (中文, English)
SUBTITLES = {
    "machine/motor_run": ("电动机运转", "Electric motor hums"),
    "machine/pump": ("水泵抽水", "Pump churns"),
    "machine/blower": ("鼓风机送风", "Blower whooshes"),
    "machine/furnace_roar": ("炉膛轰鸣", "Furnace roars"),
    "machine/arc_furnace": ("电弧噼啪", "Electric arc crackles"),
    "machine/steam_turbine": ("汽轮机呼啸", "Steam turbine whines"),
    "machine/steam_engine": ("蒸汽机排汽", "Steam engine chuffs"),
    "machine/steam_hammer": ("锻锤砸下", "Hammer strikes"),
    "machine/gas_turbine": ("燃气轮机尖啸", "Gas turbine screams"),
    "machine/transformer_hum": ("变压器嗡嗡", "Transformer hums"),
    "machine/crusher": ("破碎机咬碎石块", "Crusher grinds rock"),
    "machine/rolling_mill": ("轧机运转", "Mill rumbles"),
    "machine/machining": ("机床切削", "Machine tool cuts"),
    "machine/pumpjack": ("抽油机吱呀", "Pumpjack creaks"),
    "machine/clean_hum": ("洁净室风机", "Cleanroom fans hum"),
    "machine/hand_crusher": ("手摇破碎机碾磨", "Hand crusher grinds"),
    "machine/structure_formed": ("结构成型", "Structure formed"),
    "electric/breaker_trip": ("断路器跳闸", "Breaker trips"),
    "electric/breaker_close": ("断路器合闸", "Breaker closes"),
}


def event_name(name):
    return name.replace("/", ".")


def write_sounds_json(sounds_dir):
    """sounds.json：事件名 machine.xxx → 文件 mi:machine/xxx，带字幕键。"""
    data = {event_name(n): {"subtitle": "subtitles.mi." + event_name(n), "sounds": ["mi:" + n]} for n in RECIPES}
    with open(os.path.join(os.path.dirname(sounds_dir), "sounds.json"), "w", encoding="utf-8") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")


def write_subtitles(lang_dir):
    for lang, idx in (("zh_cn", 0), ("en_us", 1)):
        path = os.path.join(lang_dir, lang + ".json")
        with open(path, encoding="utf-8") as f:
            d = json.load(f)
        for n in RECIPES:
            d["subtitles.mi." + event_name(n)] = SUBTITLES[n][idx]
        with open(path, "w", encoding="utf-8") as f:
            json.dump(d, f, indent=2, ensure_ascii=False)
            f.write("\n")


def write_ogg(x, path, peak=0.85):
    x = x / max(1e-9, np.max(np.abs(x))) * peak
    pcm = (x * 32767).astype("<i2")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    wav = path[:-4] + ".wav"
    with wave.open(wav, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-c:a", "libvorbis", "-q:a", "5", path], check=True)
    os.remove(wav)


def main(out, assets=None):
    assert set(SUBTITLES) == set(RECIPES), "每个音效都要有字幕"
    for name, (fn, peak) in RECIPES.items():
        write_ogg(fn(), os.path.join(out, name + ".ogg"), peak)
        print("写出", name)
    if assets:
        write_sounds_json(out)
        write_subtitles(os.path.join(assets, "lang"))
        print("写出 sounds.json 和字幕")


if __name__ == "__main__":
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    assets = os.path.join(root, "mi-machines", "src", "main", "resources", "assets", "mi")
    if len(sys.argv) > 1:
        main(sys.argv[1])  # 只出试听文件
    else:
        main(os.path.join(assets, "sounds"), assets)
