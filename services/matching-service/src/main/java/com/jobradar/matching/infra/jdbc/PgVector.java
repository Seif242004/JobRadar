package com.jobradar.matching.infra.jdbc;

/**
 * pgvector's text form, {@code [0.1,0.2,...]}. Vectors travel as this literal with a {@code ::vector}
 * cast in SQL, so no driver extension or extra library is needed.
 */
public final class PgVector {

    private PgVector() {}

    public static String literal(float[] vector) {
        if (vector == null || vector.length == 0) {
            throw new IllegalArgumentException("a vector needs at least one dimension");
        }
        StringBuilder text = new StringBuilder(vector.length * 10).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (!Float.isFinite(vector[i])) {
                throw new IllegalArgumentException("pgvector rejects NaN and infinity (dimension " + i + ")");
            }
            if (i > 0) {
                text.append(',');
            }
            text.append(vector[i]);
        }
        return text.append(']').toString();
    }

    /** Parses the text form back, as Postgres prints it when a vector column is read as text. */
    public static float[] parse(String literal) {
        String body = literal.strip();
        if (body.length() < 2 || body.charAt(0) != '[' || body.charAt(body.length() - 1) != ']') {
            throw new IllegalArgumentException("not a pgvector literal: " + literal);
        }
        body = body.substring(1, body.length() - 1).strip();
        if (body.isEmpty()) {
            return new float[0];
        }
        String[] parts = body.split(",");
        float[] vector = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            vector[i] = Float.parseFloat(parts[i].strip());
        }
        return vector;
    }
}
