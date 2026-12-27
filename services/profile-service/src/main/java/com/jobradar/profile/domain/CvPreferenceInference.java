package com.jobradar.profile.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Works out search preferences from what a CV says: the field of its degree and skills, the roles those point to, and the levels and
 * kinds of job that fit whether the person is still studying or has graduated.
 *
 * <p>Rules only, no model call, so the same CV always gives the same answer and it costs nothing. The
 * result is a suggestion: it fills preferences the user has left empty and never overwrites theirs.
 */
public final class CvPreferenceInference {

    /** Whether the CV shows someone still studying, someone who has graduated, or neither. */
    public enum Stage { STUDENT, GRADUATE, UNKNOWN }

    /**
     * @param roles          up to {@link #MAX_ROLES} job titles, the strongest first
     * @param levels         seniority that fits the stage; empty when the stage is unknown
     * @param jobTypes       kinds of job that fit the stage; empty when the stage is unknown
     * @param stage          what the education section says
     * @param graduationYear the year studies end or ended, when the CV gives one
     * @param evidence       the skills behind each role, for the page to show why; none for a role the degree points to
     * @param fields         the field the CV belongs to; empty when it names neither a known degree nor skills
     */
    public record Result(List<String> roles, Set<Level> levels, Set<JobType> jobTypes, Stage stage,
            Integer graduationYear, Map<String, List<String>> evidence, Set<CareerField> fields) {

        public Result {
            roles = List.copyOf(roles);
            levels = levels.isEmpty() ? Set.of() : Set.copyOf(levels);
            jobTypes = jobTypes.isEmpty() ? Set.of() : Set.copyOf(jobTypes);
            evidence = Map.copyOf(evidence);
            fields = fields.isEmpty() ? Set.of() : Set.copyOf(fields);
        }

        public boolean isEmpty() {
            return roles.isEmpty() && levels.isEmpty() && jobTypes.isEmpty();
        }
    }

    static final int MAX_ROLES = 3;

    /** A role and the skills that point to it; a role needs at least {@code minimum} of them. */
    private record RoleRule(CareerField field, String role, int minimum, List<String> skills) {

        RoleRule(String role, int minimum, List<String> skills) {
            this(CareerField.TECH, role, minimum, skills);
        }
    }

