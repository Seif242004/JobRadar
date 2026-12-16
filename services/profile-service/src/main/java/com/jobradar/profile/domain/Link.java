package com.jobradar.profile.domain;

/** A labelled link on the CV header, for example {@code GitHub → https://github.com/you}. */
public record Link(String label, String url) {}
