package io.synexia.chromellm.engine;

import io.synexia.chromellm.api.DiffusionCondition;
import io.synexia.chromellm.api.DiffusionMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class ReferenceDenoiserSamplingTest {
    @Test void emptySpatialConditionsGuideTowardZeroWithoutReadingASample() {
        var denoiser = new ReferenceDenoiser();
        for (var condition : new DiffusionCondition[] {
                DiffusionCondition.image(new float[0], 0, 2),
                DiffusionCondition.image(null, 2, 0),
                DiffusionCondition.depth(null, 0, 2),
                DiffusionCondition.depth(new float[0], 2, 0)}) {
            float[] actual = denoiser.predictNoise(new float[] {0.5f}, 1, 1, 1, 0, 1, condition, 10f);
            assertArrayEquals(new float[] {0.25f}, actual);
        }
    }

    @Test void imageWithImplicitSingleChannelUsesOneSamplePerPixel() {
        var condition = new DiffusionCondition(DiffusionMode.IMAGE, new float[] {0.25f, 0.75f}, 2, 1, 0, -1);
        float[] actual = new ReferenceDenoiser().predictNoise(new float[6], 2, 1, 3, 0, 1, condition, 10f);
        assertArrayEquals(new float[] {-0.125f, -0.125f, -0.125f, -0.375f, -0.375f, -0.375f}, actual);
    }

    @Test void tallAndWideImagesAndDepthMapsUseTheWholeSourceRange() {
        for (int sourceLength : new int[] {65_536, 100_003}) {
            for (boolean vertical : new boolean[] {false, true}) {
                checkSampling(sourceLength, vertical, true);
                checkSampling(sourceLength, vertical, false);
            }
        }
    }

    private static void checkSampling(int sourceLength, boolean vertical, boolean image) {
        int outputLength = 65_536;
        int sourceWidth = vertical ? 1 : sourceLength;
        int sourceHeight = vertical ? sourceLength : 1;
        int stride = image ? 3 : 1;
        float[] source = new float[sourceLength * stride];
        for (int i = 0; i < sourceLength; i++) source[i * stride] = i + 1;
        var condition = image ? DiffusionCondition.image(source, sourceWidth, sourceHeight)
                              : DiffusionCondition.depth(source, sourceWidth, sourceHeight);
        var denoiser = new ReferenceDenoiser();
        float[] actual = denoiser.predictNoise(new float[outputLength],
                vertical ? 1 : outputLength, vertical ? outputLength : 1, 1, 0, 1, condition, 10f);

        // A single value provides the depth tint independently of coordinate scaling.
        float scale = image ? -0.5f : denoiser.predictNoise(new float[1], 1, 1, 1, 0, 1,
                DiffusionCondition.depth(new float[] {1f}, 1, 1), 10f)[0];
        float[] expected = new float[outputLength];
        for (int i = 0; i < outputLength; i++) {
            int index = (int) Math.floor((double) i * sourceLength / outputLength);
            expected[i] = (index + 1) * scale;
        }
        assertArrayEquals(expected, actual);
    }
}
