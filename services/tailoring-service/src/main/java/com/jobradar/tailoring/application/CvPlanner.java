package com.jobradar.tailoring.application;

import com.jobradar.tailoring.application.port.ChatGateway;
import com.jobradar.tailoring.application.port.ChatGateway.Message;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.domain.ats.SkillDictionary;
import com.jobradar.tailoring.domain.ats.SkillDictionary.Skill;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks the LLM how to fit one of the person's own one-page CVs to a job: which skills to put first
 * in each line, which bullets to lead each entry with, and a summary aimed at the role. The CV
 * itself stays on the person's device; only the parts sent here are read, and nothing is stored.
 *
 * <p>The model answers with references for skills and bullets, so it can only reorder what is
 * already there. The summary is the one piece it writes, and it is checked: it may name no skill
 * and no number the CV does not already have, and it must stay about as long as the old one so the
 * page does not grow. A summary that fails is dropped and the caller keeps its own. With no plan the
 * caller's rules do the work, and {@link AiUnavailable} says why there is none.
 */
public class CvPlanner {

    private static final Logger log = LoggerFactory.getLogger(CvPlanner.class);

    static final String PURPOSE = "tailor-plan";
    static final String SCHEMA_NAME = "cv_plan";

    static final String SYSTEM = """
            You fit a candidate's own one-page CV to one job posting, the way a careful recruiter would: \
            the skills the job asks for go first in each skills line, the lines that matter most go \
            first, the most relevant bullets lead each job or project, and the summary is aimed at this role.
            Skills are listed with references such as [s2-3] (line 2, item 3) and bullets with references \
            such as [e1-2] (entry 1, bullet 2). Order them by returning references only; never add, drop, \
            merge or rename skills or bullets.
            You may rewrite the summary, using only facts the CV states: no skill, tool, number, employer or \
            degree that is not written in the CV. Keep it about as long as the current summary. Use null \
            to keep the current summary as it is.
            Reply with one JSON object and nothing else: {"skillLines": [{"line": "s2", "items": ["s2-3", \
            "s2-1"]}], "bulletOrder": [{"entry": "e1", "bullets": ["e1-2", "e1-1"]}], "summary": "..."}""";

