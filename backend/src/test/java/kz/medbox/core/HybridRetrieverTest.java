package kz.medbox.core;

import kz.medbox.core.Model.Leaflet;
import kz.medbox.core.Model.RetrievalResult;
import kz.medbox.core.Model.Section;
import kz.medbox.core.Model.Variant;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Hybrid retrieval with a fake embedder: no network, deterministic "meaning" axes. */
class HybridRetrieverTest {

    /**
     * Four meaning axes: 0 children, 1 storage, 2 other leaflet sections, 3 unrelated to a leaflet.
     * Keywords stand in for what a real embedding model knows: "малыш" and "педиатр" mean the same thing.
     */
    static class FakeEmbedder implements Embedder {
        final AtomicInteger documentCalls = new AtomicInteger(), queryCalls = new AtomicInteger();
        final List<String> documents = new ArrayList<>();
        boolean fail;
        int dimension = 4;

        @Override public String id() { return "fake"; }

        @Override public List<double[]> embedDocuments(List<String> texts) {
            documentCalls.incrementAndGet();
            if (fail) throw new IllegalStateException("embedding service down");
            documents.addAll(texts);
            List<double[]> out = new ArrayList<>();
            for (String t : texts) out.add(vector(t, false));
            return out;
        }

        @Override public double[] embedQuery(String text) {
            queryCalls.incrementAndGet();
            if (fail) throw new IllegalStateException("embedding service down");
            return vector(text, true);
        }

        private double[] vector(String t, boolean query) {
            String s = t.toLowerCase();
            double[] v = new double[dimension];
            if (s.contains("педиатр") || s.contains("малыш") || s.contains("ребён")) v[0] = 1;
            else if (s.contains("хранени") || s.contains("холодильник")) v[1] = 1;
            else if (query) v[3] = 1;   // a question the leaflet cannot answer
            else v[2] = 1;              // any other leaflet section
            return v;
        }
    }

    private static Retriever retriever(FakeEmbedder e, double floor) {
        return new Retriever(TestData.catalogue(), e, floor);
    }

    @Test
    void denseSearchFindsWhatWordsMiss() {
        String question = "Подходит ли это малышам?";
        // BM25 alone: no word of the question appears in any section.
        RetrievalResult lexical = new Retriever(TestData.catalogue()).retrieve("para-500", "ru", question, 3);
        assertTrue(lexical.passages().isEmpty());
        assertEquals("bm25", lexical.method());

        RetrievalResult hybrid = retriever(new FakeEmbedder(), 0.5).retrieve("para-500", "ru", question, 3);
        assertEquals("hybrid", hybrid.method());
        assertEquals("children", hybrid.passages().get(0).sectionType());
    }

    @Test
    void floorKeepsAbstentionForQuestionsTheLeafletCannotAnswer() {
        // cosine to every section is 0 and no word matches: nothing is returned, as with BM25.
        RetrievalResult r = retriever(new FakeEmbedder(), 0.5).retrieve("para-500", "ru", "Курс доллара сегодня?", 3);
        assertEquals("hybrid", r.method());
        assertTrue(r.passages().isEmpty());
    }

    @Test
    void passagesStayInsideTheConfirmedProduct() {
        RetrievalResult r = retriever(new FakeEmbedder(), 0.0).retrieve("ibu-susp", "ru", "Как хранить?", 10);
        assertTrue(r.passages().stream().allMatch(p -> p.variantId().equals("ibu-susp")));
        assertTrue(r.passages().stream().allMatch(p -> p.passageId().startsWith("ibu-susp:")));
    }

    @Test
    void embeddingFailureFallsBackToBm25AndPausesEmbeddingCalls() {
        FakeEmbedder e = new FakeEmbedder();
        e.fail = true;
        Retriever r = retriever(e, 0.5);

        RetrievalResult first = r.retrieve("para-500", "ru", "Как хранить?", 3);
        assertEquals("bm25", first.method());
        assertEquals("storage", first.passages().get(0).sectionType(), "BM25 still answers");
        int callsAfterFirst = e.documentCalls.get();

        RetrievalResult second = r.retrieve("para-500", "ru", "Как хранить?", 3);
        assertEquals("bm25", second.method());
        assertEquals(callsAfterFirst, e.documentCalls.get(), "no new embedding call during the pause");
    }

