package com.rubricai.llm.mock;

import com.rubricai.common.config.LlmProperties;
import com.rubricai.llm.EmbeddingClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Keyless, deterministic embedding for the {@code mock} profile, built with feature hashing.
 *
 * <p>Each lower-cased word is hashed to one of {@code dimension} slots and adds +1 or -1 there (the
 * sign comes from another hash bit, so collisions tend to cancel instead of piling up). The vector is
 * then scaled to length 1. Two texts that share many words get a high cosine, unrelated texts get a
 * cosine near 0, and identical texts get exactly 1 (up to float rounding). The hash is FNV-1a over
 * UTF-8 bytes, which is fixed by definition, so results are the same on every JVM and every run.
 *
 * <p>It measures word overlap, not meaning: "car" and "automobile" are unrelated here. That is enough
 * for demos and tests; the real client provides real semantics.
 */
@Component
@Profile("mock")
public class MockEmbeddingClient implements EmbeddingClient {

    private static final long FNV_OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;

    private final int dimension;

    @Autowired
    public MockEmbeddingClient(LlmProperties properties) {
        this(properties.embeddingDimension());
    }

    public MockEmbeddingClient(int dimension) {
        if (dimension < 1) {
            throw new IllegalArgumentException("dimension must be at least 1");
        }
        this.dimension = dimension;
    }

    @Override
    public float[] embed(String text) {
        Objects.requireNonNull(text, "text");
        List<String> tokens = MockText.tokens(text);
        if (tokens.isEmpty()) {
            // A zero vector cannot be normalised. Text without any word (empty, punctuation only)
            // maps to the vector of one fixed token, so the result is still a unit vector.
            tokens = List.of("");
        }

        double[] vector = new double[dimension];
        for (String token : tokens) {
            long hash = fnv1a64(token);
            int slot = (int) ((hash & 0xffffffffL) % dimension);
            vector[slot] += (hash >>> 63) == 0 ? 1.0 : -1.0;
        }

        double squares = 0;
        for (double v : vector) {
            squares += v * v;
        }
        if (squares == 0) {
            // Only reachable when every contribution cancelled (for example two colliding tokens of
            // opposite sign and nothing else). Fall back to a fixed unit vector.
            vector[0] = 1.0;
            squares = 1.0;
        }
        double norm = Math.sqrt(squares);
        float[] result = new float[dimension];
        for (int i = 0; i < dimension; i++) {
            result[i] = (float) (vector[i] / norm);
        }
        return result;
    }

    @Override
    public int dimension() {
        return dimension;
    }

    private static long fnv1a64(String value) {
        long hash = FNV_OFFSET_BASIS;
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            hash ^= (b & 0xff);
            hash *= FNV_PRIME;
        }
        return hash;
    }
}
