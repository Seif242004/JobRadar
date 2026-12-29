package com.jobradar.tailoring.application;

import com.jobradar.tailoring.application.port.ChatGateway;
import com.jobradar.tailoring.application.port.ChatGateway.Message;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.domain.ats.SkillDictionary;
import com.jobradar.tailoring.domain.ats.SkillDictionary.Skill;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Drafts a short cold e-mail from the person to a company about one specific role. It is only a
 * draft: nothing is sent and nothing is stored, and the person edits and sends it from their own
 * mail app.
 *
 * <p>The rules are the person's own: confident and precise, never needy; who they are, what they
 * can give and what they want, in a few lines; the role named exactly, never "what opportunities do
 * you have"; no part-time, full-time or hours; no links. The draft may state only what the CV sent
 * here says, so every skill and number in it is checked against that CV. A draft that breaks a rule
 * is sent back once with the problems; the candidate's name is never sent and is added to the finished draft here.
 * A second bad draft, or no AI key (only the offline mock
 * answers), gives no draft and the web app writes one from its own template.
 */
public class ColdEmailWriter {

    private static final Logger log = LoggerFactory.getLogger(ColdEmailWriter.class);

    static final String PURPOSE = "cold-email";
    static final String SCHEMA_NAME = "cold_email";

    static final String SYSTEM = """
            You write a short cold e-mail from a candidate to a company about one specific role. It must read \
            like the candidate wrote it: plain, precise and confident, never needy, never flattering, never \
            stiff. Asking to be considered is fine; begging, apologising or overselling is not.
            Shape: a greeting line ("Hi <company> team,"), then three short paragraphs, then "Best regards," on \
            its own line and nothing after it. 70 to 140 words in all. You are not told the candidate's name, so \
            write none and leave no placeholder for it.
            1. Who the candidate is in one sentence, such as their field and degree, and that they would like to be considered for the role, \
            naming the role exactly as the posting does.
            2. What they can give: one or two facts from their CV that match what the job asks for. If a \
            company note is given you may say in a few words why the company's work interests them, using only \
            the note.
            3. Their CV is attached, and a short call would be welcome.
            Use only facts the CV states: no skill, tool, number, employer, degree or result that is not \
            written in it. Never mention part-time, full-time, hours, salary or availability. Never ask what \
            opportunities they have. No links, web addresses, GitHub or phone numbers.
            Reply with one JSON object and nothing else: {"body": "..."}""";

