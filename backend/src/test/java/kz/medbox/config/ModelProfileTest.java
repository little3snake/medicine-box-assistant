package kz.medbox.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelProfileTest {

    @Test
    void freeAndPaidWithAModelAreValid() {
        assertDoesNotThrow(() -> ModelProfile.validate("free", "gemini-3.6-flash"));
        assertDoesNotThrow(() -> ModelProfile.validate("paid", "some-strong-model.1"));
    }

    @Test
    void paidWithoutAModelIdFailsFastWithAHint() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> ModelProfile.validate("paid", ""));
        assertTrue(e.getMessage().contains("GEMINI_MODEL_PAID"), e.getMessage());
    }

    @Test
    void unknownModeAndSuspiciousModelIdsAreRejected() {
        assertThrows(IllegalStateException.class, () -> ModelProfile.validate("turbo", "m"));
        assertThrows(IllegalStateException.class, () -> ModelProfile.validate("free", "m/../../x"));
        assertThrows(IllegalStateException.class, () -> ModelProfile.validate("free", null));
    }
}