    @Test
    void mismatchedVectorDimensionsFallBackInsteadOfCrashing() {
        FakeEmbedder e = new FakeEmbedder() {
            @Override public double[] embedQuery(String text) { return new double[]{1, 0}; } // 2 dims vs 4
        };
        RetrievalResult r = retriever(e, 0.5).retrieve("para-500", "ru", "Как хранить?", 3);
        assertEquals("bm25", r.method());
    }

    @Test
    void sectionVectorsAreComputedOncePerLeaflet() {
        FakeEmbedder e = new FakeEmbedder();
        Retriever r = retriever(e, 0.5);
        r.retrieve("para-500", "ru", "Как хранить?", 3);
        r.retrieve("para-500", "ru", "Можно детям?", 3);
        assertEquals(1, e.documentCalls.get());
        assertEquals(2, e.queryCalls.get());
    }

    @Test
    void longSectionsAreSplitBeforeEmbeddingAndNoTextIsLost() {
        String sentence = "Таблетки следует хранить в сухом месте при комнатной температуре. ";
        String longText = sentence.repeat(120); // about 8000 characters
        Variant v = new Variant("long", "Тест", "тест", "1 мг", "таблетки", "Фабрика", "T", null, true);
        Leaflet l = new Leaflet("long", "ru", "https://example.org/x", "2026-12-13",
                List.of(new Section("long:ru:storage:0", "storage", "Условия хранения", longText)));
        FakeEmbedder e = new FakeEmbedder();
        new Retriever(new Catalogue(List.of(v), List.of(l)), e, 0.5).retrieve("long", "ru", "Как хранить?", 1);

        assertTrue(e.documents.size() >= 3, "expected several chunks, got " + e.documents.size());
        for (String d : e.documents) assertTrue(d.length() <= Retriever.CHUNK_CHARS + 100, "chunk too long: " + d.length());
        String joined = String.join(" ", e.documents).replace("Условия хранения\n", "");
        assertEquals(longText.strip().replaceAll("\\s+", " "), joined.strip().replaceAll("\\s+", " "));
    }

    // --- fusion arithmetic ---

    @Test
    void fusionRanksFirstInBothListsAtOne() {
        double[] bm25 = {0, 3, 1};
        double[] cos = {0.1, 0.9, 0.2};
        List<double[]> hits = Retriever.fuse(bm25, cos, 0.0, 3);
        assertEquals(1, (int) hits.get(0)[0]);
        assertEquals(1.0, hits.get(0)[1], 1e-9);
        assertTrue(hits.get(0)[1] > hits.get(1)[1]);
    }

    @Test
    void sectionWithoutWordMatchNeedsCosineAboveFloor() {
        double[] bm25 = {2, 0, 0};
        double[] cos = {0.4, 0.7, 0.3};
        List<double[]> hits = Retriever.fuse(bm25, cos, 0.5, 5);
        List<Integer> ids = hits.stream().map(h -> (int) h[0]).toList();
        assertEquals(List.of(0, 1), ids.stream().sorted().toList(), "section 2: no words and cosine below floor");
    }

    @Test
    void kLimitsResultsAndTiesAreStable() {
        double[] bm25 = {1, 1, 1, 1};
        double[] cos = {0.5, 0.5, 0.5, 0.5};
        List<double[]> hits = Retriever.fuse(bm25, cos, 0.0, 2);
        assertEquals(2, hits.size());
        assertEquals(List.of(0, 1), hits.stream().map(h -> (int) h[0]).toList());
    }

    @Test
    void cosineBasics() {
        assertEquals(1.0, Retriever.cosine(new double[]{1, 2}, new double[]{2, 4}), 1e-9);
        assertEquals(0.0, Retriever.cosine(new double[]{1, 0}, new double[]{0, 1}), 1e-9);
        assertEquals(0.0, Retriever.cosine(new double[]{0, 0}, new double[]{1, 1}), 1e-9);
    }
}
