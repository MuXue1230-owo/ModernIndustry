package io.github.muxue1230.mi.machines.gui.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WaterTintTest {
    @Test
    void blendKeepsAlphaAndMixesChannels() {
        assertEquals(0xFF3F76E4, WaterTint.blend(0xFF3F76E4, WaterTint.MURKY, 0));
        assertEquals(0xFF000000 | WaterTint.MURKY, WaterTint.blend(0xFF3F76E4, WaterTint.MURKY, 100));
        int half = WaterTint.blend(0x000000, 0xFEFEFE, 50);
        assertEquals(0x7F7F7F, half);
    }

    @Test
    void heavierPollutionIsMurkier() {
        int[] p = WaterTint.BLEND_PERCENT;
        for (int i = 1; i < p.length; i++) assertEquals(true, p[i] > p[i - 1]);
    }
}
