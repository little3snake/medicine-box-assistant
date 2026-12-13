package kz.medbox.embed;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import kz.medbox.core.Embedder;
import kz.medbox.vision.GeminiVisionClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Text embeddings from the Gemini API (models/{model}:batchEmbedContents).
 *
 * - Documents are embedded with taskType RETRIEVAL_DOCUMENT and questions with RETRIEVAL_QUERY, as the API
 *   documentation recommends for search (https://ai.google.dev/gemini-api/docs/embeddings).
 * - Vectors are cut to {@code dimensions} (outputDimensionality) and then normalised to length 1. The API only
 *   normalises the full-size vector for gemini-embedding-001, so a truncated one must be normalised by us.
 * - gemini-embedding-2 takes the task as a text prefix instead of taskType; that is NOT implemented here,
 *   so that model id is rejected instead of silently producing worse vectors.
 * - Reliability: HTTP 429/503 are retried (waits 2 s, 5 s). Any other failure throws; the retriever then answers
 *   with BM25 for that request.
 * - Every call is appended to logs/embedding-calls.jsonl: model, kind, number of texts, characters, latency, status,
 *   attempts, token count. NEVER the texts (user questions are health data) and never the key.
 */
@Component
public class GeminiEmbedder implements Embedder {

    private static final Logger log = LoggerFactory.getLogger(GeminiEmbedder.class);

    static final int BATCH_SIZE = 100;
    static final List<Duration> BACKOFF = List.of(Duration.ofSeconds(2), Duration.ofSeconds(5));

    interface Sleeper { void sleep(Duration d) throws InterruptedException; }

    private final String apiKey, model, baseUrl;
    private final int dimensions;
    private final Duration timeout;
    private final ObjectMapper mapper;
    private final Path logFile;
    private final HttpClient http = HttpClient.newHttpClient();
    private final Sleeper sleeper;

    @Autowired
    public GeminiEmbedder(@Value("${gemini.api-key:}") String apiKey,
                          @Value("${gemini.embedding-model:gemini-embedding-001}") String model,
                          @Value("${gemini.base-url}") String baseUrl,
                          @Value("${gemini.embedding-dimensions:768}") int dimensions,
                          @Value("${gemini.timeout-seconds:30}") int timeoutSeconds,
                          @Value("${medbox.log-dir:logs}") String logDir,
                          ObjectMapper mapper) {
        this(apiKey, model, baseUrl, dimensions, timeoutSeconds, logDir, mapper, d -> Thread.sleep(d.toMillis()));
    }

    GeminiEmbedder(String apiKey, String model, String baseUrl, int dimensions, int timeoutSeconds,
                   String logDir, ObjectMapper mapper, Sleeper sleeper) {
        if (!model.matches("[a-zA-Z0-9._-]+")) throw new IllegalArgumentException("Invalid embedding model id");
        this.apiKey = apiKey;
        this.model = model;
        this.baseUrl = baseUrl;
        this.dimensions = dimensions;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
        this.mapper = mapper;
        this.logFile = Path.of(logDir, "embedding-calls.jsonl");
        this.sleeper = sleeper;
    }

    public boolean configured() { return apiKey != null && !apiKey.isBlank(); }

    public String model() { return model; }

    @Override public String id() { return model + "@" + dimensions; }

    @Override
    public List<double[]> embedDocuments(List<String> texts) throws IOException, InterruptedException {
        List<double[]> out = new ArrayList<>();
        for (int from = 0; from < texts.size(); from += BATCH_SIZE) {
            out.addAll(call(texts.subList(from, Math.min(texts.size(), from + BATCH_SIZE)), "RETRIEVAL_DOCUMENT", "documents"));
        }
        return out;
    }

    @Override
    public double[] embedQuery(String text) throws IOException, InterruptedException {
        return call(List.of(text), "RETRIEVAL_QUERY", "query").get(0);
    }

    private List<double[]> call(List<String> texts, String taskType, String kind) throws IOException, InterruptedException {
        if (!configured()) throw new IOException("GEMINI_API_KEY is not set");
        if (model.contains("embedding-2")) {
            throw new IOException("gemini-embedding-2 needs a task prefix in the text, which is not implemented; use gemini-embedding-001");
        }
        long t0 = System.nanoTime();
        int attempts = 0;
        int status = 0;
        String errorKind = null, error = null;
        JsonNode usage = null;
        try {
            String body = requestBody(texts, taskType);
            HttpResponse<String> resp;
            for (int i = 0; ; i++) {
                attempts++;
                resp = send(body);
                if ((resp.statusCode() != 503 && resp.statusCode() != 429) || i >= BACKOFF.size()) break;
                log.warn("Embedding API returned HTTP {} (attempt {}); retrying in {} s", resp.statusCode(), i + 1, BACKOFF.get(i).toSeconds());
                sleeper.sleep(BACKOFF.get(i));
            }
            status = resp.statusCode();
            if (status != 200) {
                errorKind = "http";
                error = GeminiVisionClient.redact(resp.body(), apiKey);
                throw new IOException("Embedding API returned HTTP " + status);
            }
            JsonNode root = mapper.readTree(resp.body());
            usage = root.path("usageMetadata");
            List<double[]> vectors = parse(root, texts.size());
            return vectors;
        } catch (HttpTimeoutException e) {
            errorKind = "timeout";
            throw e;
        } catch (IOException e) {
            if (errorKind == null) { errorKind = "network"; error = GeminiVisionClient.redact(e.toString(), apiKey); }
            throw e;
        } finally {
            long chars = 0;
            for (String t : texts) chars += t.length();
            writeLog(kind, texts.size(), chars, (System.nanoTime() - t0) / 1_000_000, status, attempts, usage, errorKind, error);
        }
    }

    String requestBody(List<String> texts, String taskType) throws IOException {
        ObjectNode root = mapper.createObjectNode();
        ArrayNode requests = root.putArray("requests");
        for (String t : texts) {
            ObjectNode r = requests.addObject();
            r.put("model", "models/" + model);
            r.putObject("content").putArray("parts").addObject().put("text", t);
            r.put("taskType", taskType);
            r.put("outputDimensionality", dimensions);
        }
        return mapper.writeValueAsString(root);
    }

    /** Package-private for tests. Normalises every vector to length 1. */
    List<double[]> parse(JsonNode root, int expected) throws IOException {
        JsonNode embeddings = root.path("embeddings");
        if (!embeddings.isArray() || embeddings.size() != expected) {
            throw new IOException("Expected " + expected + " embeddings, got " + (embeddings.isArray() ? embeddings.size() : 0));
        }
        List<double[]> out = new ArrayList<>();
        for (JsonNode e : embeddings) {
            JsonNode values = e.path("values");
            if (!values.isArray() || values.isEmpty()) throw new IOException("Embedding without values");
            double[] v = new double[values.size()];
            double norm = 0;
            for (int i = 0; i < v.length; i++) {
                v[i] = values.get(i).asDouble();
                norm += v[i] * v[i];
            }
            norm = Math.sqrt(norm);
            if (norm > 0) for (int i = 0; i < v.length; i++) v[i] /= norm;
            out.add(v);
        }
        return out;
    }

    private HttpResponse<String> send(String body) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/models/" + model + ":batchEmbedContents"))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey) // header, not URL: the key never appears in URLs or access logs
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private synchronized void writeLog(String kind, int count, long chars, long ms, int status, int attempts,
                                       JsonNode usage, String errorKind, String error) {
        try {
            ObjectNode n = mapper.createObjectNode();
            n.put("time", Instant.now().toString());
            n.put("model", model);
            n.put("kind", kind);
            n.put("texts", count);
            n.put("chars", chars);
            n.put("ms", ms);
            n.put("status", status);
            n.put("attempts", attempts);
            if (usage != null && !usage.isMissingNode() && !usage.isNull()) n.set("usage", usage);
            if (errorKind != null) n.put("errorKind", errorKind);
            if (error != null) n.put("error", error.length() > 500 ? error.substring(0, 500) + "…" : error);
            Files.createDirectories(logFile.getParent());
            Files.writeString(logFile, mapper.writeValueAsString(n) + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.warn("Could not write embedding log: {}", e.getMessage()); // logging must never break a request
        }
    }
}
