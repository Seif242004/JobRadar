package com.jobradar.profile.domain;

import java.util.Locale;

/** Human labels for well-known profile links. */
public final class LinkLabels {

    private LinkLabels() {}

    public static String forUrl(String url) {
        String lower = url == null ? "" : url.toLowerCase(Locale.ROOT);
        if (lower.contains("github.")) {
            return "GitHub";
        }
        if (lower.contains("linkedin.")) {
            return "LinkedIn";
        }
        if (lower.contains("gitlab.")) {
            return "GitLab";
        }
        if (lower.contains("kaggle.")) {
            return "Kaggle";
        }
        if (lower.contains("behance.") || lower.contains("dribbble.")) {
            return "Portfolio";
        }
        return "Website";
    }
}
