package kz.medbox.embed;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The real HTTP client against a local fake of the Gemini embedding endpoint (no network, no key). */
class GeminiEmbedderTest {

    private static final String KEY = "AIza" + "x".repeat(35); // shaped like a key, obviously fake
    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;
    private String baseUrl;
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> bodies = new CopyOnWriteArrayList<>();
    private final List<String> keyHeaders = new CopyOnWriteArrayList<>();
    private final AtomicInteger calls = new AtomicInteger();
    /** Scripted statuses per call number (1-based); anything not listed is 200. */
    private final java.util.Map<Integer, Integer> statusByCall = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile String errorBody = "{\"error\":{\"message\":\"overloaded\"}}";
    private volatile int vectorsToReturnDelta = 0;

    @TempDir Path logs;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            int n = calls.incrementAndGet();
            paths.add(ex.getRequestURI().toString());
            keyHeaders.add(String.valueOf(ex.getRequestHeaders().getFirst("x-goog-api-key")));
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(body);
            int status = statusByCall.getOrDefault(n, 200);
            String resp;
            if (status == 200) {
                JsonNode req = mapper.readTree(body);
                ObjectNode out = mapper.createObjectNode();
                ArrayNode emb = out.putArray("embeddings");
                int count = req.path("requests").size() + vectorsToReturnDelta;
                for (int i = 0; i < count; i++) emb.addObject().putArray("values").add(3.0).add(4.0);
                out.putObject("usageMetadata").put("promptTokenCount", 7);
                resp = mapper.writeValueAsString(out);
            } else {
                resp = errorBody;
            }
            byte[] bytes = resp.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() { server.stop(0); }

    private GeminiEmbedder embedder(String key, String model, List<Duration> slept) {
        return new GeminiEmbedder(key, model, baseUrl, 768, 10, logs.toString(), mapper, slept::add);
    }

    private GeminiEmbedder embedder() { return embedder(KEY, "gemini-embedding-001", new ArrayList<>()); }

    private String log() throws IOException {
        Path f = logs.resolve("embedding-calls.jsonl");
        return Files.exists(f) ? Files.readString(f) : "";
    }

    @Test
    void documentsAreEmbeddedAsRetrievalDocumentsAndVectorsAreNormalised() throws Exception {
        List<double[]> v = embedder().embedDocuments(List.of("раздел один", "раздел два"));

        assertEquals(2, v.size());
        assertEquals(0.6, v.get(0)[0], 1e-9); // (3, 4) / 5
        assertEquals(0.8, v.get(0)[1], 1e-9);

        assertEquals("/models/gemini-embedding-001:batchEmbedContents", paths.get(0));
        JsonNode req = mapper.readTree(bodies.get(0)).path("requests");
        assertEquals(2, req.size());
        assertEquals("models/gemini-embedding-001", req.get(0).path("model").asText());
        assertEquals("RETRIEVAL_DOCUMENT", req.get(0).path("taskType").asText());
        assertEquals(768, req.get(0).path("outputDimensionality").asInt());
        assertEquals("раздел один", req.get(0).path("content").path("parts").get(0).path("text").asText());
    }

    @Test
    void questionsAreEmbeddedAsRetrievalQueries() throws Exception {
        embedder().embedQuery("Можно ли детям?");
        JsonNode req = mapper.readTree(bodies.get(0)).path("requests");
        assertEquals(1, req.size());
        assertEquals("RETRIEVAL_QUERY", req.get(0).path("taskType").asText());
    }

    @Test
    void keyTravelsInTheHeaderNeverInTheUrl() throws Exception {
        embedder().embedQuery("вопрос");
        assertEquals(KEY, keyHeaders.get(0));
        assertFalse(paths.get(0).contains(KEY));
        assertFalse(paths.get(0).contains("key="));
    }

    @Test
    void largeInputIsSentInBatchesOf100() throws Exception {
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < 250; i++) texts.add("текст " + i);
        List<double[]> v = embedder().embedDocuments(texts);
        assertEquals(250, v.size());
        assertEquals(3, calls.get());
        assertEquals(100, mapper.readTree(bodies.get(0)).path("requests").size());
        assertEquals(50, mapper.readTree(bodies.get(2)).path("requests").size());
    }

    @Test
    void overloadedServiceIsRetriedAfterAShortWait() throws Exception {
        statusByCall.put(1, 503);
        List<Duration> slept = new ArrayList<>();
        double[] v = embedder(KEY, "gemini-embedding-001", slept).embedQuery("вопрос");
        assertEquals(2, calls.get());
        assertEquals(List.of(Duration.ofSeconds(2)), slept);
        assertEquals(2, v.length);
        assertTrue(log().contains("\"attempts\":2"));
    }

    @Test
    void persistentOverloadGivesUpAfterThreeAttempts() {
        statusByCall.put(1, 503);
        statusByCall.put(2, 503);
        statusByCall.put(3, 503);
        assertThrows(IOException.class, () -> embedder().embedQuery("вопрос"));
        assertEquals(3, calls.get());
    }

    @Test
    void otherErrorsAreNotRetried() {
        statusByCall.put(1, 400);
        assertThrows(IOException.class, () -> embedder().embedQuery("вопрос"));
        assertEquals(1, calls.get());
    }

    @Test
    void wrongNumberOfVectorsIsAnError() {
        vectorsToReturnDelta = -1;
        assertThrows(IOException.class, () -> embedder().embedDocuments(List.of("а", "б")));
    }

    @Test
    void logNeverContainsTextsOrTheKey() throws Exception {
        embedder().embedQuery("секретный вопрос про лечение моего ребёнка");
        statusByCall.put(2, 400);
        errorBody = "{\"error\":{\"message\":\"bad request for key " + KEY + "\"}}";
        assertThrows(IOException.class, () -> embedder().embedQuery("ещё один секретный вопрос"));

        String log = log();
        assertTrue(log.contains("\"kind\":\"query\""));
        assertTrue(log.contains("\"status\":400"));
        assertTrue(log.contains("\"promptTokenCount\":7"));
        assertFalse(log.contains("секретный"), "question text must never be logged");
        assertFalse(log.contains(KEY), "key must never be logged");
    }

    @Test
    void embeddingTwoModelIsRejectedInsteadOfSilentlyWorse() {
        IOException e = assertThrows(IOException.class, () -> embedder(KEY, "gemini-embedding-2", new ArrayList<>()).embedQuery("x"));
        assertTrue(e.getMessage().contains("not implemented"));
        assertEquals(0, calls.get());
    }

    @Test
    void withoutAKeyNothingIsSent() {
        GeminiEmbedder e = embedder("", "gemini-embedding-001", new ArrayList<>());
        assertFalse(e.configured());
        assertThrows(IOException.class, () -> e.embedQuery("x"));
        assertEquals(0, calls.get());
    }

    @Test
    void idChangesWithModelAndDimensionsSoCachedVectorsAreNotReused() {
        assertEquals("gemini-embedding-001@768", embedder().id());
        assertEquals("other-model@768", embedder(KEY, "other-model", new ArrayList<>()).id());
    }
}
