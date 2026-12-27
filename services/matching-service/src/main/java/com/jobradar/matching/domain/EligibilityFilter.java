package com.jobradar.matching.domain;

import static com.jobradar.matching.domain.Words.containsWord;
import static com.jobradar.matching.domain.Words.lower;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hard filters, ported from v1: trust, deadline, age, Egypt or remote-from-Egypt, level, excluded words,
 * the user's fields, job type. They are deterministic keyword rules on purpose: cheap, explainable, and run before any
 * embedding, ranker or LLM call. Whether the role itself suits the user is the fit score's job.
 *
 * <p>v2 adds the structured fields ingestion now provides (remote policy, level, job type, trust); the
 * title rules still run because sources often leave those fields empty or get them wrong.
 */
public final class EligibilityFilter {

    /** Below this trust score a posting is probably a scam or spam (ingestion's trust model). */
    public static final double MIN_TRUST = 0.4;

    /** Egypt and its main employment hubs, in English and Arabic. */
    private static final Pattern EGYPT = Pattern.compile(
            "egypt|cairo|giza|alexandria|maadi|heliopolis|nasr city|zamalek|sheikh zayed|sheikh zaid|shaikh zayed|smart village"
                    + "|6th of october|october city|new capital|mansoura|مصر|القاهرة|الجيزة|الإسكندرية|الاسكندرية");

    private static final Pattern REMOTE = Pattern.compile("remote|work from home|wfh|anywhere|worldwide|عن بعد|عن بُعد");

    /** Regions a remote role may name that still include Egypt. */
    private static final Pattern REMOTE_INCLUDES_EGYPT =
            Pattern.compile("worldwide|anywhere|global|emea|mena|middle east|africa");

    private static final Pattern SENIOR = Pattern.compile(
            "\\b(senior|sr|staff|principal|lead|manager|head|director|architect|vp|chief)\\b|\\bsr\\.");

    private static final Pattern INTERNSHIP = Pattern.compile("\\bintern(ship)?\\b|trainee|تدريب|متدرب");

    /** Graduate programmes and junior roles: a full-time job aimed at new graduates. */
    private static final Pattern GRADUATE = Pattern.compile("\\bgrad(uate)?s?\\b|\\bjunior\\b|\\bjr\\b|entry[- ]level|\\bprogram(me)?\\b");

    private static final Pattern WORKING_STUDENT =
            Pattern.compile("working student|werkstudent|student job|part[- ]time student");

    /** Mid-level markers that an entry-level profile should not see: "Engineer II", "Mid-level", "experienced". */
    private static final Pattern MID_LEVEL =
            Pattern.compile("\\b(ii|iii|iv|mid[- ]?level|mid[- ]?senior|experienced|intermediate)\\b");

    /** "3+ years", "5 years of experience", "minimum 4 yrs". The first number is the lower bound asked for. */
    private static final Pattern YEARS = Pattern.compile(
            "(\\d{1,2})\\s*(?:\\+|plus)?\\s*(?:-\\s*\\d{1,2}\\s*)?(?:years?|yrs?)\\b");

    /** Early-career wording in a title: internships, graduate and trainee programmes, junior roles, students. */
    private static final Pattern EARLY_CAREER_TITLE = Pattern.compile(
            "\\bintern(ship)?s?\\b|trainee|apprentice|\\bgrad(uate)?s?\\b|\\bjunior\\b|\\bjr\\b|entry[- ]level"
                    + "|\\bfresh(er)?s?\\b|\\bstudents?\\b|working student|werkstudent|early career|new grad"
                    + "|\\b(graduate|internship|trainee|rotational|talent|development|vois|summer|winter|campus) program(me)?\\b"
                    + "|\\bprogram(me)?\\b.*\\b(graduate|intern|student)|تدريب|متدرب|حديث[يي] التخرج");

    /** The same, as it appears in a description: only phrases that describe who the role is for. */
    private static final Pattern EARLY_CAREER_TEXT = Pattern.compile(
            "fresh(er)?s? graduates?|recent graduates?|new graduates?|graduate (program|role|position|scheme)"
                    + "|entry[- ]level|\\bjunior\\b|\\binterns?\\b|internship|trainee|working student|werkstudent"
                    + "|final[- ]year student|\\b0\\s*(?:-|to)\\s*[12]\\s*years?|no (prior )?experience (is )?(required|needed)"
                    + "|currently (studying|enrolled)|حديث[يي] التخرج");

