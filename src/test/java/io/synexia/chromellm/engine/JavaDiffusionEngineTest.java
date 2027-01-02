package io.synexia.chromellm.engine;
import io.synexia.chromellm.api.DiffusionCondition;
import io.synexia.chromellm.api.DiffusionRequest;
import io.synexia.chromellm.nativebridge.JniDiffusionEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;
class JavaDiffusionEngineTest {
    @Test void sameSeedIsDeterministic() {
        var request=new DiffusionRequest(16,16,3,8,42L,4f,0f,DiffusionCondition.classLabel(7));
        var engine=new JavaDiffusionEngine();
        assertArrayEquals(engine.generate(request).pixels(),engine.generate(request).pixels());
    }
    @Test void differentSeedsProduceDifferentImages() {
        var engine=new JavaDiffusionEngine();
        assertFalse(java.util.Arrays.equals(engine.generate(DiffusionRequest.standard(8,8,1L)).pixels(),
                engine.generate(DiffusionRequest.standard(8,8,2L)).pixels()));
    }
    @Test void outputIsNormalized() {
        for(float value:new JavaDiffusionEngine().generate(DiffusionRequest.standard(8,8,3L)).pixels()) assertTrue(value>=0f&&value<=1f);
    }
    @Test
    @EnabledIfSystemProperty(named = "chromellm.native.integration", matches = "true")
    void nativePixelsAreNormalizedBeforeRgbConversion() {
        var engine = new JniDiffusionEngine();
        for (long seed : new long[]{42L, 43L}) {
            var request = new DiffusionRequest(32, 24, 3, 4, seed, 7.5f, 0f, DiffusionCondition.none());
            float[] pixels = engine.generate(request).pixels();
            float min = Float.POSITIVE_INFINITY;
            float max = Float.NEGATIVE_INFINITY;
            for (float pixel : pixels) {
                min = Math.min(min, pixel);
                max = Math.max(max, pixel);
            }
            assertEquals(0f, min, "minimum for seed " + seed);
            assertEquals(1f, max, "maximum for seed " + seed);
        }
    }
}