    // Order matters on a tie: the earlier rule wins.
    private static final List<RoleRule> RULES = List.of(
            new RoleRule("Java Backend Developer", 2, List.of("java", "spring", "spring boot", "hibernate", "jpa",
                    "maven", "gradle", "microservices", "kafka", "junit")),
            new RoleRule("Backend Developer", 2, List.of("node.js", "nodejs", "express", "django", "flask",
                    "fastapi", ".net", "asp.net", "c#", "golang", "postgresql", "mysql", "mongodb", "redis",
                    "rest api", "graphql", "microservices", "php", "laravel")),
            new RoleRule("Frontend Developer", 2, List.of("react", "angular", "vue", "typescript", "javascript",
                    "html", "css", "tailwind", "next.js", "nextjs", "redux")),
            new RoleRule("AI Engineer", 2, List.of("pytorch", "tensorflow", "keras", "scikit-learn", "sklearn",
                    "machine learning", "deep learning", "nlp", "computer vision", "llm", "llms", "transformers",
                    "langchain", "hugging face", "cnn", "cnns", "lstm", "lstms", "opencv", "transfer learning",
                    "neural network", "neural networks", "rag")),
            new RoleRule("Data Analyst", 2, List.of("pandas", "numpy", "sql", "power bi", "tableau",
                    "data analysis", "statistics", "matplotlib", "seaborn")),
            new RoleRule("Mobile Developer", 2, List.of("flutter", "dart", "android", "ios", "swift",
                    "react native", "kotlin", "jetpack compose")),
            new RoleRule("DevOps Engineer", 3, List.of("docker", "kubernetes", "terraform", "ci/cd", "aws", "azure",
                    "gcp", "jenkins", "ansible", "github actions", "linux", "helm")),
            new RoleRule("Embedded Systems Engineer", 2, List.of("arduino", "embedded", "microcontroller",
                    "rtos", "fpga", "verilog", "vhdl", "raspberry pi", "mips", "assembly")),
            new RoleRule("Graphics Engineer", 2, List.of("opengl", "glsl", "vulkan", "directx", "shader", "shaders",
                    "unity", "unreal", "blender", "maya", "3d graphics")),
            new RoleRule(CareerField.FINANCE, "Accountant", 2, List.of("accounting", "bookkeeping", "journal entries",
                    "general ledger", "accounts payable", "accounts receivable", "reconciliation", "reconciliations",
                    "bank reconciliation", "ifrs", "gaap", "quickbooks", "trial balance", "financial statements", "vat",
                    "cost accounting", "e-invoicing")),
            new RoleRule(CareerField.FINANCE, "Financial Analyst", 2, List.of("financial modeling", "financial modelling",
                    "financial analysis", "valuation", "dcf", "forecasting", "budgeting", "corporate finance",
                    "financial statements", "variance analysis", "ratio analysis", "bloomberg", "cfa", "equity research",
                    "investment")),
            new RoleRule(CareerField.FINANCE, "Auditor", 2, List.of("audit", "auditing", "internal audit",
                    "external audit", "internal controls", "risk assessment", "compliance", "taxation", "tax")),
            new RoleRule(CareerField.BUSINESS, "Marketing Specialist", 2, List.of("marketing", "digital marketing", "seo",
                    "social media", "content creation", "google analytics", "google ads", "meta ads", "branding",
                    "campaigns", "copywriting", "market research", "hubspot", "canva")),
            new RoleRule(CareerField.BUSINESS, "Business Analyst", 2, List.of("business analysis", "requirements gathering",
                    "stakeholder management", "process mapping", "bpmn", "market research", "kpis", "business development",
                    "swot", "feasibility study", "business plan")),
            new RoleRule(CareerField.BUSINESS, "HR Specialist", 2, List.of("recruitment", "human resources", "hr",
                    "onboarding", "talent acquisition", "employee relations", "hris", "payroll", "screening")),
            new RoleRule(CareerField.BUSINESS, "Supply Chain Specialist", 2, List.of("supply chain", "procurement",
                    "logistics", "inventory management", "demand planning", "operations management", "lean", "six sigma",
                    "warehouse management")),
            new RoleRule(CareerField.BUSINESS, "Sales Executive", 2, List.of("sales", "negotiation", "cold calling",
                    "lead generation", "account management", "b2b", "crm")),
            new RoleRule(CareerField.MECHATRONICS, "Automation Engineer", 2, List.of("plc", "scada", "hmi", "tia portal",
                    "industrial automation", "ladder logic", "modbus", "profinet", "instrumentation", "automation studio")),
            new RoleRule(CareerField.MECHATRONICS, "Mechatronics Engineer", 2, List.of("mechatronics", "robotics", "ros",
                    "arduino", "control systems", "sensors", "actuators", "matlab", "simulink", "kinematics", "pid")),
            new RoleRule(CareerField.MECHATRONICS, "Mechanical Design Engineer", 2, List.of("solidworks", "autocad",
                    "catia", "inventor", "ansys", "fea", "cad", "3d printing", "cnc", "manufacturing", "thermodynamics")),
            new RoleRule(CareerField.MECHATRONICS, "Electrical Engineer", 2, List.of("etap", "power systems",
                    "circuit design", "altium", "pcb", "pcb design", "proteus", "eplan", "motor control",
                    "power electronics")));

    /** What a degree says about the field, which counts as much as {@link #DEGREE_WEIGHT} skills. */
    private static final Map<CareerField, Pattern> DEGREES = new EnumMap<>(Map.of(
            CareerField.TECH, Pattern.compile("computer|software|informatics|information (technology|systems)|artificial intelligence"
                    + "|data science|cyber|digital media|media engineering"),
            CareerField.FINANCE, Pattern.compile("financ|accounting|accountancy|banking|\\beconomics\\b|commerce"),
            CareerField.BUSINESS, Pattern.compile("business|marketing|management|human resources|supply chain|commerce|mass communication"),
            CareerField.MECHATRONICS, Pattern.compile("mechatronic|mechanical|electrical|automation|robotic|production engineering"
                    + "|industrial engineering|power engineering|materials engineering|electronics|manufacturing")));
    private static final int DEGREE_WEIGHT = 3;

