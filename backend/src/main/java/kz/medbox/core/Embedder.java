package kz.medbox.core;

import java.util.List;

/**
 * Turns text into vectors for dense retrieval. Framework-free so the retriever can be tested with a fake.
 * Implementations: kz.medbox.embed.GeminiEmbedder (real), CachingEmbedder (decorator), fakes in tests.
 *
 * Documents and queries are embedded differently on purpose (retrieval models are trained for that asymmetry).
 */
public interface Embedder {

    /** Identifies model + settings; part of every cache key so a changed model never reuses old vectors. */
    String id();

    /** One vector per text, same order. */
    List<double[]> embedDocuments(List<String> texts) throws Exception;

    double[] embedQuery(String text) throws Exception;
}
