package com.jobradar.ingestion.domain;

import com.jobradar.contracts.events.RemotePolicy;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Canonical forms: company names, the content hash used for cross-source dedupe, apply URLs, and
 * the remote policy, level and job type read from free text.
 */
public final class PostingNormalizer {

    /** Legal-form words that differ between sources for the same employer ("Instabug" vs "Instabug Inc."). */
    private static final Pattern LEGAL_SUFFIX = Pattern.compile(
            "\\b(inc|incorporated|llc|l l c|ltd|limited|co|corp|corporation|company|gmbh|plc|sae|s a e|bv|ag|sa|fz llc|fze)$");

    private static final Pattern INTERN = Pattern.compile(
            "(?iu)\\b(intern|internship|trainee|summer training)\\b|متدرب|تدريب صيفي");
    private static final Pattern JUNIOR = Pattern.compile(
            "(?iu)\\b(junior|jr\\.?|entry[- ]level|graduate|fresh(er)?|new grad)\\b|حديث التخرج|حديثي التخرج");
    private static final Pattern SENIOR = Pattern.compile("(?iu)\\b(senior|sr\\.?)\\b");
    private static final Pattern LEAD = Pattern.compile(
            "(?iu)\\b(lead|principal|staff|head of|manager|director|architect|vp|chief)\\b");
    /** Words of rank that say nothing about rank here: a "Staff Accountant" is a beginner, "Head Office" is a place. */
    private static final Pattern NO_RANK = Pattern.compile(
            "(?iu)\\bstaff (accountant|auditor|nurse)|\\blead[- ]?gen\\w*|\\bleads? (qualification|research)|\\boffice of the \\w+");
    /** "intern" as a word: an "Internal Auditor" or an "International Sales Manager" is no intern. */
    private static final Pattern INTERNSHIP_TYPE = Pattern.compile("\\bintern(s|e|ship|ships)?\\b|trainee|praktik");
    private static final Pattern MID = Pattern.compile("(?iu)\\b(mid[- ]level|mid[- ]senior|intermediate)\\b|\\b(ii|2)$");

    private static final Pattern REMOTE = Pattern.compile("(?iu)\\b(remote|work from home|home[- ]based|wfh|telecommute|anywhere)\\b|عن بعد|عن بُعد");
    private static final Pattern HYBRID = Pattern.compile("(?iu)\\bhybrid\\b|هجين");
    private static final Pattern ONSITE = Pattern.compile("(?iu)\\b(on[- ]?site|in[- ]office)\\b");

    /**
     * Query parameters that only say where a click came from. Two links to the same job differ only in
     * these when LinkedIn, an alert email and the company's own board all point at one Greenhouse page.
     */
    private static final java.util.Set<String> TRACKING_PARAMS = java.util.Set.of(
            "gh_src", "lever-source", "lever-origin", "trk", "trkinfo", "trackingid", "refid", "fbclid", "gclid",
            "li_fat_id", "mc_cid", "mc_eid", "_hsenc", "_hsmi", "mkt_tok", "src_campaign");

    /** Parts of a location that never tell two cities apart: countries, regions, work modes, filler. */
    private static final Pattern LOCATION_NOISE = Pattern.compile(
            "\\b(arab republic of egypt|egypt|united arab emirates|uae|saudi arabia|ksa|qatar|germany|deutschland"
                    + "|governorate|gouvernorat|greater|metropolitan area|metro area|area|region|city|hybrid|remote"
                    + "|on site|onsite|in office|full time|part time)\\b|مصر|محافظة|جمهورية مصر العربية");

    /** Arabic and short spellings of the cities most postings name, mapped to one form. */
    private static final java.util.Map<String, String> CITY_ALIASES = java.util.Map.ofEntries(
            java.util.Map.entry("القاهرة", "cairo"), java.util.Map.entry("الجيزة", "giza"),
            java.util.Map.entry("الإسكندرية", "alexandria"), java.util.Map.entry("الاسكندرية", "alexandria"),
            java.util.Map.entry("alex", "alexandria"), java.util.Map.entry("al qahirah", "cairo"),
            java.util.Map.entry("el giza", "giza"), java.util.Map.entry("al jizah", "giza"),
            java.util.Map.entry("6 october", "6th of october"), java.util.Map.entry("6th october", "6th of october"),
            java.util.Map.entry("october", "6th of october"), java.util.Map.entry("dubai uae", "dubai"),
            java.util.Map.entry("دبي", "dubai"), java.util.Map.entry("الرياض", "riyadh"));

    private PostingNormalizer() {}

    /**
     * Lower case, Unicode-normalised, with every run of characters that is not a letter or digit
     * collapsed to one space. Letters of any script are kept, so Arabic titles survive.
     */
    public static String canonicalText(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .strip();
    }

    /** {@code company.normalized_name}: canonical text without legal-form suffixes; empty for no name. */
    public static String companyKey(String companyName) {
        String key = canonicalText(companyName);
        String previous;
        do {
            previous = key;
            key = LEGAL_SUFFIX.matcher(key).replaceAll("").strip();
        } while (!key.equals(previous) && !key.isEmpty());
        return key.isEmpty() ? canonicalText(companyName) : key;
    }

