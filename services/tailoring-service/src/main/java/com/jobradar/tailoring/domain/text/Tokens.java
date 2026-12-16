package com.jobradar.tailoring.domain.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The tokenizer behind the ATS keywords and the fallback selector (ported from v1's {@code AtsScorer}).
 * Tokens are lower case; stopwords, single characters (except "c") and pure numbers are dropped, and
 * the characters of names like C++, C#, .NET and Node.js are kept.
 */
public final class Tokens {

    /** Letters and digits, keeping the characters of names like C++, C#, .NET and Node.js. */
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N}+#.]*");

    /** Only spaces or a hyphen between two words keep them in one phrase ("event-driven systems"). */
    private static final Pattern PHRASE_GAP = Pattern.compile("[\\s\\-]*");

    static final Set<String> STOPWORDS = Set.of(
            "a", "an", "and", "are", "as", "at", "be", "by", "for", "from", "has", "have", "in", "is", "it",
            "of", "on", "or", "our", "that", "the", "their", "this", "to", "we", "will", "with", "you", "your",
            "who", "what", "can", "all", "about", "into", "more", "such", "they", "them", "us", "not", "but",
            "if", "its", "other", "work", "working", "team", "teams", "role", "job", "experience", "years",
            "year", "strong", "good", "ability", "skills", "knowledge", "including", "etc", "must", "plus",
            "join", "looking", "company", "candidate", "candidates", "responsibilities", "requirements",
            "required", "preferred", "using", "use", "new", "well", "across", "within", "also", "was",
            // Generic filler that said nothing about skills in real postings (v1's list).
            "only", "based", "bonus", "borrow", "status", "ensure", "help", "make", "need", "want", "like",
            "get", "just", "any", "etc.", "per", "one", "may", "should", "would", "could", "being", "than",
            "then", "when", "where", "which", "while", "both", "each", "every", "many", "most", "some",
            "very", "high", "great", "love", "day", "time", "part", "full", "free", "open", "real", "best",
            "ideal", "opportunity", "opportunities", "environment", "responsible", "ownership", "impact",
            // Added in v2 after reading more postings.
            "do", "does", "how", "why", "there", "here", "these", "those", "own", "out", "up", "over",
            "nice", "offer", "offers", "benefits", "apply", "please", "hiring", "position", "able", "familiar",
            "familiarity", "understanding", "solid", "excellent", "proven", "hands", "mindset", "passion",
            "passionate", "motivated", "degree", "field", "related", "relevant", "minimum", "least");

    private Tokens() {}

    /** Lower-case tokens without stopwords, single characters or pure numbers. */
    public static List<String> of(String text) {
        List<String> tokens = new ArrayList<>();
        for (List<String> run : runs(text)) {
            tokens.addAll(run);
        }
        return tokens;
    }

    /**
     * Tokens grouped into runs of adjacent words: a stopword, a number or punctuation other than a
     * hyphen ends a run. "Design REST APIs, tune PostgreSQL queries" gives
     * {@code [[design, rest, apis], [tune, postgresql, queries]]}. Runs are where noun phrases live.
     */
    public static List<List<String>> runs(String text) {
        List<List<String>> runs = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return runs;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        Matcher matcher = TOKEN.matcher(lower);
        List<String> run = new ArrayList<>();
        int last = 0;
        boolean previousEndedSentence = false;
        while (matcher.find()) {
            String gap = lower.substring(last, matcher.start());
            if (previousEndedSentence || !PHRASE_GAP.matcher(gap).matches()) {
                run = flush(runs, run);
            }
            last = matcher.end();
            String raw = matcher.group();
            // A trailing dot is sentence punctuation, not part of a name like "node.js".
            String token = raw.replaceAll("\\.+$", "");
            previousEndedSentence = raw.endsWith(".");
            if (keep(token)) {
                run.add(token);
            } else {
                run = flush(runs, run);
            }
        }
        flush(runs, run);
        return runs;
    }

    public static boolean isStopword(String token) {
        return STOPWORDS.contains(token);
    }

    private static boolean keep(String token) {
        boolean longEnough = token.length() > 1 || token.equals("c");
        return longEnough && !STOPWORDS.contains(token) && !token.matches("[\\d.]+");
    }

    private static List<String> flush(List<List<String>> runs, List<String> run) {
        if (!run.isEmpty()) {
            runs.add(List.copyOf(run));
        }
        return new ArrayList<>();
    }
}
