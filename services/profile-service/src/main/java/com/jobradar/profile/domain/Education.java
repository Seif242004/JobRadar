package com.jobradar.profile.domain;

/** One education line of the CV header; free text, because CVs print dates in many ways. */
public record Education(String school, String degree, String start, String end, String details) {}