    /**
     * SHA-256 of company, title and location in canonical form, so the same job from two sources
     * hashes identically despite differences in case, punctuation, spacing, legal suffix or how much
     * of the location each source spells out ("Cairo" and "Cairo, Cairo Governorate, Egypt").
     */
    public static String contentHash(String company, String title, String location) {
        String canonical = companyKey(company) + "|" + canonicalText(title) + "|" + locationKey(location);
        return sha256(canonical);
    }

    /**
     * The city a location names, in one spelling: the first part of the location that is not a
     * country, region or work mode, with Arabic and short spellings mapped ("القاهرة" and "Cairo,
     * Egypt" are both {@code cairo}). A location that names only a country or a work mode keeps
     * that ("Egypt", "Remote"), so it never matches a city.
     */
    public static String locationKey(String location) {
        if (location == null || location.isBlank()) {
            return "";
        }
        for (String part : location.split("[,،;|/()\\[\\]·•]| - ")) {
            String city = LOCATION_NOISE.matcher(canonicalText(part)).replaceAll(" ").replaceAll("\\s+", " ").strip();
            if (!city.isEmpty()) {
                return CITY_ALIASES.getOrDefault(city, city);
            }
        }
        return canonicalText(location);
    }

    public static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", e);
        }
    }

    /**
     * Canonical apply URL: no fragment, no {@code utm_*} tracking parameters, no trailing slash,
     * lower-case scheme and host. Blank becomes null; a value that is not an http(s) URL is returned
     * trimmed (an e-mail address is lower-cased).
     */
    public static String applyUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.strip();
        if (!isHttpUrl(trimmed)) {
            return trimmed.toLowerCase(Locale.ROOT);
        }
        try {
            URI uri = new URI(trimmed);
            String query = uri.getRawQuery() == null
                    ? null
                    : Arrays.stream(uri.getRawQuery().split("&"))
                            .filter(param -> !isTrackingParam(param))
                            .collect(Collectors.joining("&"));
            String path = uri.getRawPath() == null ? "" : uri.getRawPath().replaceAll("/+$", "");
            StringBuilder out = new StringBuilder()
                    .append(uri.getScheme().toLowerCase(Locale.ROOT))
                    .append("://")
                    .append(uri.getRawAuthority().toLowerCase(Locale.ROOT))
                    .append(path);
            if (query != null && !query.isEmpty()) {
                out.append('?').append(query);
            }
            return out.toString();
        } catch (URISyntaxException | NullPointerException e) {
            // Not parseable: keep it as given, so the posting is still stored.
            return trimmed;
        }
    }

    private static boolean isTrackingParam(String param) {
        String name = param.split("=", 2)[0].toLowerCase(Locale.ROOT);
        return name.isEmpty() || name.startsWith("utm_") || TRACKING_PARAMS.contains(name);
    }

    /** Only URLs identify one job; an HR mailbox is shared by many postings. */
    public static boolean isHttpUrl(String value) {
        if (value == null) {
            return false;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    /** The source's own statement wins; otherwise the title and location are read, then UNKNOWN. */
    public static RemotePolicy remotePolicy(RemotePolicy stated, String title, String location) {
        if (stated != null && stated != RemotePolicy.UNKNOWN) {
            return stated;
        }
        String text = (title == null ? "" : title) + " " + (location == null ? "" : location);
        if (HYBRID.matcher(text).find()) {
            return RemotePolicy.HYBRID;
        }
        if (REMOTE.matcher(text).find()) {
            return RemotePolicy.REMOTE;
        }
        if (ONSITE.matcher(text).find()) {
            return RemotePolicy.ONSITE;
        }
        return RemotePolicy.UNKNOWN;
    }

    /** Seniority from the title; internship wins over everything because it changes eligibility the most. */
    public static Level level(String title) {
        if (title == null || title.isBlank()) {
            return Level.UNKNOWN;
        }
        String text = title.strip();
        if (INTERN.matcher(text).find()) {
            return Level.INTERN;
        }
        if (JUNIOR.matcher(text).find()) {
            return Level.JUNIOR;
        }
        if (SENIOR.matcher(text).find()) {
            return Level.SENIOR;
        }
        if (LEAD.matcher(NO_RANK.matcher(text).replaceAll(" ")).find()) {
            return Level.LEAD;
        }
        if (MID.matcher(text).find()) {
            return Level.MID;
        }
        return Level.UNKNOWN;
    }

    /** Employment type from the source's hint, then the title. */
    public static JobType jobType(String hint, String title) {
        for (String text : new String[] {hint, title}) {
            if (text == null || text.isBlank()) {
                continue;
            }
            String lower = text.toLowerCase(Locale.ROOT);
            if (INTERNSHIP_TYPE.matcher(lower).find()) {
                return JobType.INTERNSHIP;
            }
            if (lower.matches(".*\\bpart[ _-]?time\\b.*") || lower.contains("werkstudent")) {
                return JobType.PART_TIME;
            }
            if (lower.matches(".*\\b(contract|contractor|freelance|temporary|temp)\\b.*")) {
                return JobType.CONTRACT;
            }
            if (lower.matches(".*\\bfull[ _-]?time\\b.*") || lower.equals("permanent")) {
                return JobType.FULL_TIME;
            }
        }
        return JobType.UNKNOWN;
    }
}
