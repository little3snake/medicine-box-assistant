package kz.medbox.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Stores DOCUMENT vectors on disk so leaflet sections are embedded once, not on every start (saves free-tier quota
 * and makes evaluation runs repeatable). Key = SHA-256 of embedder id + text, so a different model or dimension
 * never reuses old vectors. Queries are never cached: they are the users' health questions and must not be
 * written to disk. A corrupt or unreadable cache file is ignored and recomputed.
 */
public final class CachingEmbedder implements Embedder {

    private final Embedder delegate;
    private final Path dir;

    public CachingEmbedder(Embedder delegate, Path dir) {
        this.delegate = delegate;
        this.dir = dir;
    }

    @Override public String id() { return delegate.id(); }

    @Override public double[] embedQuery(String text) throws Exception {
        return delegate.embedQuery(text);
    }

    @Override public List<double[]> embedDocuments(List<String> texts) throws Exception {
        double[][] result = new double[texts.size()][];
        List<String> missing = new ArrayList<>();
        List<Integer> missingAt = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            double[] cached = read(file(texts.get(i)));
            if (cached != null) {
                result[i] = cached;
            } else {
                missing.add(texts.get(i));
                missingAt.add(i);
            }
        }
        if (!missing.isEmpty()) {
            List<double[]> fresh = delegate.embedDocuments(missing);
            if (fresh.size() != missing.size()) throw new IllegalStateException("Embedder returned " + fresh.size() + " vectors for " + missing.size() + " texts");
            for (int j = 0; j < fresh.size(); j++) {
                result[missingAt.get(j)] = fresh.get(j);
                write(file(missing.get(j)), fresh.get(j));
            }
        }
        return List.of(result);
    }

    private Path file(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(delegate.id().getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(text.getBytes(StandardCharsets.UTF_8));
            return dir.resolve(HexFormat.of().formatHex(md.digest()) + ".vec");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static double[] read(Path f) {
        try {
            if (!Files.isRegularFile(f)) return null;
            String s = Files.readString(f, StandardCharsets.UTF_8).strip();
            if (s.isEmpty()) return null;
            String[] parts = s.split(",");
            double[] v = new double[parts.length];
            for (int i = 0; i < parts.length; i++) v[i] = Double.parseDouble(parts[i]);
            return v;
        } catch (IOException | NumberFormatException e) {
            return null; // corrupt cache entry: recompute
        }
    }

    private void write(Path f, double[] v) {
        try {
            Files.createDirectories(dir);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < v.length; i++) sb.append(i == 0 ? "" : ",").append(v[i]);
            Path tmp = Files.createTempFile(dir, "vec", ".tmp");
            Files.writeString(tmp, sb, StandardCharsets.UTF_8);
            Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            // A cache that cannot be written must never break a request.
            System.getLogger(CachingEmbedder.class.getName()).log(System.Logger.Level.WARNING, "Could not write embedding cache: {0}", e.getClass().getSimpleName());
        }
    }
}
