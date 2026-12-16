package com.jobradar.llmgateway.domain;

/**
 * Fits any provider's vector to the size every pgvector column in the system uses. Truncation is right for
 * Matryoshka-trained models (the leading components carry the most information) and harmless padding keeps
 * smaller models usable; renormalising afterwards keeps cosine similarity meaningful.
 */
public final class VectorFitter {

    private VectorFitter() {}

    public static float[] fit(float[] vector, int dimensions) {
        if (dimensions <= 0) {
            throw new IllegalArgumentException("dimensions must be positive");
        }
        float[] fitted = new float[dimensions];
        System.arraycopy(vector, 0, fitted, 0, Math.min(vector.length, dimensions));
        return normalize(fitted);
    }

    /** Scales to unit L2 norm; an all-zero vector stays zero rather than becoming NaN. */
    public static float[] normalize(float[] vector) {
        double sum = 0;
        for (float v : vector) {
            sum += (double) v * v;
        }
        if (sum == 0) {
            return vector;
        }
        double norm = Math.sqrt(sum);
        for (int i = 0; i < vector.length; i++) {
            vector[i] = (float) (vector[i] / norm);
        }
        return vector;
    }
}
