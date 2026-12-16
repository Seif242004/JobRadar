package com.jobradar.application.application.view;

import java.time.Instant;

/**
 * @param sender     the configured sender ({@code gmail}, {@code smtp}, {@code log})
 * @param configured whether Gmail linking can work on this instance
 */
public record GmailStatusView(boolean linked, Instant linkedAt, String scope, boolean configured, String sender) {}
