package com.jobradar.matching.domain;

import java.util.UUID;

/** One of the user's bullets closest to a posting; similarity is cosine similarity in [-1, 1]. */
public record NearBullet(UUID bulletId, String text, double similarity) {}