    /** Roles outside software and tech that the generic title words ("developer", "engineer") let through. */
    private static final Pattern NON_TECH_TITLE = Pattern.compile(
            "\\b(sales|marketing|accountant|accounting|pharmac\\w*|recruit\\w*|talent acquisition|hr|human resources"
                    + "|legal|lawyer|finance|financial|customer (service|support)|receptionist|driver|teacher|nurse"
                    + "|procurement|supply chain|warehouse|operations manager|business development"
                    // Office, admin and service roles that slipped through when a profile names no target role.
                    + "|administrative|administration|admin assistant|office (assistant|manager|administrator)"
                    + "|executive assistant|personal assistant|virtual assistant|teaching assistant|secretary"
                    + "|bookkeep\\w*|book keeper|data entry|cashier|call cent(er|re)|telesales|tele-sales"
                    + "|copywriter|content writer|translator|interpreter|chef|cook|waiter|barista|housekeep\\w*"
                    + "|security guard|real estate|insurance|bank teller|merchandis\\w*|retail|store keeper"
                    + "|storekeeper|logistics|civil engineer|mechanical engineer|site engineer|quantity surveyor"
                    + "|interior design\\w*|fashion|beauty|tutor"
                    // Business-side roles: account, client and partner work, PR and money admin.
                    + "|account manage\\w*|account executive|key account|customer success|client (relations|services)"
                    + "|relationship manager|public relations|partnerships?|community manager|social media"
                    + "|brand (manager|ambassador)|payroll|tax|treasury|audit\\w*)\\b");

    /** Words that make a title tech even next to a non-tech word ("Marketing & Mobile Flutter Development"). */
    private static final Pattern STRONG_TECH_TITLE = Pattern.compile(
            "\\b(software|flutter|mobile|android|ios|backend|back-end|frontend|front-end|full[- ]?stack|python|java|react"
                    + "|data|ai|ml|machine learning|devops|cloud|qa|embedded|game|unity|unreal|web)\\b");

    /** Non-tech roles whose titles carry a tech word anyway ("Data Entry Clerk"): never a tech role. */
    private static final Pattern NEVER_TECH_TITLE = Pattern.compile(
            "\\b(data entry|call cent(er|re)|telesales|cashier|secretary|bookkeep\\w*|receptionist)\\b");

    /** Below this many characters a description is a snippet that cannot show the level a role is for. */
    static final int THIN_DESCRIPTION = 600;

    /** An excluded word written {@code company:Acme} hides every job of that company instead. */
    public static final String HIDDEN_COMPANY = "company:";

    /** Level spellings mapped onto the four steps the filter compares. */
    private static final Map<String, String> LEVEL_ALIASES = Map.ofEntries(
            Map.entry("INTERN", "INTERN"), Map.entry("INTERNSHIP", "INTERN"), Map.entry("STUDENT", "INTERN"),
            Map.entry("TRAINEE", "INTERN"), Map.entry("JUNIOR", "JUNIOR"), Map.entry("ENTRY", "JUNIOR"),
            Map.entry("GRADUATE", "JUNIOR"), Map.entry("FRESH_GRAD", "JUNIOR"), Map.entry("MID", "MID"),
            Map.entry("MIDDLE", "MID"), Map.entry("SENIOR", "SENIOR"), Map.entry("LEAD", "LEAD"),
            Map.entry("STAFF", "LEAD"), Map.entry("PRINCIPAL", "LEAD"), Map.entry("MANAGER", "LEAD"),
            Map.entry("DIRECTOR", "LEAD"), Map.entry("EXECUTIVE", "LEAD"));

    /** Bump when a rule changes, so matches already on users' lists are checked again (EligibilityRecheck). */
    public static final int VERSION = 2;

    private EligibilityFilter() {}

    /**
     * Whether the posting is rejected by what its outline says (title, place, level, dates, trust), so its
     * description need not be read at all. The rules that read the description can only reject more, except
     * that a posting without a location is placed by its text: that one is never ruled out here.
     *
     * @param outline the posting with a null description
     */
    public static boolean ruledOut(PostingSnapshot outline, MatchingPreferences user, Instant now) {
        return outline.location() != null && !outline.location().isBlank() && !check(outline, user, now).eligible();
    }