    /** What to look for when the degree names the field and the CV lists no skills of a role in it. */
    private static final Map<CareerField, List<String>> DEGREE_ROLES = Map.of(
            CareerField.TECH, List.of(),
            CareerField.FINANCE, List.of("Financial Analyst", "Accountant"),
            CareerField.BUSINESS, List.of("Business Analyst", "Marketing Specialist"),
            CareerField.MECHATRONICS, List.of("Mechatronics Engineer", "Automation Engineer"));

    private static final String BACKEND = "Backend Developer";
    private static final String JAVA_BACKEND = "Java Backend Developer";
    private static final String FRONTEND = "Frontend Developer";
    private static final String FULL_STACK = "Full-Stack Developer";

    private static final Pattern YEAR = Pattern.compile("\\b(19[89]\\d|20\\d\\d)\\b");
    private static final Pattern EXPECTED = Pattern.compile(
            "\\b(?:expected|anticipated|exp\\.?|graduating|graduation)\\b[^0-9]{0,24}(20\\d\\d)");
    private static final Pattern ONGOING = Pattern.compile(
            "\\b(?:present|current|now|ongoing|to date|in progress)\\b|\\b(?:\\d|1st|2nd|3rd|[4-6]th|first|second|third|fourth|fifth|sixth)[- ]year\\b|\\bundergraduate\\b|\\bcandidate\\b");

    private CvPreferenceInference() {}

    /**
     * @param texts     everything the CV says about skills and work: skill lists, bullet texts, headline
     * @param education the education entries: school, degree, dates, details
     * @param today     the date to judge "still studying" against
     */
    public static Result infer(Collection<String> texts, Collection<String> education, LocalDate today) {
        // Skills come from the skill lists and work, not from education: "Spring 2024" is a semester.
        String corpus = normalise(String.join(" \n ", texts));
        Map<String, List<String>> all = new LinkedHashMap<>();
        for (RoleRule rule : RULES) {
            List<String> found = new ArrayList<>();
            for (String skill : rule.skills()) {
                if (mentions(corpus, skill)) {
                    found.add(skill);
                }
            }
            if (found.size() >= rule.minimum()) {
                all.put(rule.role(), found);
            }
        }
        String school = normalise(String.join(" \n ", education));
        CareerField field = field(all, school);
        Map<String, List<String>> evidence = new LinkedHashMap<>(all);
        // An accountant who knows SQL is suggested accounting work, not data work.
        RULES.stream().filter(rule -> rule.field() != field).map(RoleRule::role).forEach(evidence::remove);
        List<String> roles = rank(evidence);
        if (roles.isEmpty() && field != null) {
            roles = DEGREE_ROLES.get(field);
        }

        Integer graduationYear = graduationYear(school);
        Stage stage = stage(school, graduationYear, today);
        Set<Level> levels = EnumSet.noneOf(Level.class);
        Set<JobType> jobTypes = EnumSet.noneOf(JobType.class);
        switch (stage) {
            case STUDENT -> {
                levels.add(Level.INTERN);
                levels.add(Level.JUNIOR);
                jobTypes.add(JobType.INTERNSHIP);
                jobTypes.add(JobType.WORKING_STUDENT);
                jobTypes.add(JobType.PART_TIME);
                // Finishing within the year: graduate roles start to fit too.
                if (graduationYear != null && graduationYear <= today.getYear()) {
                    jobTypes.add(JobType.FULL_TIME);
                }
            }
            case GRADUATE -> {
                int years = graduationYear == null ? 0 : today.getYear() - graduationYear;
                if (years <= 1) {
                    // Trainee and internship programmes in Egypt take new graduates, and many first jobs start as one.
                    levels.add(Level.INTERN);
                    levels.add(Level.JUNIOR);
                    jobTypes.add(JobType.INTERNSHIP);
                } else if (years <= 2) {
                    levels.add(Level.JUNIOR);
                } else if (years <= 5) {
                    levels.add(Level.JUNIOR);
                    levels.add(Level.MID);
                } else {
                    levels.add(Level.MID);
                    levels.add(Level.SENIOR);
                }
                jobTypes.add(JobType.FULL_TIME);
            }
            case UNKNOWN -> {
                // Nothing to go on: leave levels and job types open rather than guess.
            }
        }
        Map<String, List<String>> shown = new LinkedHashMap<>();
        for (String role : roles) {
            shown.put(role, evidence.getOrDefault(role, mergedStackEvidence(evidence)));
        }
        return new Result(roles, levels, jobTypes, stage, graduationYear, shown, field == null ? Set.of() : Set.of(field));
    }

