package com.jobradar.profile.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Works out search preferences from what a CV says: the roles its skills point to, and the levels and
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
     * @param evidence       the skills behind each role, for the page to show why
     */
    public record Result(List<String> roles, Set<Level> levels, Set<JobType> jobTypes, Stage stage,
            Integer graduationYear, Map<String, List<String>> evidence) {

        public Result {
            roles = List.copyOf(roles);
            levels = levels.isEmpty() ? Set.of() : Set.copyOf(levels);
            jobTypes = jobTypes.isEmpty() ? Set.of() : Set.copyOf(jobTypes);
            evidence = Map.copyOf(evidence);
        }

        public boolean isEmpty() {
            return roles.isEmpty() && levels.isEmpty() && jobTypes.isEmpty();
        }
    }

    static final int MAX_ROLES = 3;

    /** A role and the skills that point to it; a role needs at least {@code minimum} of them. */
    private record RoleRule(String role, int minimum, List<String> skills) {}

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
                    "unity", "unreal", "blender", "maya", "3d graphics")));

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
        Map<String, List<String>> evidence = new LinkedHashMap<>();
        for (RoleRule rule : RULES) {
            List<String> found = new ArrayList<>();
            for (String skill : rule.skills()) {
                if (mentions(corpus, skill)) {
                    found.add(skill);
                }
            }
            if (found.size() >= rule.minimum()) {
                evidence.put(rule.role(), found);
            }
        }
        List<String> roles = rank(evidence);

        String school = normalise(String.join(" \n ", education));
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
                if (years <= 2) {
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
        return new Result(roles, levels, jobTypes, stage, graduationYear, shown);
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