    public static Eligibility check(PostingSnapshot posting, MatchingPreferences user, Instant now) {
        // 0. Trust: likely scams never reach a user, whatever else they match. Ingestion's verdict decides
        //    (it marks pay-to-apply low trust whatever the score); the score threshold is only the fallback
        //    for a posting stored before the verdict was kept.
        if (posting.lowTrust() || (posting.trustScore() != null && posting.trustScore() < MIN_TRUST)) {
            return Eligibility.rejected(lowTrustReason(posting));
        }

        // 1. Deadline not passed.
        if (posting.deadline() != null && posting.deadline().isBefore(now)) {
            return Eligibility.rejected("Deadline has passed");
        }

        // 1a. Not older than the user's age limit; the posting's own date when the source gives one.
        Instant dated = posting.postedAt() != null ? posting.postedAt() : posting.firstSeenAt();
        if (dated != null && dated.isBefore(now.minus(Duration.ofDays(user.maxPostingAgeDays())))) {
            return Eligibility.rejected("Older than " + user.maxPostingAgeDays() + " days");
        }

        // 2. Egypt, or remote and open to Egypt.
        String location = lower(posting.location());
        String remotePolicy = lower(posting.remotePolicy());
        // A posting with no location (a pasted post, or an alert whose footer text was dropped) is placed by its text.
        String placed = location.isBlank() ? lower(posting.title()) + " " + lower(posting.description()) : location;
        boolean inEgypt = EGYPT.matcher(placed).find() || matchesAny(placed, user.cities());
        boolean remote = REMOTE.matcher(remotePolicy).find() || REMOTE.matcher(location).find()
                || (location.isBlank() && REMOTE.matcher(placed).find());
        String where;
        if (inEgypt) {
            // v2: the user may want only some work arrangements ("remote or hybrid, never onsite").
            if (!user.acceptsPolicy(posting.remotePolicy())) {
                return Eligibility.rejected(capitalize(remotePolicy) + " role, and the profile excludes " + remotePolicy);
            }
            where = "In Egypt";
        } else if (remote) {
            if (!user.acceptsRemote()) {
                return Eligibility.rejected("Remote role, and the profile excludes remote");
            }
            // A remote role that names no place, or a region containing Egypt, is open to Egypt.
            String place = REMOTE.matcher(location).replaceAll("").replaceAll("[^\\p{L}]+", " ").strip();
            if (!place.isEmpty() && !REMOTE_INCLUDES_EGYPT.matcher(location).find()) {
                return Eligibility.rejected("Remote, but restricted to " + posting.location());
            }
            where = "Remote, open to Egypt";
        } else {
            return Eligibility.rejected("Outside Egypt and not remote");
        }

        // 3. Level. v2: ingestion's structured level, when it has one, must be one the user asked for.
        String level = canonicalLevel(posting.level());
        if (level != null && !user.levels().isEmpty()
                && user.levels().stream().map(EligibilityFilter::canonicalLevel).noneMatch(level::equals)) {
            return Eligibility.rejected("Level " + level + " is not in the profile");
        }

        // 3. An entry-level user is not shown senior, mid-level or experience-heavy roles.
        String title = lower(posting.title());
        if (user.entryLevelOnly()) {
            if (SENIOR.matcher(title).find()) {
                return Eligibility.rejected("Senior role for an entry-level profile");
            }
            if (MID_LEVEL.matcher(title).find()) {
                return Eligibility.rejected("Mid-level role for an entry-level profile");
            }
            int years = yearsAsked(posting.description());
            if (years > user.maxYearsExperience() && !INTERNSHIP.matcher(title).find()) {
                return Eligibility.rejected("Asks for " + years + "+ years of experience");
            }
        }

        // 3a. An entry-level profile needs a sign that the role is for early-career people: an
        //     internship, graduate or junior wording in the title, or a phrase in the description.
        //     Without one, plain "Software Engineer" postings are mid-level roles in disguise.
        //     A snippet-length description cannot show the level, so such a posting is kept and
        //     marked; posting.updated brings the full text later and the posting is judged again.
        String description = lower(posting.description());
        boolean levelUnknown = false;
        if (user.entryLevelOnly() && level == null && !EARLY_CAREER_TITLE.matcher(title).find()
                && !EARLY_CAREER_TEXT.matcher(description).find()) {
            if (description.length() >= THIN_DESCRIPTION) {
                return Eligibility.rejected("No internship, graduate or junior signal in the posting");
            }
            levelUnknown = true;
        }

        // 3b. Roles the user excluded, and roles that match none of the titles the user wants.
        String excluded = excluded(posting, user);
        if (excluded != null) {
            return Eligibility.rejected(excluded);
        }
        if (!user.titleKeywords().isEmpty()
                && user.titleKeywords().stream().noneMatch(word -> containsWord(title, word))) {
            return Eligibility.rejected("Title matches none of your target roles");
        }

        // 3c. The role must be in a field the user looks in.
        Set<CareerField> wantedFields = user.careerFields();
        boolean inField = (wantedFields.contains(CareerField.TECH) && isTech(title))
                || (!wantedFields.equals(Set.of(CareerField.TECH)) && CareerField.suits(title, wantedFields));
        if (!inField) {
            return Eligibility.rejected(wantedFields.equals(Set.of(CareerField.TECH)) ? "Not a software or tech role"
                    : "Not in the fields you chose");
        }

        // 4. Job type must be one the user wants.
        String jobType = jobType(title, posting.jobType());
        // A graduate or junior role is a full-time job, so either wish covers it.
        boolean wanted = user.jobTypes().isEmpty() || user.jobTypes().stream().map(EligibilityFilter::label)
                .anyMatch(type -> type.equals(jobType) || (jobType.equals("graduate") && type.equals("full-time")));
        if (!wanted) {
            return Eligibility.rejected("Job type " + jobType + " is not in the profile");
        }

        return Eligibility.accepted(where + ", " + jobType + (levelUnknown ? " (level not stated)" : ""));
    }

