package kz.medbox.core;

import kz.medbox.core.Model.Leaflet;
import kz.medbox.core.Model.Passage;
import kz.medbox.core.Model.RetrievalResult;
import kz.medbox.core.Model.Section;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

/**
 * Retrieval restricted to the CONFIRMED product's leaflet (never across products),
 * so an answer can only be supported by that product's own text.
 *
 * Language: use the requested leaflet; if it does not exist (e.g. a future English leaflet),
 * fall back to Russian and set langFallback=true so the app can say so.
 *
 * Two modes, reported in RetrievalResult.method:
 * - "bm25": lexical only (no embedder configured, or the embedding service failed for this request).
 * - "hybrid": BM25 and dense (embedding) rankings combined by Reciprocal Rank Fusion
 *   (Cormack, Clarke, Büttcher, SIGIR 2009): score = Σ 1 / (K + rank). RRF needs no score scaling and has no
 *   weight to tune; K = 60 is the value from the paper.
 *
 * Hybrid candidates: a section is returned if BM25 matched it OR its cosine similarity to the question is at least
 * denseFloor. Without a floor, dense search would return something for every question, even one the leaflet does
 * not answer, and the cheap "nothing found" abstention of BM25 would be lost. The floor is a starting value that
 * must be tuned on the tuning split only.
 *
 * Section embeddings are computed lazily on the first question for a leaflet. Long sections are split into chunks
 * (TextChunker) because embedding services may silently truncate long input; a section's dense score is the best
 * of its chunks. Any embedding failure falls back to BM25 for that request and pauses embedding calls for a
 * minute, so a rate limit does not make every question slow.
 */
public final class Retriever {

    public static final int RRF_K = 60;
    static final int CHUNK_CHARS = 3000;
    private static final long DENSE_PAUSE_MS = 60_000;
    private static final System.Logger LOG = System.getLogger(Retriever.class.getName());

    private static final class Entry {
        final Leaflet leaflet;
        final Bm25Index index;
        /** Per section, the vectors of its chunks; null until computed. */
        volatile List<List<double[]>> dense;

        Entry(Leaflet leaflet, Bm25Index index) {
            this.leaflet = leaflet;
            this.index = index;
        }
    }

    private final Catalogue catalogue;
    private final Embedder embedder;
    private final double denseFloor;
    private final Map<String, Entry> indexes = new HashMap<>();
    private volatile long densePausedUntil;

    /** BM25 only. */
    public Retriever(Catalogue catalogue) {
        this(catalogue, null, 0);
    }

    /** Hybrid when embedder is not null. */
    public Retriever(Catalogue catalogue, Embedder embedder, double denseFloor) {
        this.catalogue = catalogue;
        this.embedder = embedder;
        this.denseFloor = denseFloor;
        for (Leaflet l : catalogue.allLeaflets()) {
            List<String> docs = new ArrayList<>();
            for (Section s : l.sections()) {
                docs.add(s.title() + " " + SectionTypes.keywords(s.type(), l.lang()) + " " + s.text());
            }
            indexes.put(key(l.variantId(), l.lang()), new Entry(l, new Bm25Index(docs, l.lang())));
        }
    }

    public RetrievalResult retrieve(String variantId, String lang, String question, int k) {
        if (catalogue.get(variantId).isEmpty()) throw new NoSuchElementException("Unknown product: " + variantId);
        String requested = lang == null || lang.isBlank() ? "ru" : lang;
        Optional<Entry> e = Optional.ofNullable(indexes.get(key(variantId, requested)));
        boolean fallback = false;
        if (e.isEmpty()) {
            e = Optional.ofNullable(indexes.get(key(variantId, "ru")));
            fallback = true;
        }
        if (e.isEmpty()) throw new NoSuchElementException("No leaflet for product: " + variantId);

        Entry entry = e.get();
        int limit = Math.max(1, k);
        List<double[]> hits = null;
        if (embedder != null && System.currentTimeMillis() >= densePausedUntil) {
            hits = hybridHits(entry, question, limit);
        }
        String method = "hybrid";
        if (hits == null) {
            hits = entry.index.search(question, limit);
            method = "bm25";
        }

        List<Passage> out = new ArrayList<>();
        for (double[] hit : hits) {
            Section s = entry.leaflet.sections().get((int) hit[0]);
            out.add(new Passage(s.passageId(), variantId, entry.leaflet.lang(), s.type(), s.title(),
                    s.text(), entry.leaflet.sourceUrl(), Math.round(hit[1] * 1000.0) / 1000.0));
        }
        return new RetrievalResult(variantId, requested, entry.leaflet.lang(), fallback, out, method);
    }

