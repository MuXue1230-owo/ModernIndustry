package io.github.muxue1230.mi.core.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 客户端显示单位（主规格 8.5）：°C / K、bar / kPa。 */
class MiClientConfigTest {
    @AfterEach
    void restore() {
        MiClientConfig.temperatureUnit = MiClientConfig.TemperatureUnit.CELSIUS;
        MiClientConfig.pressureUnit = MiClientConfig.PressureUnit.BAR;
        MiClientConfig.renderDetail = MiClientConfig.RenderDetail.FULL;
    }

    @Test
    void defaultUnitsLeaveTextAlone() {
        String s = "870 °C · 5.0 bar";
        assertFalse(MiClientConfig.convertsUnits());
        assertSame(s, MiClientConfig.convertUnits(s));
        assertEquals("870 °C", MiClientConfig.temperature(870, 0));
        assertEquals("5.0 bar", MiClientConfig.pressure(5));
    }

    @Test
    void kelvinAndKilopascal() {
        MiClientConfig.temperatureUnit = MiClientConfig.TemperatureUnit.KELVIN;
        MiClientConfig.pressureUnit = MiClientConfig.PressureUnit.KPA;
        assertTrue(MiClientConfig.convertsUnits());
        assertEquals("1143 K · 500 kPa", MiClientConfig.convertUnits("870 °C · 5.0 bar"));
        assertEquals("温度 250.00 K", MiClientConfig.convertUnits("温度 -23.15 °C"));
        assertEquals("1,000 mB · 1273 K", MiClientConfig.convertUnits("1,000 mB · 1,000 °C"));
        assertEquals("压力 ≥ 1000 kPa", MiClientConfig.convertUnits("压力 ≥ 10 bar"));
        assertEquals("barrel", MiClientConfig.convertUnits("barrel"));
        assertEquals("298 K", MiClientConfig.temperature(25, 0));
        assertEquals("150 kPa", MiClientConfig.pressure(1.5));
    }

    @Test
    void renderDetailScalesEffects() {
        assertEquals(4, MiClientConfig.effectPasses(4));
        MiClientConfig.renderDetail = MiClientConfig.RenderDetail.REDUCED;
        assertEquals(2, MiClientConfig.effectPasses(4));
        MiClientConfig.renderDetail = MiClientConfig.RenderDetail.MINIMAL;
        assertEquals(1, MiClientConfig.effectPasses(4));
        assertFalse(MiClientConfig.animations());
    }
}
