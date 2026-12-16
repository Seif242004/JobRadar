package com.jobradar.profile.api;

/** @param acknowledgeFlags must be true to accept a suggestion that carries validator warnings */
public record AcceptSuggestionRequest(boolean acknowledgeFlags) {}
