package com.jobradar.tailoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobradar.tailoring.application.ColdEmailWriter.CompanyInput;
import com.jobradar.tailoring.application.ColdEmailWriter.JobInput;
import com.jobradar.tailoring.application.ColdEmailWriter.Sender;
import com.jobradar.tailoring.application.port.ChatGateway;
import com.jobradar.tailoring.application.port.ChatGateway.Reply;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.domain.ats.SkillDictionary;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ColdEmailWriterTest {

    private final ChatGateway chat = mock(ChatGateway.class);
    private final SkillDictionary skills = SkillDictionary.of("Java", "Spring Boot | spring", "PostgreSQL | postgres",
            "Kubernetes | k8s", "React", "Python");
    private final ColdEmailWriter writer = new ColdEmailWriter(chat, skills, JsonMapper.builder().build(), 600, 6000);
    private final UUID user = UUID.randomUUID();

    // An invented sample sender.
    private final Sender sender = new Sender("Nour Adel", "Computer engineering student", "Builds web APIs.",
            List.of("Java", "Spring Boot", "PostgreSQL"),
            List.of("Wrote a Spring Boot API on PostgreSQL for 3 teams.", "Trained a CNN in Python."));
    private final JobInput job = new JobInput("Backend Engineer (Payments) - Cairo", "Acme",
            "Java, Spring Boot and PostgreSQL. Kubernetes a plus.");
    private final CompanyInput company = new CompanyInput("Acme builds payment software for shops in Egypt.");

    private static final String GOOD = """
            Hi Acme team,

            I'm a computer engineering student, and I would like to be considered for the Backend Engineer \
            position.

            I recently wrote a Spring Boot API on PostgreSQL that 3 teams use, and Java is the language I work in \
            every day. Payment software for shops in Egypt is the kind of product I want to build.

            My CV is attached. I would welcome a short call to see whether I could help your team.

            Best regards,
            Nour""";

    private void answer(String... bodies) {
        var stub = when(chat.complete(any()));
        for (String body : bodies) {
            stub = stub.thenReturn(new Reply("{\"body\": " + quote(body) + "}", "nvidia/nemotron", "nvidia"));
        }
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    @Test
    void aGoodDraftIsReturnedWithASubjectNamingTheRole() {
        answer(GOOD);

        var draft = writer.write(user, job, sender, company);

        assertThat(draft.subject()).isEqualTo("Backend Engineer role at Acme");
        assertThat(draft.body()).isEqualTo(GOOD);
        assertThat(draft.model()).isEqualTo("nvidia/nemotron");
    }

    @Test
    void aDraftBreakingTheRulesIsSentBackOnceWithTheProblems() {
        String bad = GOOD.replace("My CV is attached.", "I can work part-time, see https://example.org. I also use Kubernetes.");
        answer(bad, GOOD);

        var draft = writer.write(user, job, sender, company);

        assertThat(draft.body()).isEqualTo(GOOD);
        verify(chat, times(2)).complete(any());
        assertThat(writer.problems(bad, job, sender, company)).anyMatch(p -> p.contains("part-time"))
                .anyMatch(p -> p.contains("link")).anyMatch(p -> p.contains("Kubernetes"));
    }

    @Test
    void twoBadDraftsGiveNoDraftSoTheTemplateIsUsed() {
        answer("What opportunities do you have?", "What opportunities do you have?");

        gives(AiUnavailable.NO_USE, () -> writer.write(user, job, sender, company));
    }

    @Test
    void theOfflineMockAndAFailedCallGiveNoDraft() {
        when(chat.complete(any())).thenReturn(new Reply("{\"body\": \"x\"}", "mock", "mock"));
        gives(AiUnavailable.NOT_SET_UP, () -> writer.write(user, job, sender, company));

        when(chat.complete(any())).thenThrow(new DownstreamException("llm-gateway", "down", "down"));
        gives(AiUnavailable.BUSY, () -> writer.write(user, job, sender, company));
    }

    private static void gives(String reason, org.assertj.core.api.ThrowableAssert.ThrowingCallable ask) {
        assertThatThrownBy(ask).isInstanceOfSatisfying(AiUnavailable.class, e -> assertThat(e.reason()).isEqualTo(reason));
    }

    @Test
    void theRulesCatchNeedyWordsMissingRolesAndInventedNumbers() {
        String needy = GOOD.replace("I would like to be considered for the Backend Engineer position",
                "I am desperately looking for any position").replace("3 teams", "40 teams");

        assertThat(writer.problems(needy, job, sender, company))
                .anyMatch(p -> p.contains("needy"))
                .anyMatch(p -> p.contains("does not name the role"))
                .anyMatch(p -> p.contains("40"));
        assertThat(writer.problems(GOOD, job, sender, company)).isEmpty();
    }

    @Test
    void aMissingSignOffGetsTheFirstNameAndDashesBecomeCommas() {
        assertThat(ColdEmailWriter.signed("Hi team,\n\nThanks.", sender)).endsWith("Best regards,\nNour");
        assertThat(ColdEmailWriter.signed(GOOD, sender)).isEqualTo(GOOD);
        assertThat(ColdEmailWriter.tidy("Java — and Spring\n\n\n\nok")).isEqualTo("Java, and Spring\n\nok");
        assertThat(ColdEmailWriter.role("Software Engineer, Backend")).isEqualTo("Software Engineer");
        assertThat(ColdEmailWriter.subject(new JobInput("Data Analyst", " ", ""))).isEqualTo("Data Analyst role");
    }

    /** The model is never told the name, so it may leave a gap for it or make one up. */
    @Test
    void theNameIsAddedHereWhateverStandsUnderTheClosing() {
        String unsigned = GOOD.substring(0, GOOD.length() - "\nNour".length());
        for (String under : List.of("", "\n", "\nThe candidate", "\nJamie Doe\nComputer engineering student")) {
            assertThat(ColdEmailWriter.signed(unsigned + under, sender)).isEqualTo(GOOD);
        }
        assertThat(writer.problems(unsigned + "\n[Your Name]", job, sender, company)).anyMatch(p -> p.contains("placeholder"));
        assertThat(writer.problems(GOOD.replace("My CV", "Write to [contact hidden]. My CV"), job, sender, company))
                .anyMatch(p -> p.contains("placeholder"));
    }

    @Test
    void aNameInsideTheCvsOwnLinesIsNotSentEither() {
        Sender named = new Sender("Nour Adel", "Engineer", "NOUR ADEL builds web APIs.", List.of("Java"),
                List.of("Thesis of Nour Adel on search."));

        assertThat(writer.prompt(job, named, company)).doesNotContainIgnoringCase("nour adel")
                .contains("the candidate builds web APIs");
    }

    @Test
    void thePromptCarriesTheCvTheNoteAndTheRoleButNoMore() {
        String prompt = writer.prompt(job, sender, company);

        assertThat(prompt).contains("ROLE\nBackend Engineer at Acme").contains("COMPANY NOTE")
                .contains("Wrote a Spring Boot API").doesNotContain("Nour");
    }
}
