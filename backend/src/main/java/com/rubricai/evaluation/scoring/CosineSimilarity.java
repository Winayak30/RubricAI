package com.rubricai.evaluation.scoring;

/**
 * Dimension-checked cosine similarity clamped to {@code [0, 1]} (returns {@code 0.0} for zero vectors).
 */
public final class CosineSimilarity {

    private CosineSimilarity() {
    }

    public static double cosine(float[] a, float[] b) {
        if (a == null || b == null) {
            throw new IllegalArgumentException("Embedding vectors must not be null");
        }
        if (a.length == 0 || a.length != b.length) {
            throw new IllegalArgumentException(
                    "Embedding dimension mismatch: " + a.length + " vs " + b.length);
        }

        double dot = 0.0;
        double normA = 0.0;
        double normB = 0.0;
        for (int i = 0; i < a.length; i++) {
            double va = a[i];
            double vb = b[i];
            dot += va * vb;
            normA += va * va;
            normB += vb * vb;
        }
        if (normA == 0.0 || normB == 0.0) {
            return 0.0;
        }
        double raw = dot / (Math.sqrt(normA) * Math.sqrt(normB));
        if (Double.isNaN(raw) || raw <= 0.0) {
            return 0.0;
        }
        return Math.min(1.0, raw);
    }
}
