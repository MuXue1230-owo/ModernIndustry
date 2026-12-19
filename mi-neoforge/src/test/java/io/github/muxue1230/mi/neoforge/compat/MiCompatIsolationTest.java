package io.github.muxue1230.mi.neoforge.compat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 验证适配器异常隔离与元数据约定（G2、G4）。 */
class MiCompatIsolationTest {
    @AfterEach
    void cleanup() {
        for (var a : MiCompat.ADAPTERS) {
            MiCompat.clearFailedForTest(a.modId());
            MiCompat.setEnabledOverrideForTest(a.modId(), null);
        }
    }

    @Test
    void linkageErrorIsIsolatedAndMarksAdapterFailed() {
        assertFalse(MiCompat.failed("mekanism"));
        boolean ok = MiCompat.safeRun("mekanism", "test-init", () -> {
            throw new NoSuchMethodError("simulated Mekanism API change");
        });
        assertFalse(ok, "LinkageError 应返回 false");
        assertTrue(MiCompat.failed("mekanism"), "出错的适配器应标记为 failed");
        assertFalse(MiCompat.active("mekanism"), "failed 的适配器不应处于 active");
        assertFalse(MiCompat.failed("create"), "其他适配器不应受影响");
    }

    @Test
    void runtimeExceptionIsIsolatedAndMarksAdapterFailed() {
        boolean ok = MiCompat.safeRun("ae2", "test-init", () -> {
            throw new IllegalStateException("simulated AE2 runtime failure");
        });
        assertFalse(ok);
        assertTrue(MiCompat.failed("ae2"));
        assertFalse(MiCompat.failed("immersiveengineering"));
    }

    @Test
    void adapterMetadataMatchesDesign() {
        var create = MiCompat.adapter("create").orElseThrow();
        assertEquals(MiCompat.CompatLevel.C0, create.level());
        assertTrue(create.hasBalance());
        assertTrue(create.registersContent());

        var ae2 = MiCompat.adapter("ae2").orElseThrow();
        assertEquals(MiCompat.CompatLevel.C1, ae2.level());
        assertFalse(ae2.hasBalance(), "AE2 没有平衡内容，不应宣称有平衡包");
        assertFalse(ae2.registersContent());

        var rs = MiCompat.adapter("refinedstorage").orElseThrow();
        assertEquals(MiCompat.CompatLevel.C1, rs.level());
        assertFalse(rs.hasBalance());
        assertFalse(rs.registersContent());
    }
}