    /** Hybrid ranking, or null if the embedding service failed (caller falls back to BM25). */
    private List<double[]> hybridHits(Entry entry, String question, int k) {
        try {
            List<List<double[]>> sectionVectors = sectionVectors(entry);
            double[] q = embedder.embedQuery(question);
            int n = entry.leaflet.sections().size();

            double[] bm25 = new double[n];
            List<String> qTokens = TextNorm.indexTokens(question, entry.leaflet.lang());
            for (int i = 0; i < n; i++) bm25[i] = entry.index.score(qTokens, i);

            double[] cos = new double[n];
            for (int i = 0; i < n; i++) {
                double best = -1;
                for (double[] v : sectionVectors.get(i)) best = Math.max(best, cosine(q, v));
                cos[i] = best;
            }
            return fuse(bm25, cos, denseFloor, k);
        } catch (Exception ex) {
            LOG.log(System.Logger.Level.WARNING, "Embedding failed, using BM25 for this request: {0}",
                    ex.getClass().getSimpleName());
            densePausedUntil = System.currentTimeMillis() + DENSE_PAUSE_MS;
            return null;
        }
    }

    /**
     * Reciprocal Rank Fusion of a BM25 ranking (sections with score &gt; 0) and a dense ranking (all sections),
     * restricted to candidates matched by BM25 or with cosine &gt;= denseFloor. Package-private for tests.
     * Scores are scaled to at most 1 (a section ranked first in both lists).
     */
    static List<double[]> fuse(double[] bm25, double[] cos, double denseFloor, int k) {
        int n = bm25.length;
        Integer[] byBm25 = indices(n), byCos = indices(n);
        Arrays.sort(byBm25, Comparator.comparingDouble((Integer i) -> bm25[i]).reversed());
        Arrays.sort(byCos, Comparator.comparingDouble((Integer i) -> cos[i]).reversed());
        int[] rankBm25 = new int[n], rankCos = new int[n];
        for (int r = 0; r < n; r++) {
            rankBm25[byBm25[r]] = r + 1;
            rankCos[byCos[r]] = r + 1;
        }
        double max = 2.0 / (RRF_K + 1);
        List<double[]> hits = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            boolean lexical = bm25[i] > 0;
            if (!lexical && cos[i] < denseFloor) continue;
            double score = 1.0 / (RRF_K + rankCos[i]) + (lexical ? 1.0 / (RRF_K + rankBm25[i]) : 0.0);
            hits.add(new double[]{i, score / max});
        }
        hits.sort(Comparator.comparingDouble((double[] h) -> h[1]).reversed()
                .thenComparingDouble(h -> h[0]));
        return hits.subList(0, Math.min(k, hits.size()));
    }

    private static Integer[] indices(int n) {
        Integer[] a = new Integer[n];
        for (int i = 0; i < n; i++) a[i] = i;
        return a;
    }

    /** Cosine similarity; 0 for a zero vector. Vectors from different models/dimensions are an error. */
    static double cosine(double[] a, double[] b) {
        if (a.length != b.length) throw new IllegalArgumentException("Embedding dimensions differ: " + a.length + " vs " + b.length);
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }

    private List<List<double[]>> sectionVectors(Entry entry) throws Exception {
        List<List<double[]>> ready = entry.dense;
        if (ready != null) return ready;
        synchronized (entry) {
            if (entry.dense != null) return entry.dense;
            List<String> texts = new ArrayList<>();
            List<Integer> owner = new ArrayList<>();
            List<Section> sections = entry.leaflet.sections();
            for (int i = 0; i < sections.size(); i++) {
                Section s = sections.get(i);
                List<String> chunks = TextChunker.split(s.text(), CHUNK_CHARS);
                if (chunks.isEmpty()) chunks = List.of(""); // keep one vector per section; the title still carries meaning
                for (String c : chunks) {
                    texts.add((s.title() + "\n" + c).strip());
                    owner.add(i);
                }
            }
            List<double[]> vectors = embedder.embedDocuments(texts);
            if (vectors.size() != texts.size()) throw new IllegalStateException("Embedder returned " + vectors.size() + " vectors for " + texts.size() + " texts");
            List<List<double[]>> bySection = new ArrayList<>();
            for (int i = 0; i < sections.size(); i++) bySection.add(new ArrayList<>());
            for (int j = 0; j < vectors.size(); j++) bySection.get(owner.get(j)).add(vectors.get(j));
            entry.dense = bySection;
            return bySection;
        }
    }

    private static String key(String id, String lang) { return id + "|" + lang; }
}