    static final Map<String, Object> SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of("body", Map.of("type", "string")),
            "required", List.of("body"),
            "additionalProperties", false);

    static final int MIN_WORDS = 40;
    static final int MAX_WORDS = 170;

    private static final Pattern JSON_OBJECT = Pattern.compile("\\{.*}", Pattern.DOTALL);
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)?");
    private static final Pattern LINK = Pattern.compile("https?://|www\\.|\\bgithub\\b", Pattern.CASE_INSENSITIVE);
    /** "[Your Name]", or the mark the gateway leaves where a contact detail was. */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\[[^\\]\\n]{1,40}]");
    /** The closing line and whatever stands under it: the name goes there. */
    private static final Pattern CLOSING = Pattern.compile(
            "\\n+(?:best|kind|warm)?\\s*regards,?[ \\t]*(?:\\n[^\\n]{0,60}){0,2}$|\\n+(?:sincerely|best),[ \\t]*(?:\\n[^\\n]{0,60}){0,2}$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HOURS = Pattern.compile(
            "\\b(?:part|full)[- ]?time\\b|\\bhours?\\b|\\bsalary\\b|\\bavailab(?:le|ility) (?:to start|from)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern OPEN_ASK = Pattern.compile(
            "what (?:other )?(?:opportunit|openings?|positions?|roles?)|any (?:opportunit|openings?|(?:open )?positions? "
                    + "(?:you|available))",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NEEDY = Pattern.compile(
            "\\b(?:desperate(?:ly)?|beg(?:ging)?|i would do anything|any position|any role at all|sorry to bother|"
                    + "i know i (?:am|'m) not)\\b",
            Pattern.CASE_INSENSITIVE);
    /** "Software Engineer (Backend) - Cairo" is named in the e-mail as "Software Engineer". */
    private static final Pattern TITLE_TAIL = Pattern.compile("\\s*(?:[(\\[].*|\\s[-|–—/]\\s.*|,\\s.*)$");

    private final ChatGateway chat;
    private final SkillDictionary skills;
    private final JsonMapper json;
    private final int maxTokens;
    private final int maxPostingChars;

    public ColdEmailWriter(ChatGateway chat, SkillDictionary skills, JsonMapper json, int maxTokens,
            int maxPostingChars) {
        this.chat = chat;
        this.skills = skills;
        this.json = json;
        this.maxTokens = maxTokens;
        this.maxPostingChars = maxPostingChars;
    }

    public record JobInput(String title, String company, String text) {}

    /**
     * The person writing, from one of their one-page CVs (never the Main CV, which the web app does
     * not send).
     */
    public record Sender(String name, String headline, String summary, List<String> skills, List<String> highlights) {

        public Sender {
            skills = skills == null ? List.of() : List.copyOf(skills);
            highlights = highlights == null ? List.of() : List.copyOf(highlights);
        }

        String firstName() {
            if (name == null || name.isBlank()) {
                return null;
            }
            return name.strip().split("\\s+")[0];
        }
    }

    /** @param note what the company's own site says it does; null when nobody looked */
    public record CompanyInput(String note) {}

    public record Draft(String subject, String body, String model) {}

    /** @throws AiUnavailable when no real model wrote a draft that keeps the rules, with the reason */
    public Draft write(UUID userId, JobInput job, Sender sender, CompanyInput company) {
        List<Message> messages = new ArrayList<>(List.of(Message.system(SYSTEM),
                Message.user(prompt(job, sender, company))));
        for (int attempt = 1; attempt <= 2; attempt++) {
            ChatGateway.Reply reply;
            try {
                reply = chat.complete(new ChatGateway.Prompt(userId, PURPOSE, List.copyOf(messages), SCHEMA_NAME,
                        SCHEMA, maxTokens));
            } catch (DownstreamException e) {
                log.info("No cold e-mail for user={}: {}", userId, e.reason());
                throw AiUnavailable.because(e);
            }
            if (reply.fromMock()) {
                throw AiUnavailable.notSetUp();
            }
            String body = body(reply.content()).map(ColdEmailWriter::tidy).orElse(null);
            List<String> problems = body == null ? List.of("the answer was not one JSON object with a body")
                    : problems(body, job, sender, company);
            if (problems.isEmpty()) {
                return new Draft(subject(job), signed(body, sender), reply.model());
            }
            log.info("Cold e-mail draft {} rejected: {}", attempt, problems);
            messages.add(Message.assistant(reply.content() == null ? "" : reply.content()));
            messages.add(Message.user("Rewrite it. Problems: " + String.join("; ", problems)
                    + ". Reply with only the JSON object."));
        }
        throw AiUnavailable.noUse();
    }

    /** The subject names the role, so the reader knows what the mail is about before opening it. */
    public static String subject(JobInput job) {
        String role = role(job.title());
        return job.company() == null || job.company().isBlank() ? role + " role"
                : role + " role at " + job.company().strip();
    }

    /** The role as the e-mail names it: the posting's title without a team or place tail. */
    static String role(String title) {
        String t = title == null ? "" : title.strip();
        String core = TITLE_TAIL.matcher(t).replaceFirst("").strip();
        return core.isEmpty() ? t : core;
    }

    String prompt(JobInput job, Sender sender, CompanyInput company) {
        String text = job.text() == null ? "" : job.text();
        if (text.length() > maxPostingChars) {
            text = text.substring(0, maxPostingChars);
        }
        StringBuilder out = new StringBuilder("ROLE\n").append(role(job.title()));
        if (job.company() != null && !job.company().isBlank()) {
            out.append(" at ").append(job.company().strip());
        }
        out.append("\n\nPOSTING\n").append(text);
        if (company != null && company.note() != null && !company.note().isBlank()) {
            out.append("\n\nCOMPANY NOTE (from its own website)\n").append(company.note().strip());
        }
        out.append("\n\nCANDIDATE CV");
        if (sender.headline() != null && !sender.headline().isBlank()) {
            out.append("\nHeadline: ").append(sender.headline().strip());
        }
        out.append("\nSummary: ").append(blankAs(sender.summary(), "(none)"));
        out.append("\nSkills: ").append(sender.skills().isEmpty() ? "(none)" : String.join(", ", sender.skills()));
        out.append("\nHighlights:\n");
        sender.highlights().forEach(h -> out.append("- ").append(h).append('\n'));
        return withoutName(out.toString(), sender);
    }

    /** The name may stand in the summary or a highlight too. */
    private static String withoutName(String text, Sender sender) {
        String name = sender.name() == null ? "" : sender.name().strip();
        return name.length() < 3 ? text
                : Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(name) + "(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE
                        | Pattern.UNICODE_CASE).matcher(text).replaceAll("the candidate");
    }

    /** Why the draft may not be shown, one reason a line; empty when it keeps every rule. */
    List<String> problems(String body, JobInput job, Sender sender, CompanyInput company) {
        List<String> problems = new ArrayList<>();
        int words = body.split("\\s+").length;
        if (words < MIN_WORDS || words > MAX_WORDS) {
            problems.add("it has " + words + " words, keep it between " + MIN_WORDS + " and " + MAX_WORDS);
        }
        if (PLACEHOLDER.matcher(body).find()) {
            problems.add("it has a placeholder in square brackets");
        }
        if (LINK.matcher(body).find()) {
            problems.add("it has a link or web address");
        }
        if (HOURS.matcher(body).find()) {
            problems.add("it mentions part-time, full-time, hours, salary or availability");
        }
        if (OPEN_ASK.matcher(body).find()) {
            problems.add("it asks what opportunities there are instead of naming the role");
        }
        if (NEEDY.matcher(body).find()) {
            problems.add("it sounds needy");
        }
        String role = role(job.title()).toLowerCase(Locale.ROOT);
        if (!role.isEmpty() && !body.toLowerCase(Locale.ROOT).contains(role)) {
            problems.add("it does not name the role \"" + role(job.title()) + "\"");
        }
        String allowed = senderText(sender) + "\n" + job.title() + "\n" + blankAs(job.company(), "") + "\n"
                + (company == null ? "" : blankAs(company.note(), ""));
        for (Skill skill : skills.findIn(body)) {
            if (!skills.mentions(allowed, skill)) {
                problems.add("it names " + skill.canonical() + ", which the CV does not mention");
            }
        }
        Matcher numbers = NUMBER.matcher(body);
        while (numbers.find()) {
            if (!allowed.contains(numbers.group())) {
                problems.add("it states the number " + numbers.group() + ", which the CV does not");
            }
        }
        return problems;
    }

    private static String senderText(Sender sender) {
        StringBuilder text = new StringBuilder();
        for (String part : List.of(blankAs(sender.name(), ""), blankAs(sender.headline(), ""),
                blankAs(sender.summary(), ""))) {
            text.append(part).append('\n');
        }
        text.append(String.join(", ", sender.skills())).append('\n');
        sender.highlights().forEach(h -> text.append(h).append('\n'));
        return text.toString();
    }

    private Optional<String> body(String content) {
        Matcher m = JSON_OBJECT.matcher(content == null ? "" : content);
        if (!m.find()) {
            return Optional.empty();
        }
        try {
            JsonNode node = json.readTree(m.group());
            JsonNode body = node.path("body");
            return body.isString() && !body.asString().isBlank() ? Optional.of(body.asString()) : Optional.empty();
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }

    /** Line breaks kept, runs of spaces and blank lines folded, no dashes the model likes to add. */
    static String tidy(String body) {
        return body.replace("\r\n", "\n")
                .replaceAll("[ \\t]+", " ")
                .replaceAll(" ?\n ?", "\n")
                .replaceAll("\n{3,}", "\n\n")
                .replace(" — ", ", ")
                .replace("—", ", ")
                .strip();
    }

    /** Ends with the sender's first name. The model doesn't know it, so whatever stands under its closing line goes. */
    static String signed(String body, Sender sender) {
        String first = sender.firstName();
        if (first == null) {
            return body;
        }
        return CLOSING.matcher(body.strip()).replaceFirst("").stripTrailing() + "\n\nBest regards,\n" + first;
    }

    private static String blankAs(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.strip();
    }
}