    /** The field with the strongest role and degree behind it, the earlier one on a tie; null when nothing points to one. */
    private static CareerField field(Map<String, List<String>> evidence, String education) {
        CareerField best = null;
        int bestScore = 0;
        for (CareerField field : CareerField.values()) {
            int score = RULES.stream().filter(rule -> rule.field() == field)
                    .mapToInt(rule -> evidence.getOrDefault(rule.role(), List.of()).size()).max().orElse(0)
                    + (DEGREES.get(field).matcher(education).find() ? DEGREE_WEIGHT : 0);
            if (score > bestScore) {
                best = field;
                bestScore = score;
            }
        }
        return best;
    }

    /** Roles by how many skills point to them; a frontend plus a backend role become one full-stack role. */
    private static List<String> rank(Map<String, List<String>> evidence) {
        List<Map.Entry<String, List<String>>> ordered = new ArrayList<>(evidence.entrySet());
        // Stable sort: equal counts keep the rule order.
        ordered.sort((a, b) -> Integer.compare(b.getValue().size(), a.getValue().size()));
        List<String> roles = new ArrayList<>();
        boolean backend = evidence.containsKey(BACKEND) || evidence.containsKey(JAVA_BACKEND);
        boolean frontend = evidence.containsKey(FRONTEND);
        for (Map.Entry<String, List<String>> e : ordered) {
            String role = e.getKey();
            if (backend && frontend && role.equals(FRONTEND)) {
                role = FULL_STACK;
            }
            // A Java backend already says backend; the generic one would only repeat it.
            if (role.equals(BACKEND) && evidence.containsKey(JAVA_BACKEND)) {
                continue;
            }
            if (!roles.contains(role)) {
                roles.add(role);
            }
            if (roles.size() == MAX_ROLES) {
                break;
            }
        }
        return roles;
    }

    private static List<String> mergedStackEvidence(Map<String, List<String>> evidence) {
        List<String> merged = new ArrayList<>(evidence.getOrDefault(FRONTEND, List.of()));
        for (String s : evidence.getOrDefault(JAVA_BACKEND, evidence.getOrDefault(BACKEND, List.of()))) {
            if (!merged.contains(s)) {
                merged.add(s);
            }
        }
        return merged;
    }

    static Integer graduationYear(String education) {
        Matcher expected = EXPECTED.matcher(education);
        if (expected.find()) {
            return Integer.parseInt(expected.group(1));
        }
        Integer latest = null;
        Matcher year = YEAR.matcher(education);
        while (year.find()) {
            int y = Integer.parseInt(year.group(1));
            latest = latest == null ? y : Math.max(latest, y);
        }
        return latest;
    }

    static Stage stage(String education, Integer graduationYear, LocalDate today) {
        if (education.isBlank()) {
            return Stage.UNKNOWN;
        }
        if (graduationYear != null && graduationYear > today.getYear()) {
            return Stage.STUDENT;
        }
        if (ONGOING.matcher(education).find()) {
            return Stage.STUDENT;
        }
        // Graduating this calendar year: still studying until about the summer.
        if (graduationYear != null && graduationYear == today.getYear()) {
            return today.getMonthValue() <= 7 ? Stage.STUDENT : Stage.GRADUATE;
        }
        return graduationYear == null ? Stage.UNKNOWN : Stage.GRADUATE;
    }

    /** Whole-word match, so "go" doesn't match "good" and "r" doesn't match every word with an r. */
    static boolean mentions(String corpus, String skill) {
        Pattern p = Pattern.compile("(?<![a-z0-9+#.])" + Pattern.quote(skill) + "(?![a-z0-9+#])");
        return p.matcher(corpus).find();
    }

    private static String normalise(String text) {
        return text.toLowerCase(Locale.ROOT).replace('–', '-').replace('—', '-');
    }
}