    static final Map<String, Object> SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of(
                    "skillLines", Map.of("type", "array", "items", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "line", Map.of("type", "string"),
                                    "items", Map.of("type", "array", "items", Map.of("type", "string"))),
                            "required", List.of("line", "items"),
                            "additionalProperties", false)),
                    "bulletOrder", Map.of("type", "array", "items", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "entry", Map.of("type", "string"),
                                    "bullets", Map.of("type", "array", "items", Map.of("type", "string"))),
                            "required", List.of("entry", "bullets"),
                            "additionalProperties", false)),
                    "summary", Map.of("type", List.of("string", "null"))),
            "required", List.of("skillLines", "bulletOrder", "summary"),
            "additionalProperties", false);

    /** The longest summary accepted, against the current one: a little room, never a new line's worth. */
    static final double MAX_SUMMARY_GROWTH = 1.2;
    static final int MAX_ENTRIES = 20;
    static final int MAX_ITEMS = 40;

    private static final Pattern JSON_OBJECT = Pattern.compile("\\{.*}", Pattern.DOTALL);
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)?");

    private final ChatGateway chat;
    private final SkillDictionary skills;
    private final JsonMapper json;
    private final int maxTokens;
    private final int maxPostingChars;

    public CvPlanner(ChatGateway chat, SkillDictionary skills, JsonMapper json, int maxTokens, int maxPostingChars) {
        this.chat = chat;
        this.skills = skills;
        this.json = json;
        this.maxTokens = maxTokens;
        this.maxPostingChars = maxPostingChars;
    }

    public record SkillLine(String label, List<String> items) {}

    /** One job or project: a key the caller knows it by, a heading for the model, and its bullets. */
    public record Entry(String key, String heading, List<String> bullets) {}

    public record CvInput(String summary, List<SkillLine> skills, List<Entry> entries) {}

    public record JobInput(String title, String company, String text) {}

    /** The new order of one entry's bullets, as indexes into the bullets that were sent. */
    public record EntryOrder(String key, List<Integer> order) {}

    /**
     * @param skills  every skills line with every one of its items, reordered
     * @param entries every entry's bullet order
     * @param summary the new summary, or null to keep the current one
     * @param notes   what was left as it was and why, such as {@code summary-rejected}
     */
    public record Plan(List<SkillLine> skills, List<EntryOrder> entries, String summary, String model,
            List<String> notes) {}

    /** @throws AiUnavailable when no real model could make a plan, with the reason */
    public Plan plan(UUID userId, CvInput cv, JobInput job) {
        List<Message> messages = new ArrayList<>(List.of(Message.system(SYSTEM), Message.user(prompt(cv, job))));
        for (int attempt = 1; attempt <= 2; attempt++) {
            ChatGateway.Reply reply;
            try {
                reply = chat.complete(new ChatGateway.Prompt(userId, PURPOSE, List.copyOf(messages), SCHEMA_NAME,
                        SCHEMA, tokensFor(cv)));
            } catch (DownstreamException e) {
                log.info("No CV plan for user={}: {}", userId, e.reason());
                throw AiUnavailable.because(e);
            }
            if (reply.fromMock()) {
                throw AiUnavailable.notSetUp();
            }
            Optional<JsonNode> answer = parse(reply.content());
            if (answer.isPresent()) {
                return resolve(answer.get(), cv, job, reply.model());
            }
            messages.add(Message.assistant(reply.content() == null ? "" : reply.content()));
            messages.add(Message.user("That was not one JSON object in the asked shape. Reply with only that object."));
        }
        log.info("No CV plan for user={}: the model's answers were not valid JSON", userId);
        throw AiUnavailable.noUse();
    }

    /**
     * Room for the answer: it names every skill and bullet once, each reference with its quotes, comma and line
     * break. A full page has about 90 of them, which the fixed room cut off in the middle, and half an answer
     * is no answer.
     */
    int tokensFor(CvInput cv) {
        int references = cv.skills().stream().mapToInt(l -> l.items().size() + 4).sum()
                + cv.entries().stream().mapToInt(e -> e.bullets().size() + 4).sum();
        int summary = cv.summary() == null ? 0 : cv.summary().length() / 3;
        return Math.clamp(200L + references * 12L + summary, maxTokens, 4_000);
    }

    String prompt(CvInput cv, JobInput job) {
        String text = job.text() == null ? "" : job.text();
        if (text.length() > maxPostingChars) {
            text = text.substring(0, maxPostingChars);
        }
        StringBuilder out = new StringBuilder("POSTING\n").append(job.title());
        if (job.company() != null && !job.company().isBlank()) {
            out.append(" at ").append(job.company());
        }
        out.append('\n').append(text).append("\n\nCV SUMMARY\n")
                .append(cv.summary() == null || cv.summary().isBlank() ? "(none)" : cv.summary()).append("\n\nSKILLS\n");
        for (int l = 0; l < cv.skills().size(); l++) {
            SkillLine line = cv.skills().get(l);
            out.append("[s").append(l + 1).append("] ").append(line.label()).append(':');
            for (int i = 0; i < line.items().size(); i++) {
                out.append(" [s").append(l + 1).append('-').append(i + 1).append("] ").append(line.items().get(i));
            }
            out.append('\n');
        }
        out.append("\nEXPERIENCE AND PROJECTS\n");
        for (int e = 0; e < cv.entries().size(); e++) {
            Entry entry = cv.entries().get(e);
            out.append("[e").append(e + 1).append("] ").append(entry.heading()).append('\n');
            for (int b = 0; b < entry.bullets().size(); b++) {
                out.append("  [e").append(e + 1).append('-').append(b + 1).append("] ").append(entry.bullets().get(b))
                        .append('\n');
            }
        }
        return out.toString();
    }

    Optional<JsonNode> parse(String content) {
        Matcher m = JSON_OBJECT.matcher(content == null ? "" : content);
        if (!m.find()) {
            return Optional.empty();
        }
        try {
            JsonNode node = json.readTree(m.group());
            return node.isObject() ? Optional.of(node) : Optional.empty();
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }

    /** Turns references back into the caller's items, keeping everything the model left out. */
    Plan resolve(JsonNode answer, CvInput cv, JobInput job, String model) {
        List<String> notes = new ArrayList<>();
        // Skills: lines in the model's order, then the rest; inside a line the same.
        Set<Integer> lineOrder = new LinkedHashSet<>();
        Map<Integer, List<Integer>> itemOrders = new LinkedHashMap<>();
        for (JsonNode lineNode : answer.path("skillLines")) {
            Integer l = index(lineNode.path("line").asString(""), "s", cv.skills().size());
            if (l == null || lineOrder.contains(l)) {
                continue;
            }
            lineOrder.add(l);
            List<Integer> items = new ArrayList<>();
            for (JsonNode ref : lineNode.path("items")) {
                Integer i = subIndex(ref.asString(""), "s", l, cv.skills().get(l).items().size());
                if (i != null && !items.contains(i)) {
                    items.add(i);
                }
            }
            itemOrders.put(l, items);
        }
        for (int l = 0; l < cv.skills().size(); l++) {
            lineOrder.add(l);
        }
        List<SkillLine> newSkills = new ArrayList<>();
        for (int l : lineOrder) {
            SkillLine line = cv.skills().get(l);
            List<Integer> order = complete(itemOrders.getOrDefault(l, List.of()), line.items().size());
            newSkills.add(new SkillLine(line.label(), order.stream().map(line.items()::get).toList()));
        }
        // Bullets: each entry's order, completed with what the model left out.
        Map<Integer, List<Integer>> bulletOrders = new LinkedHashMap<>();
        for (JsonNode entryNode : answer.path("bulletOrder")) {
            Integer e = index(entryNode.path("entry").asString(""), "e", cv.entries().size());
            if (e == null || bulletOrders.containsKey(e)) {
                continue;
            }
            List<Integer> bullets = new ArrayList<>();
            for (JsonNode ref : entryNode.path("bullets")) {
                Integer b = subIndex(ref.asString(""), "e", e, cv.entries().get(e).bullets().size());
                if (b != null && !bullets.contains(b)) {
                    bullets.add(b);
                }
            }
            bulletOrders.put(e, bullets);
        }
        List<EntryOrder> entries = new ArrayList<>();
        for (int e = 0; e < cv.entries().size(); e++) {
            Entry entry = cv.entries().get(e);
            entries.add(new EntryOrder(entry.key(), complete(bulletOrders.getOrDefault(e, List.of()),
                    entry.bullets().size())));
        }
        String summary = answer.path("summary").isString() ? answer.path("summary").asString().strip() : null;
        if (summary != null && !summary.isEmpty()) {
            Optional<String> problem = summaryProblem(summary, cv, job);
            if (problem.isPresent()) {
                log.info("CV plan summary rejected: {}", problem.get());
                notes.add("summary-rejected");
                summary = null;
            }
        } else {
            summary = null;
        }
        return new Plan(List.copyOf(newSkills), List.copyOf(entries), summary, model, List.copyOf(notes));
    }

    /** Why a written summary may not be printed, if it may not. */
    Optional<String> summaryProblem(String summary, CvInput cv, JobInput job) {
        String current = cv.summary() == null ? "" : cv.summary().strip();
        if (current.isEmpty()) {
            return Optional.of("the CV has no summary to replace");
        }
        if (summary.length() > Math.max(current.length() * MAX_SUMMARY_GROWTH, current.length() + 20)) {
            return Optional.of("longer than the current summary");
        }
        if (summary.contains("[contact")) {
            return Optional.of("repeats the mark that stands where a contact detail was");
        }
        String cvText = cvText(cv);
        // A role and company named in the posting may be named ("for the Backend Engineer role at Acme").
        String allowed = cvText + "\n" + job.title() + "\n" + (job.company() == null ? "" : job.company());
        for (Skill skill : skills.findIn(summary)) {
            if (!skills.mentions(allowed, skill)) {
                return Optional.of("names " + skill.canonical() + ", which the CV does not mention");
            }
        }
        Matcher numbers = NUMBER.matcher(summary);
        while (numbers.find()) {
            if (!allowed.contains(numbers.group())) {
                return Optional.of("states the number " + numbers.group() + ", which the CV does not");
            }
        }
        return Optional.empty();
    }

    static String cvText(CvInput cv) {
        StringBuilder text = new StringBuilder(cv.summary() == null ? "" : cv.summary()).append('\n');
        cv.skills().forEach(l -> text.append(l.label()).append(": ").append(String.join(", ", l.items())).append('\n'));
        cv.entries().forEach(e -> {
            text.append(e.heading()).append('\n');
            e.bullets().forEach(b -> text.append(b).append('\n'));
        });
        return text.toString();
    }

    /** "s3" with prefix "s" and size 5 is index 2; anything else is null. */
    private static Integer index(String ref, String prefix, int size) {
        String r = ref.strip().replace("[", "").replace("]", "");
        if (!r.startsWith(prefix)) {
            return null;
        }
        try {
            int n = Integer.parseInt(r.substring(prefix.length()));
            return n >= 1 && n <= size ? n - 1 : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** "s3-2" for line index 2 is item index 1; a reference to another line is null. */
    private static Integer subIndex(String ref, String prefix, int parent, int size) {
        String r = ref.strip().replace("[", "").replace("]", "");
        String head = prefix + (parent + 1) + "-";
        if (!r.startsWith(head)) {
            return null;
        }
        try {
            int n = Integer.parseInt(r.substring(head.length()));
            return n >= 1 && n <= size ? n - 1 : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The given order followed by every index it left out, in the original order. */
    private static List<Integer> complete(List<Integer> order, int size) {
        List<Integer> all = new ArrayList<>(order);
        for (int i = 0; i < size; i++) {
            if (!all.contains(i)) {
                all.add(i);
            }
        }
        return List.copyOf(all);
    }
}
