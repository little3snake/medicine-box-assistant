package kz.medbox.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The model tier this server instance runs with (free or paid), resolved once at start-up.
 * Chosen by the operator through MEDBOX_MODE, never by a request: a client must not be able to pick the paid
 * model and spend the capped budget. For the free-vs-paid comparison the backend is started twice, once per
 * mode, and the evaluation runner records which one it talked to (GET /api/health).
 */
@Component
public class ModelProfile {

    private static final Logger log = LoggerFactory.getLogger(ModelProfile.class);

    private final String mode, model, retrieval;

    public ModelProfile(@Value("${medbox.mode}") String mode,
                        @Value("${gemini.model}") String model,
                        @Value("${medbox.retrieval}") String retrieval) {
        this.mode = mode;
        this.model = model;
        this.retrieval = retrieval;
        validate(mode, model);
        log.info("Model tier: {} (model {}), retrieval setting: {}", mode, model, retrieval);
    }

    /** Package-private for tests. */
    static void validate(String mode, String model) {
        if (!"free".equals(mode) && !"paid".equals(mode)) {
            throw new IllegalStateException("MEDBOX_MODE must be 'free' or 'paid', got '" + mode + "'");
        }
        if (model == null || model.isBlank()) {
            throw new IllegalStateException("MEDBOX_MODE=" + mode + " needs a model id: set GEMINI_MODEL_"
                    + mode.toUpperCase() + " (or GEMINI_MODEL). Check the current ids in Google AI Studio.");
        }
        if (!model.matches("[a-zA-Z0-9._-]+")) {
            throw new IllegalStateException("Invalid model id: " + model);
        }
    }

    public String mode() { return mode; }

    public String model() { return model; }

    /** The configured retrieval mode; the effective one also depends on whether an API key exists. */
    public String retrieval() { return retrieval; }
}
