package com.jobradar.agent.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks a drafted application email against the user's profile, sentence by sentence. The model drafts
 * each sentence with the profile facts it rests on; this check does not trust that claim. A sentence is
 * traceable only when the facts it cites exist, every number it states appears in those facts (or in
 * the posting, for "your 2027 internship"), and it shares real words with what it cites. Anything else
 * is marked for the user to verify before the draft goes anywhere. Courtesy sentences ("I would welcome
 * the chance to talk") need no source, but may not state numbers either.
 */
public final class EmailTraceability {

    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)?");
    private static final Pattern WORD = Pattern.compile("[\\p{L}][\\p{L}\\p{N}+#.-]{3,}");
    private static final Set<String> STOPWORDS = Set.of("with", "that", "this", "from", "have", "your", "were",
            "they", "their", "which", "would", "about", "into", "using", "used", "also", "than", "more", "most",
            "role", "team", "work", "worked", "working", "position", "company", "opportunity", "experience");

    private EmailTraceability() {}

    public enum Kind { CLAIM, COURTESY }

    /** A drafted sentence and the IDs of the profile facts the model says it rests on. */
    public record Sentence(String text, Kind kind, List<String> factIds) {
        public Sentence {
            Objects.requireNonNull(text, "text");
            kind = kind == null ? Kind.CLAIM : kind;
            factIds = factIds == null ? List.of() : List.copyOf(factIds);
        }
    }

    /** @param issue why the sentence needs checking, or null when it is traceable */
    public record Checked(String text, boolean traceable, List<String> factIds, String issue) {}

    /**
     * @param facts       profile facts by ID (bullet IDs, education and header entries)
     * @param postingText title, company and description of the posting, which may supply numbers
     */
    public static List<Checked> check(List<Sentence> sentences, Map<String, String> facts, String postingText) {
        Set<String> postingNumbers = numbers(postingText);
        List<Checked> checked = new ArrayList<>();
        for (Sentence s : sentences) {
            checked.add(checkOne(s, facts, postingNumbers));
        }
        return checked;
    }

    private static Checked checkOne(Sentence s, Map<String, String> facts, Set<String> postingNumbers) {
        Set<String> stated = numbers(s.text());
        if (s.kind() == Kind.COURTESY) {
            Set<String> unexplained = new HashSet<>(stated);
            unexplained.removeAll(postingNumbers);
            return unexplained.isEmpty()
                    ? new Checked(s.text(), true, List.of(), null)
                    : new Checked(s.text(), false, List.of(), "states " + String.join(", ", sorted(unexplained))
                            + " without a source in your profile");
        }
        List<String> known = s.factIds().stream().filter(facts::containsKey).distinct().toList();
        if (known.isEmpty()) {
            return new Checked(s.text(), false, List.of(), s.factIds().isEmpty()
                    ? "makes a claim without citing your profile"
                    : "cites facts that are not in your profile");
        }
        String cited = String.join(" \n ", known.stream().map(facts::get).toList());
        Set<String> unexplained = new HashSet<>(stated);
        unexplained.removeAll(numbers(cited));
        unexplained.removeAll(postingNumbers);
        if (!unexplained.isEmpty()) {
            return new Checked(s.text(), false, known, "states " + String.join(", ", sorted(unexplained))
                    + ", which the cited profile facts do not contain");
        }
        if (!sharesWords(s.text(), cited)) {
            return new Checked(s.text(), false, known, "does not match what the cited profile facts say");
        }
        return new Checked(s.text(), true, known, null);
    }

    static Set<String> numbers(String text) {
        Set<String> found = new HashSet<>();
        if (text == null) {
            return found;
        }
        Matcher m = NUMBER.matcher(text);
        while (m.find()) {
            found.add(m.group().replace(",", ""));
        }
        return found;
    }

    private static boolean sharesWords(String sentence, String cited) {
        Set<String> citedWords = words(cited);
        return words(sentence).stream().anyMatch(citedWords::contains);
    }

    private static Set<String> words(String text) {
        Set<String> words = new HashSet<>();
        Matcher m = WORD.matcher(text);
        while (m.find()) {
            String w = m.group().toLowerCase(Locale.ROOT).replaceAll("[.-]+$", "");
            if (!STOPWORDS.contains(w)) {
                words.add(w);
            }
        }
        return words;
    }

    private static List<String> sorted(Set<String> values) {
        return values.stream().sorted().toList();
    }
}