    /**
     * Whether a title is a tech role: it names no other profession, or names one beside a clearly technical word.
     * A title that names nothing at all is kept.
     */
    private static boolean isTech(String title) {
        if (NEVER_TECH_TITLE.matcher(title).find()) {
            return false;
        }
        if (STRONG_TECH_TITLE.matcher(title).find()) {
            return true;
        }
        Set<CareerField> fields = CareerField.of(title);
        return !NON_TECH_TITLE.matcher(title).find() && (fields.isEmpty() || fields.contains(CareerField.TECH));
    }

    /**
     * Job type is read from the title first; descriptions mention "intern" in unrelated ways. When the
     * title says nothing, ingestion's structured job type is used, and full-time is the default.
     */
    static String jobType(String lowerTitle, String postingJobType) {
        if (WORKING_STUDENT.matcher(lowerTitle).find()) {
            return "working-student";
        }
        if (INTERNSHIP.matcher(lowerTitle).find()) {
            return "internship";
        }
        if (GRADUATE.matcher(lowerTitle).find()) {
            return "graduate";
        }
        String structured = label(postingJobType);
        return structured.isEmpty() || structured.equals("unknown") ? "full-time" : structured;
    }

    /**
     * Smallest years-of-experience figure the description asks for, 0 when it names none. The
     * minimum of all matches is used so "3+ years Java, 1 year Spring" counts as 1, which keeps the
     * filter from rejecting a posting on a single demanding line.
     */
    static int yearsAsked(String description) {
        if (description == null || description.isBlank()) {
            return 0;
        }
        String text = description.toLowerCase(Locale.ROOT);
        Matcher matcher = YEARS.matcher(text);
        int min = Integer.MAX_VALUE;
        while (matcher.find()) {
            // Only figures that talk about experience count; "10 years in business" is company copy.
            // A "+" ("3+ years") or the word "experience" within 40 characters either side qualifies.
            int from = Math.max(0, matcher.start() - 40);
            int to = Math.min(text.length(), matcher.end() + 40);
            if (matcher.group().contains("+") || text.substring(from, to).contains("experience")) {
                min = Math.min(min, Integer.parseInt(matcher.group(1)));
            }
        }
        return min == Integer.MAX_VALUE ? 0 : min;
    }

    /** INTERN, JUNIOR, MID, SENIOR or LEAD; null for an unknown or missing level. */
    static String canonicalLevel(String level) {
        if (level == null || level.isBlank()) {
            return null;
        }
        return LEVEL_ALIASES.get(level.strip().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_'));
    }

    /** FULL_TIME becomes "full-time", the spelling of v1's reasons. */
    private static String label(String type) {
        return lower(type).strip().replace('_', '-').replace(' ', '-');
    }

    /** Why the user's excluded words and hidden companies turn the posting down; null when they do not. */
    public static String excluded(PostingSnapshot posting, MatchingPreferences user) {
        String title = lower(posting.title());
        for (String word : user.excludeKeywords()) {
            if (word.regionMatches(true, 0, HIDDEN_COMPANY, 0, HIDDEN_COMPANY.length())) {
                if (companyKey(word.substring(HIDDEN_COMPANY.length())).equals(companyKey(posting.companyName()))) {
                    return "You hid jobs from " + posting.companyName();
                }
            } else if (containsWord(title, word)) {
                return "Title has excluded word \"" + word + "\"";
            }
        }
        return null;
    }

    private static String companyKey(String name) {
        return lower(name).strip().replaceAll("\\s+", " ");
    }

    private static boolean matchesAny(String lowerText, List<String> needles) {
        return needles.stream()
                .map(Words::lower)
                .anyMatch(needle -> !needle.isBlank() && lowerText.contains(needle));
    }

    private static String capitalize(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    /** "Low trust (0.40): PAY_TO_APPLY": the flags are the reason, as ingestion found them. */
    static String lowTrustReason(PostingSnapshot posting) {
        String score = posting.trustScore() == null ? "" : String.format(Locale.ROOT, " (%.2f)", posting.trustScore());
        return posting.trustFlags().isEmpty() ? "Low trust score" + score
                : "Low trust" + score + ": " + String.join(", ", posting.trustFlags());
    }
}
