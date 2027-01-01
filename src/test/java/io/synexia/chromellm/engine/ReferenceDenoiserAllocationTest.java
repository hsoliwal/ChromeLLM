package io.synexia.chromellm.engine;

import io.synexia.chromellm.api.DiffusionCondition;
import java.lang.management.ManagementFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ReferenceDenoiserAllocationTest {
    @Test void imageGuidancePreservesAllChannelsAndKeepsConditionIsolated() {
        float[] rgb = {0.25f, 0.5f, 0.75f};
        var condition = DiffusionCondition.image(rgb, 1, 1);
        rgb[0] = 0f;
        condition.data()[1] = 0f;
        float[] result = new ReferenceDenoiser().predictNoise(new float[3], 1, 1, 3, 0, 1, condition, 10f);
        assertArrayEquals(new float[] {-0.125f, -0.25f, -0.375f}, result);
    }

    @Test void imageConditionDoesNotAllocateACopyPerSample() {
        var platform = ManagementFactory.getThreadMXBean();
        assumeTrue(platform instanceof com.sun.management.ThreadMXBean);
        var memory = (com.sun.management.ThreadMXBean) platform;
        assumeTrue(memory.isThreadAllocatedMemorySupported() && memory.isThreadAllocatedMemoryEnabled());

        var denoiser = new ReferenceDenoiser();
        float[] pixels = new float[24 * 16 * 3];
        var condition = DiffusionCondition.image(pixels, 24, 16);
        denoiser.predictNoise(pixels, 24, 16, 3, 0, 1, condition, 4f);
        long before = memory.getCurrentThreadAllocatedBytes();
        float[] result = denoiser.predictNoise(pixels, 24, 16, 3, 0, 1, condition, 4f);
        long allocated = memory.getCurrentThreadAllocatedBytes() - before;
        assertArrayEquals(pixels, result);
        // The prediction and snapshot together need about 9 KiB. Per-sample copies use over 5 MiB.
        assertTrue(allocated < 1024 * 1024, "Bytes allocated for one prediction: " + allocated);
    }
}
