package io.synexia.chromellm.api;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DiffusionShapeTest {
    @Test void rejectsNegativeAxesEvenWhenTheirProductMatches() {
        assertThrows(IllegalArgumentException.class,
                () -> new DiffusionResult(-1, -1, 3, new float[3], 47L, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new DiffusionResult(1, 0, -1, new float[0], 47L, Map.of()));
        assertDoesNotThrow(() -> new DiffusionResult(1, 0, 3, new float[0], 47L, Map.of()));
    }

    @Test void rejectsOverflowBeforeSampling() {
        assertThrows(IllegalArgumentException.class,
                () -> DiffusionRequest.standard(65_536, 65_536, 42L));
        assertThrows(IllegalArgumentException.class,
                () -> new DiffusionRequest(32_768, 32_768, 4, 1, 0, 0, 0, null));
    }

    @Test void matchingWrappedLengthsAreNotValidRasterBuffers() {
        assertThrows(IllegalArgumentException.class,
                () -> DiffusionCondition.image(new float[0], 65_536, 65_536));
        // The exact sample count is 2^32 + 131073, so even a nonempty buffer can match.
        assertThrows(IllegalArgumentException.class,
                () -> DiffusionCondition.depth(new float[131_073], 65_537, 65_537));
        assertThrows(IllegalArgumentException.class,
                () -> new DiffusionResult(32_768, 32_768, 4, new float[0], 1L, Map.of()));
    }

    @Test void checksTheElementCountWithoutAllocatingAnImage() {
        int lastWidth = Integer.MAX_VALUE / 3;
        assertDoesNotThrow(() -> DiffusionRequest.standard(lastWidth, 1, 0));
        assertThrows(IllegalArgumentException.class,
                () -> DiffusionRequest.standard(lastWidth + 1, 1, 0));
    }
}
