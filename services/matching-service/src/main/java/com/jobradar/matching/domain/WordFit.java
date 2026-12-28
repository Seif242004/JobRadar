package com.jobradar.matching.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/**
 * Which lines of a CV are close to a posting, found with plain words and no AI model. It stands in for
 * the text similarity of users who have not agreed that a model may read their CV, on the same scale, so
 * everything after it (the fit, the ranker, the explanation) works the same.
 *
 * <p>What tells two jobs apart is named in both texts: tools, methods and subjects such as Java, SAP,
 * PLC or accounting. A CV writes most of them with a capital letter, so those count most; ordinary words
 * the texts share count a little; words any posting uses count nothing.
 */
public final class WordFit {

    /** A line of the CV, with the words looked for in a posting. */
    public record Line(UUID id, String text, Set<String> named, Set<String> plain) {

        public static Line of(UUID id, String text) {
            Set<String> named = new HashSet<>();
            Set<String> plain = new HashSet<>();
            int n = 0;
            for (MatchResult m : WORD.matcher(text).results().toList()) {
                String word = m.group();
                String key = key(word);
                if (key.length() < 2 && !word.equals("C") && !word.equals("R") || COMMON.contains(key)) {
                    n++;
                    continue;
                }
                // The first word of a sentence has its capital for another reason.
                boolean first = n++ == 0 || startsSentence(text, m.start());
                boolean marked = word.chars().skip(1).anyMatch(c -> Character.isUpperCase(c) || c == '+' || c == '#')
                        || word.length() > 1 && word.chars().anyMatch(Character::isDigit) && !word.matches("[\\d.,]+");
                if (marked || !first && Character.isUpperCase(word.charAt(0))) {
                    named.add(key);
                } else if (Character.isLetter(word.charAt(0))) {
                    plain.add(key);
                }
            }
            return new Line(id, text, Set.copyOf(named), Set.copyOf(plain));
        }
    }

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N}+#]*(?:[.][\\p{L}\\p{N}]+)*");
    private static final double FLOOR = 0.30;
    private static final double REACH = 0.42;

    /** Words that every CV and every posting has. */
    private static final Set<String> COMMON = Set.copyOf(List.of(("a an and the of to in on at for from with by as is are be been was "
            + "were will would can could should may must have has had do does did not no or but if then than that this these "
            + "those it its their our your you we they he she i my me us who what when where which while during after before "
            + "between within across over under into out up down about per via all any each every more most other some such own "
            + "same new use used using user users work worked working works team teams experience experiences skill skills "
            + "ability able strong good great excellent knowledge understanding role roles job jobs company companies client "
            + "clients customer customers people person join looking help support provide providing ensure including include "
            + "includes based well also build built building make made create created creating develop developed developing "
            + "development design designed manage managed managing management lead leading project projects product products "
            + "process processes system systems service services solution solutions business environment opportunity required "
            + "requirement requirements responsibilities qualifications preferred plus year years month months day days week "
            + "weeks time full part high level degree bachelor university faculty school student students graduate graduates "
            + "intern internship trainee training program course courses egypt cairo giza alexandria remote hybrid onsite "
            + "english arabic native fluent language languages tools tool different several various small large first best "
            + "engineer engineering software computer science technology technical event events operation operations "
            + "daily weekly monthly report reports meeting meetings plan plans planning data information office department "
            + "jan feb mar apr may jun jul aug sep oct nov dec january february march april june july august september "
            + "october november december present current expected through both many much etc eg ie").split(" ")));

    private WordFit() {}

    /** The lines nearest to the posting, best first; empty when no line shares anything with it. */
    public static List<NearBullet> nearest(PostingSnapshot posting, List<Line> lines, int limit) {
        if (lines.isEmpty()) {
            return List.of();
        }
        Set<String> title = words(posting.title());
        Set<String> text = words(posting.description());
        record Shared(Line line, double weight) {}
        List<Shared> shared = new ArrayList<>();
        for (Line line : lines) {
            double named = weigh(line.named(), title, text, 2, 1);
            // Shared ordinary words hint at the same kind of work, but many of them prove no more than a few.
            double plain = Math.min(1.5, weigh(line.plain(), title, text, 1, 0.25));
            if (named + plain > 0) {
                shared.add(new Shared(line, named + plain));
            }
        }
        shared.sort(Comparator.comparingDouble(Shared::weight).reversed());
        // One line in common can be chance; three make the whole scale available.
        double sure = Math.min(1, 0.4 + 0.2 * shared.size());
        return shared.stream().limit(limit).map(s -> new NearBullet(s.line().id(), s.line().text(),
                FLOOR + REACH * sure * (1 - Math.exp(-s.weight() / 1.6)))).toList();
    }

    private static double weigh(Set<String> words, Set<String> title, Set<String> text, double inTitle, double inText) {
        double sum = 0;
        for (String word : words) {
            sum += title.contains(word) ? inTitle : text.contains(word) ? inText : 0;
        }
        return sum;
    }

    private static Set<String> words(String text) {
        Set<String> words = new HashSet<>();
        if (text != null) {
            WORD.matcher(text).results().forEach(m -> words.add(key(m.group())));
        }
        words.removeAll(COMMON);
        return words;
    }

    /** One form for a word and its plural, so "invoices" meets "invoice"; names such as "AWS" stay whole. */
    private static String key(String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        return lower.length() > 4 && lower.endsWith("s") && !lower.endsWith("ss") && !lower.endsWith("us")
                && !lower.endsWith("is") ? lower.substring(0, lower.length() - 1) : lower;
    }

    private static boolean startsSentence(String text, int at) {
        for (int i = at - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c)) {
                return c == '.' || c == '!' || c == '?';
            }
        }
        return true;
    }
}
