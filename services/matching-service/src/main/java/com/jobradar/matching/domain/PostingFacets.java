package com.jobradar.matching.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a job seeker filters on, read once from a posting when it is indexed and stored beside it in
 * {@code posting_embedding}: the kind of job, the seniority, the field, whether students may apply,
 * a published salary and the country.
 *
 * <p>Every value comes from the posting's own title, text, location and structured fields; nothing
 * is guessed from outside it. When the posting gives no sign, the value is {@code UNKNOWN} (or null
 * for salary and country), and filters treat it as "not stated" rather than as a no.
 *
 * @param kind        FULL_TIME, PART_TIME, INTERNSHIP, WORKING_STUDENT, GRADUATE_PROGRAM, CONTRACT
 * @param seniority   STUDENT, ENTRY, JUNIOR, MID, SENIOR, LEAD or UNKNOWN
 * @param field       SOFTWARE, DATA_AI, INFRA, SECURITY, QA, DESIGN, PRODUCT, FINANCE, MECHATRONICS, BUSINESS or OTHER
 * @param forStudents the posting is open to people still studying (internships, working-student
 *                    roles, or text such as "final-year students" and "currently enrolled")
 * @param salary      the pay as the posting writes it, for example "EGP 15,000 - 20,000 per month"
 * @param country     the country the location names, for example "Egypt"; null when it names none
 */
