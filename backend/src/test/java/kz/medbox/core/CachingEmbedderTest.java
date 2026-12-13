package kz.medbox.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CachingEmbedderTest {

    @TempDir Path dir;

    private static final class Counting implements Embedder {
        final List<List<String>> documentCalls = new ArrayList<>();
        int queryCalls;
        String id = "m@3";

        @Override public String id() { return id; }

        @Override public List<double[]> embedDocuments(List<String> texts) {
            documentCalls.add(List.copyOf(texts));
            List<double[]> out = new ArrayList<>();
            for (String t : texts) out.add(new double[]{t.length(), 1.0 / 3.0, -2.5e-7});
            return out;
        }

        @Override public double[] embedQuery(String text) {
            queryCalls++;
            return new double[]{1, 2, 3};
        }
    }

    @Test
    void secondRunReadsEverythingFromDisk() throws Exception {
        Counting inner = new Counting();
        CachingEmbedder c = new CachingEmbedder(inner, dir);
        List<double[]> first = c.embedDocuments(List.of("один", "два два"));
        List<double[]> second = new CachingEmbedder(new Counting(), dir).embedDocuments(List.of("один", "два два"));

        assertEquals(1, inner.documentCalls.size());
        assertArrayEquals(first.get(0), second.get(0), 0.0, "round trip must not lose precision");
        assertArrayEquals(first.get(1), second.get(1), 0.0);
    }

    @Test
    void onlyMissingTextsAreSentAndOrderIsKept() throws Exception {
        Counting inner = new Counting();
        CachingEmbedder c = new CachingEmbedder(inner, dir);
        c.embedDocuments(List.of("а", "бб"));
        List<double[]> v = c.embedDocuments(List.of("бб", "новый", "а"));

        assertEquals(List.of("новый"), inner.documentCalls.get(1));
        assertEquals(2.0, v.get(0)[0]);
        assertEquals(5.0, v.get(1)[0]);
        assertEquals(1.0, v.get(2)[0]);
    }

    @Test
    void anotherModelNeverReusesOldVectors() throws Exception {
        Counting a = new Counting();
        new CachingEmbedder(a, dir).embedDocuments(List.of("текст"));
        Counting b = new Counting();
        b.id = "other@3";
        new CachingEmbedder(b, dir).embedDocuments(List.of("текст"));
        assertEquals(1, b.documentCalls.size());
    }

    @Test
    void queriesAreNeverWrittenToDisk() throws Exception {
        Counting inner = new Counting();
        CachingEmbedder c = new CachingEmbedder(inner, dir);
        c.embedQuery("у моего ребёнка температура");
        c.embedQuery("у моего ребёнка температура");
        assertEquals(2, inner.queryCalls);
        try (Stream<Path> s = Files.exists(dir) ? Files.list(dir) : Stream.empty()) {
            assertEquals(0, s.count());
        }
    }

    @Test
    void corruptCacheFileIsRecomputed() throws Exception {
        Counting inner = new Counting();
        CachingEmbedder c = new CachingEmbedder(inner, dir);
        c.embedDocuments(List.of("текст"));
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : s.toList()) Files.writeString(p, "not,a,number");
        }
        List<double[]> v = c.embedDocuments(List.of("текст"));
        assertEquals(2, inner.documentCalls.size());
        assertTrue(v.get(0).length == 3);
    }
}
