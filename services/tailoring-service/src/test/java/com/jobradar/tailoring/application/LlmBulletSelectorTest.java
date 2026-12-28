package com.jobradar.tailoring.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.LlmBulletSelector.Outcome;
import com.jobradar.tailoring.application.port.ChatGateway;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.domain.ats.AtsScorer;
import com.jobradar.tailoring.domain.ats.PostingKeywords;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.selection.HeadlineOptions;
import com.jobradar.tailoring.domain.selection.SelectionLimits;
import com.jobradar.tailoring.domain.selection.SelectionValidator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class LlmBulletSelectorTest {

    private final Profile profile = Fixtures.profile();
    private final PostingKeywords keywords = new AtsScorer(Fixtures.skills())
            .keywords(Fixtures.posting().title(), Fixtures.posting().description());
    private final HeadlineOptions headlines = HeadlineOptions.of(profile);
    private final Fakes.ScriptedChat chat = new Fakes.ScriptedChat();
    private final LlmBulletSelector selector = new LlmBulletSelector(chat,
            new SelectionValidator(SelectionLimits.defaults()), JsonMapper.builder().build(), 600, 6000);

    private Outcome select() {
        return selector.select(profile, Fixtures.posting(), keywords, profile.baseCv(Fixtures.BACKEND_CV), headlines);
    }

    /** The short reference the prompt gave the line containing {@code text}. */
    private static String ref(ChatGateway.Prompt prompt, String text) {
        Matcher m = Pattern.compile("\\[([bh]\\d+)][^\\n]*" + Pattern.quote(text)).matcher(prompt.messages().get(1).content());
        assertThat(m.find()).as("a reference for %s", text).isTrue();
        return m.group(1);
    }

    private static String answer(ChatGateway.Prompt p, String headline, String... texts) {
        StringBuilder ids = new StringBuilder();
        for (String text : texts) {
            ids.append(ids.isEmpty() ? "" : ", ").append('"').append(ref(p, text)).append('"');
        }
        return "{\"bulletIds\": [" + ids + "], \"headlineId\": " + (headline == null ? "null" : '"' + ref(p, headline) + '"')
                + "}";
    }

    @Test
    void referencesAreResolvedToTheProfilesBulletsInTheModelsOrder() {
        chat.reply(p -> answer(p, "Backend developer focused", "Containerised four services", "Built Spring Boot REST",
                "Languages: Java"));

        Outcome outcome = select();

        assertThat(outcome).isInstanceOfSatisfying(Outcome.Chosen.class, chosen -> {
            assertThat(chosen.bulletIds()).containsExactly(Fixtures.E2, Fixtures.E1, Fixtures.S1);
            assertThat(chosen.headline()).map(HeadlineOptions.Option::bulletId).contains(Fixtures.O1);
            assertThat(chosen.model()).isEqualTo("test-model");
            assertThat(chosen.attempts()).isEqualTo(1);
        });
    }

    @Test
    void nothingIsSentForAUserWhoHasNotAgreed() {
        Profile quiet = new Profile(profile.userId(), profile.header(), profile.bullets(), profile.baseCvs(), profile.tracks());

        Outcome outcome = selector.select(quiet, Fixtures.posting(), keywords, Optional.empty(), headlines);

        assertThat(outcome).isEqualTo(new Outcome.Unusable("llm:not-agreed"));
        assertThat(chat.prompts).isEmpty();
    }

    @Test
    void thePromptAsksForReferencesOnlyWithAJsonSchemaAndListsOnlyConfirmedBullets() {
        chat.reply(p -> answer(p, null, "Built Spring Boot REST", "Containerised", "Wrote integration tests"));

        select();

        ChatGateway.Prompt prompt = chat.prompts.getFirst();
        assertThat(prompt.userId()).isEqualTo(Fixtures.USER);
        assertThat(prompt.purpose()).isEqualTo("tailor");
        assertThat(prompt.schemaName()).isEqualTo("cv_selection");
        assertThat(prompt.schema()).containsKey("properties");
        assertThat(prompt.messages().getFirst().role()).isEqualTo("system");
        assertThat(prompt.messages().getFirst().content()).contains("Never write, rephrase");
        String user = prompt.messages().get(1).content();
        assertThat(user).contains("Backend Engineering Intern at Initech", "Keywords: ", "(base CV) Built Spring Boot",
                "HEADLINES");
        // A draft is never offered, so it can never be chosen; the headline line is not offered as a bullet.
        assertThat(user).doesNotContain("Led a team of 50 engineers");
        assertThat(user.substring(0, user.indexOf("HEADLINES"))).doesNotContain("Backend developer focused");
        // No UUIDs: references only.
        assertThat(user).doesNotContain(Fixtures.E1.toString());
    }

    @Test
    void aLongPostingIsCutToTheConfiguredLength() {
        LlmBulletSelector shortPrompts = new LlmBulletSelector(chat, new SelectionValidator(SelectionLimits.defaults()),
                JsonMapper.builder().build(), 600, 20);
        chat.reply("{}");
        chat.reply("{}");
        shortPrompts.select(profile, Fixtures.posting(), keywords, Optional.empty(), headlines);
        assertThat(chat.prompts.getFirst().messages().get(1).content())
                .contains(Fixtures.posting().description().substring(0, 20) + "\n")
                .doesNotContain(Fixtures.posting().description().substring(0, 21));
    }

    @Test
    void aRejectedAnswerIsRetriedOnceWithTheProblemsInTheModelsOwnReferences() {
        chat.reply(p -> answer(p, null, "Built Spring Boot REST", "Built Spring Boot REST", "Containerised"))
                .reply(p -> answer(p, null, "Built Spring Boot REST", "Containerised", "Wrote integration tests"));

        Outcome outcome = select();

        assertThat(outcome).isInstanceOfSatisfying(Outcome.Chosen.class, chosen -> {
            assertThat(chosen.bulletIds()).containsExactly(Fixtures.E1, Fixtures.E2, Fixtures.E3);
            assertThat(chosen.attempts()).isEqualTo(2);
        });
        List<ChatGateway.Message> retry = chat.prompts.get(1).messages();
        assertThat(retry).hasSize(4);
        assertThat(retry.get(2).role()).isEqualTo("assistant");
        String e1 = ref(chat.prompts.getFirst(), "Built Spring Boot REST");
        assertThat(retry.get(3).content()).contains("Your answer was rejected", "bullet " + e1 + " was selected twice")
                .doesNotContain(Fixtures.E1.toString());
    }

    @Test
    void unknownReferencesAndInventedUuidsAreRejected() {
        chat.reply("{\"bulletIds\": [\"b1\", \"b99\", \"b2\", \"b3\"], \"headlineId\": null}")
                .reply("{\"bulletIds\": [\"" + Fixtures.DRAFT + "\", \"b1\", \"b2\", \"b3\"], \"headlineId\": \"h9\"}");

        Outcome outcome = select();

        assertThat(outcome).isEqualTo(new Outcome.Unusable("llm:invalid-output"));
        assertThat(chat.prompts.get(1).messages().get(3).content())
                .contains("b99 is not one of the listed bullet references");
    }

    @Test
    void twoUnusableRepliesHandOverToTheFallback() {
        chat.reply("Sure! Here are the best bullets: b1, b2").reply("```json\n{\"bulletIds\": \"b1\"}\n```");
        assertThat(select()).isEqualTo(new Outcome.Unusable("llm:invalid-output"));
        assertThat(chat.prompts).hasSize(2);
    }

    @Test
    void anUnavailableGatewayIsNotRetried() {
        chat.fail(new DownstreamException("llm-gateway", DownstreamException.BUDGET_EXHAUSTED, "spent"));
        assertThat(select()).isEqualTo(new Outcome.Unusable("llm:budget-exhausted"));
        assertThat(chat.prompts).hasSize(1);
    }

    @Test
    void aProfileWithoutConfirmedBulletsNeverCallsTheModel() {
        Profile empty = new Profile(Fixtures.USER, Fixtures.header(), List.of(), List.of(), List.of(), true);
        assertThat(selector.select(empty, Fixtures.posting(), keywords, Optional.empty(), HeadlineOptions.of(empty)))
                .isEqualTo(new Outcome.Unusable("no-bullets"));
        assertThat(chat.prompts).isEmpty();
    }

    // Ported from v1 BulletSelectorTests: the parser is lenient about wrapping, strict about content.

    private LlmBulletSelector.Answer parse(String reply) {
        return selector.parse(reply, LlmBulletSelector.Catalog.of(profile, headlines));
    }

    @Test
    void parsesPlainJson() {
        LlmBulletSelector.Answer answer = parse("{\"bulletIds\": [\"b1\", \"b2\"], \"headlineId\": \"h1\"}");
        assertThat(answer.problems()).isEmpty();
        assertThat(answer.bulletIds()).containsExactly(Fixtures.E1, Fixtures.E2);
        assertThat(answer.headline()).map(HeadlineOptions.Option::ref).contains(HeadlineOptions.HEADER);
    }

    @Test
    void parsesJsonInsideCodeFencesOrProseAndSnakeCaseKeys() {
        assertThat(parse("```json\n{\"bulletIds\": [\"B1\"], \"headlineId\": null}\n```").bulletIds())
                .containsExactly(Fixtures.E1);
        assertThat(parse("Here you go: {\"bullet_ids\": [\"[b2]\"], \"headline_id\": null} Hope it helps")
                .bulletIds()).containsExactly(Fixtures.E2);
    }

    @Test
    void rejectsRepliesThatAreNotTheObjectAskedFor() {
        assertThat(parse("").problems()).containsExactly("the reply was not the JSON object asked for");
        assertThat(parse(null).problems()).hasSize(1);
        assertThat(parse("{not json}").problems()).containsExactly("the reply was not valid JSON");
        assertThat(parse("{\"bulletIds\": \"b1\"}").problems()).containsExactly("bulletIds must be an array of references");
        assertThat(parse("{\"bulletIds\": [1, 2]}").problems()).hasSize(1);
        assertThat(parse("{\"bulletIds\": [\"b1\"], \"headlineId\": 3}").problems())
                .containsExactly("headlineId must be a reference string or null");
    }
}