public record PostingFacets(String kind, String seniority, String field, boolean forStudents, String salary,
        String country) {

    /** Bump when the rules change, so the backfill re-reads stored postings. 2 added the stored brief, 3 two fields,
     * 4 the years asked for and the fields of office, IT and site roles. */
    public static final int VERSION = 4;
    /** The version that last changed what is read from the text: rows from it on are brought up to date from the title. */
    public static final int TEXT_VERSION = 4;

    public static final List<String> KINDS =
            List.of("FULL_TIME", "PART_TIME", "INTERNSHIP", "WORKING_STUDENT", "GRADUATE_PROGRAM", "CONTRACT");
    public static final List<String> SENIORITIES = List.of("STUDENT", "ENTRY", "JUNIOR", "MID", "SENIOR", "LEAD", "UNKNOWN");
    public static final List<String> FIELDS =
            List.of("SOFTWARE", "DATA_AI", "INFRA", "SECURITY", "QA", "DESIGN", "PRODUCT", "FINANCE", "MECHATRONICS",
                    "BUSINESS", "OTHER");

    private static final Pattern WORKING_STUDENT = Pattern.compile(
            "working[- ]student|werkstudent|student (assistant|worker|job|position)|part[- ]time student|studentische");
    private static final Pattern INTERNSHIP = Pattern.compile("\\bintern(ship)?s?\\b|\\btrainee\\b|summer training|متدرب|تدريب");
    private static final Pattern GRADUATE_PROGRAM = Pattern.compile(
            "graduate (program|programme|scheme|trainee)|grad program|new grad program|management trainee"
                    + "|rotational (program|programme)|(early careers?|leadership|talent) (program|programme)|\\bgdp\\b");
    private static final Pattern PART_TIME = Pattern.compile("\\bpart[ _-]?time\\b");
    private static final Pattern CONTRACT = Pattern.compile("\\b(contract|contractor|freelance|freelancer|temporary)\\b");

    private static final Pattern LEAD = Pattern.compile(
            "\\b(lead|principal|staff|head of|manager|director|architect|vp|chief)\\b");
    private static final Pattern SENIOR = Pattern.compile("\\b(senior|sr\\.?)\\b");
    private static final Pattern MID = Pattern.compile("\\b(mid[- ]?level|mid[- ]?senior|intermediate)\\b|\\b(ii|iii)\\b");
    private static final Pattern ENTRY = Pattern.compile(
            "entry[- ]level|\\bgraduates?\\b|\\bfresh(er| grad(uate)?s?)?\\b|new grad|حديث(ي)? التخرج|no experience");
    private static final Pattern JUNIOR = Pattern.compile("\\b(junior|jr\\.?)\\b");

    private static final Pattern FOR_STUDENTS = Pattern.compile(
            "\\bstudents?\\b|undergraduate|final[- ]year|senior student|currently enrolled|enrolled (in|at)"
                    + "|pursuing (a|your) (bachelor|master|degree)|class of 20\\d\\d|graduating (in|by)|طالب|طلاب");

    /** Keyword families checked in order; the first that hits the title wins ("data engineer" is data). */
    private static final Map<String, Pattern> FIELD_RULES = fieldRules();
    /** Words that settle it: "Embedded Software Engineer" is software, "FinTech Backend Developer" too. */
    private static final Pattern FIRST_A_TECH_ROLE = Pattern.compile(
            "software|developer|programmer|back-?end|front-?end|full[- ]?stack|\\bdata\\b|\\bml\\b|\\bai\\b|machine learning|devops"
                    + "|cloud|cyber|\\bqa\\b|\\bui\\b|\\bux\\b|embedded|firmware|graphic|product (manager|owner|designer)");

    /** Engineers of buildings and sites, who are not software people. */
    private static final Pattern BUILDING_SITE = Pattern.compile(
            "\\b(civil|structural|architectural|site engineer|planning engineer|geotechnical|petroleum|mining|surveyor)\\b");

    private static final String CURRENCY = "(?:egp|e£|le|usd|us\\$|\\$|eur|€|gbp|£|aed|sar|qar|kwd|jod|chf|cad|inr|جنيه)";
    private static final String AMOUNT = "\\d{1,3}(?:[,.]\\d{3})*(?:\\.\\d+)?\\s?[kK]?";
    private static final Pattern SALARY = Pattern.compile(
            "(?i)(?:" + CURRENCY + "\\s?" + AMOUNT + "(?:\\s?(?:-|–|to)\\s?(?:" + CURRENCY + "\\s?)?" + AMOUNT + ")?"
                    + "|" + AMOUNT + "(?:\\s?(?:-|–|to)\\s?" + AMOUNT + ")?\\s?" + CURRENCY + ")"
                    + "(?:\\s?(?:per|a|/)\\s?(?:month|year|hour|annum|yr|mo|hr))?");
    private static final Pattern SALARY_CONTEXT = Pattern.compile(
            "(?i)salary|compensation|\\bpay\\b|stipend|paid|per (month|year|hour)|/\\s?(month|year|hour|mo|yr|hr)|راتب");

    private static final Map<String, String> COUNTRIES = countries();

    /** Reads the facets from a posting. */
    public static PostingFacets of(PostingSnapshot posting) {
        String title = lower(posting.title());
        String text = lower(posting.description());
        String kind = kind(title, text, posting.jobType());
        String seniority = seniority(title, text, posting.level(), kind);
        boolean forStudents = kind.equals("INTERNSHIP") || kind.equals("WORKING_STUDENT")
                || seniority.equals("STUDENT") || FOR_STUDENTS.matcher(title).find()
                || FOR_STUDENTS.matcher(text).find();
        return new PostingFacets(kind, seniority, field(title), forStudents, salary(posting.description()),
                country(posting.location(), posting.remotePolicy()));
    }

    /** The kind of job: title first, then ingestion's job type, then the text; full-time when nothing says. */
    static String kind(String title, String text, String jobType) {
        if (WORKING_STUDENT.matcher(title).find()) {
            return "WORKING_STUDENT";
        }
        if (GRADUATE_PROGRAM.matcher(title).find()) {
            return "GRADUATE_PROGRAM";
        }
        if (INTERNSHIP.matcher(title).find()) {
            return "INTERNSHIP";
        }
        if (PART_TIME.matcher(title).find()) {
            return "PART_TIME";
        }
        if (CONTRACT.matcher(title).find()) {
            return "CONTRACT";
        }
        String structured = jobType == null ? "" : jobType.toUpperCase(Locale.ROOT).replace('-', '_');
        if (structured.equals("INTERNSHIP") || structured.equals("PART_TIME") || structured.equals("CONTRACT")
                || structured.equals("WORKING_STUDENT") || structured.equals("GRADUATE_PROGRAM")) {
            return structured;
        }
        // The text only decides the two kinds a title often leaves out.
        if (WORKING_STUDENT.matcher(text).find()) {
            return "WORKING_STUDENT";
        }
        if (GRADUATE_PROGRAM.matcher(text).find()) {
            return "GRADUATE_PROGRAM";
        }
        return "FULL_TIME";
    }

    /** Seniority: title words, then ingestion's level, then the years of experience the text asks for. */
    static String seniority(String title, String text, String level, String kind) {
        if (kind.equals("INTERNSHIP") || kind.equals("WORKING_STUDENT")) {
            return "STUDENT";
        }
        if (TitleRank.beginner(title)) {
            return ENTRY.matcher(title).find() ? "ENTRY" : "JUNIOR";
        }
        if (LEAD.matcher(TitleRank.plain(title)).find()) {
            return "LEAD";
        }
        if (SENIOR.matcher(title).find()) {
            return "SENIOR";
        }
        if (MID.matcher(title).find()) {
            return "MID";
        }
        if (kind.equals("GRADUATE_PROGRAM") || ENTRY.matcher(title).find()) {
            return "ENTRY";
        }
        if (JUNIOR.matcher(title).find()) {
            return "JUNIOR";
        }
        if (TitleRank.firstStep(title)) {
            return "JUNIOR";
        }
        String structured = level == null ? "" : level.toUpperCase(Locale.ROOT);
        switch (structured) {
            case "INTERN" -> {
                return "STUDENT";
            }
            case "JUNIOR" -> {
                return "JUNIOR";
            }
            case "MID" -> {
                return "MID";
            }
            case "SENIOR" -> {
                return "SENIOR";
            }
            case "LEAD" -> {
                return "LEAD";
            }
            default -> {
                // Fall through to the text.
            }
        }
        int years = YearsAsked.least(text);
        if (years == 0) {
            return ENTRY.matcher(text).find() || YearsAsked.aYearAtMost(text) ? "ENTRY" : "UNKNOWN";
        }
        if (years <= 1) {
            return "ENTRY";
        }
        if (years <= 2) {
            return "JUNIOR";
        }
        if (years <= 4) {
            return "MID";
        }
        return "SENIOR";
    }

    /** The field of a stored posting, for rows whose other facets are up to date. */
    public static String fieldOf(String title) {
        return field(lower(title));
    }

    static String field(String title) {
        Set<CareerField> careers = CareerField.of(title);
        // "Financial Analyst" and "Automation Engineer" would read as data and software work.
        if (careers.contains(CareerField.FINANCE) && !FIRST_A_TECH_ROLE.matcher(title).find()) {
            return "FINANCE";
        }
        if (careers.contains(CareerField.MECHATRONICS) && !FIRST_A_TECH_ROLE.matcher(title).find()) {
            return "MECHATRONICS";
        }
        if (BUILDING_SITE.matcher(title).find()) {
            return "OTHER";
        }
        for (Map.Entry<String, Pattern> rule : FIELD_RULES.entrySet()) {
            if (rule.getValue().matcher(title).find()) {
                return switch (rule.getKey()) {
                    case "OFFICE" -> "BUSINESS";
                    case "IT" -> "INFRA";
                    default -> rule.getKey();
                };
            }
        }
        return careers.contains(CareerField.BUSINESS) ? "BUSINESS" : "OTHER";
    }

    /** The first pay figure that sits next to a word about pay; null when the posting publishes none. */
    static String salary(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        Matcher m = SALARY.matcher(description);
        while (m.find()) {
            String hit = m.group().strip();
            if (!hit.matches(".*\\d.*") || !hit.matches("(?is).*(" + CURRENCY + ").*")) {
                continue;
            }
            int from = Math.max(0, m.start() - 60);
            int to = Math.min(description.length(), m.end() + 30);
            if (SALARY_CONTEXT.matcher(description.substring(from, to)).find()) {
                return hit.length() > 60 ? hit.substring(0, 60) : hit;
            }
        }
        return null;
    }

    /** The country a location names, by country or city name; "Remote" alone has none. */
    static String country(String location, String remotePolicy) {
        if (location == null || location.isBlank()) {
            return null;
        }
        String text = " " + location.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ") + " ";
        for (Map.Entry<String, String> entry : COUNTRIES.entrySet()) {
            if (text.contains(" " + entry.getKey() + " ")) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    private static Map<String, Pattern> fieldRules() {
        Map<String, Pattern> rules = new LinkedHashMap<>();
        rules.put("SECURITY", Pattern.compile("secur|cyber|penetration|\\bsoc\\b|appsec|infosec"));
        rules.put("DATA_AI", Pattern.compile(
                "\\bdata\\b|machine learning|\\bml\\b|\\bai\\b|artificial intelligence|deep learning|\\bnlp\\b"
                        + "|computer vision|analytics|scientist|\\bbi\\b|business intelligence|\\bllm"));
        rules.put("QA", Pattern.compile("\\bqa\\b|quality (assurance|engineer)|\\btest(er|ing)?\\b|\\bsdet\\b"));
        rules.put("INFRA", Pattern.compile(
                "devops|\\bsre\\b|site reliability|cloud|platform engineer|infrastructure|network|system administrator|sysadmin"));
        rules.put("DESIGN", Pattern.compile("design|\\bux\\b|\\bui\\b|user experience|\\b(video|reel|motion graphics?|animator)\\b"));
        rules.put("PRODUCT", Pattern.compile("product (manager|owner|analyst)|program manager|project manager|scrum"));
        // Before software: "Sales Engineer" and "Procurement Buyer - Engineering" sell and buy.
        rules.put("BUSINESS", Pattern.compile(
                "^(?!.*(flutter|developer)).*\\b(sales|procurement|buyer|purchasing|marketing|business development|account manage\\w*)\\b"));
        rules.put("IT", Pattern.compile("\\bit\\b|help ?desk|service desk|technical support|desktop support"));
        rules.put("SOFTWARE", Pattern.compile(
                "software|developer|engineer|programmer|backend|back-end|frontend|front-end|full[- ]?stack|mobile"
                        + "|android|\\bios\\b|flutter|react|java|python|\\.net|node|embedded|firmware|game"
                        + "|\\bsap\\b|\\babap\\b|salesforce|dynamics|\\berp\\b|odoo|solutions? architect|enterprise architect"));
        rules.put("OFFICE", Pattern.compile(
                "commercial|business|operations|supply chain|logistics|brand|strategy|\\bhr\\b|human resources"
                        + "|recruit|talent|customer|support|consultant"));
        return rules;
    }

    private static Map<String, String> countries() {
        Map<String, String> map = new LinkedHashMap<>();
        for (String name : List.of("egypt", "cairo", "giza", "alexandria", "new cairo", "sheikh zayed", "october",
                "smart village", "port said", "suez", "ismailia", "tanta", "zagazig", "damietta", "damanhour", "obour",
                "10th of ramadan", "sadat city", "sokhna", "benha", "gharbia", "gharbyia", "al qalyubiyah", "beni suef", "minya",
                "assiut", "asyut", "sohag", "luxor", "aswan", "hurghada", "el gouna", "sharm el sheikh", "dokki",
                "mansoura", "maadi", "heliopolis", "nasr city", "القاهرة", "مصر", "الجيزة", "الإسكندرية")) {
            map.put(name, "Egypt");
        }
        for (String name : List.of("saudi arabia", "saudi", "ksa", "riyadh", "jeddah", "dammam", "khobar", "الرياض", "السعودية")) {
            map.put(name, "Saudi Arabia");
        }
        for (String name : List.of("united arab emirates", "uae", "dubai", "abu dhabi", "sharjah", "دبي", "الإمارات")) {
            map.put(name, "United Arab Emirates");
        }
        for (String name : List.of("qatar", "doha")) {
            map.put(name, "Qatar");
        }
        for (String name : List.of("kuwait")) {
            map.put(name, "Kuwait");
        }
        for (String name : List.of("bahrain", "manama")) {
            map.put(name, "Bahrain");
        }
        for (String name : List.of("oman", "muscat")) {
            map.put(name, "Oman");
        }
        for (String name : List.of("jordan", "amman")) {
            map.put(name, "Jordan");
        }
        for (String name : List.of("morocco", "casablanca", "rabat")) {
            map.put(name, "Morocco");
        }
        for (String name : List.of("tunisia", "tunis")) {
            map.put(name, "Tunisia");
        }
        for (String name : List.of("germany", "deutschland", "berlin", "munich", "münchen", "hamburg", "frankfurt",
                "cologne", "köln", "stuttgart", "düsseldorf", "dusseldorf")) {
            map.put(name, "Germany");
        }
        for (String name : List.of("netherlands", "amsterdam", "rotterdam", "eindhoven", "the hague", "utrecht")) {
            map.put(name, "Netherlands");
        }
        for (String name : List.of("united kingdom", "uk", "england", "london", "manchester", "edinburgh", "cambridge")) {
            map.put(name, "United Kingdom");
        }
        for (String name : List.of("ireland", "dublin")) {
            map.put(name, "Ireland");
        }
        for (String name : List.of("france", "paris", "lyon")) {
            map.put(name, "France");
        }
        for (String name : List.of("spain", "madrid", "barcelona")) {
            map.put(name, "Spain");
        }
        for (String name : List.of("poland", "warsaw", "krakow", "kraków")) {
            map.put(name, "Poland");
        }
        for (String name : List.of("sweden", "stockholm")) {
            map.put(name, "Sweden");
        }
        for (String name : List.of("switzerland", "zurich", "zürich", "geneva")) {
            map.put(name, "Switzerland");
        }
        for (String name : List.of("austria", "vienna", "wien")) {
            map.put(name, "Austria");
        }
        for (String name : List.of("portugal", "lisbon", "porto")) {
            map.put(name, "Portugal");
        }
        for (String name : List.of("canada", "toronto", "vancouver", "montreal")) {
            map.put(name, "Canada");
        }
        for (String name : List.of("united states", "usa", "us", "new york", "san francisco", "seattle", "boston",
                "austin", "chicago", "los angeles")) {
            map.put(name, "United States");
        }
        for (String name : List.of("india", "bangalore", "bengaluru", "hyderabad", "pune")) {
            map.put(name, "India");
        }
        return map;
    }
}
