package com.jobradar.tailoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobradar.tailoring.application.LineRewriter.Kind;
import com.jobradar.tailoring.application.LineRewriter.Line;
import com.jobradar.tailoring.application.port.ChatGateway;
import com.jobradar.tailoring.application.port.ChatGateway.Reply;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.domain.ats.SkillDictionary;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

class LineRewriterTest {

    private final ChatGateway chat = mock(ChatGateway.class);
    private final SkillDictionary skills = SkillDictionary.of("Flutter", "Firebase", "Excel", "SAP");
    private final LineRewriter rewriter = new LineRewriter(chat, skills, JsonMapper.builder().build(), 400);
    private final UUID user = UUID.randomUUID();
    private final Line line = new Line(Kind.BULLET, "work on a mobile app in flutter with my team of 4",
            "Trainee, Orbit Trading");

    private static Reply reply(String... options) {
        return new Reply("{\"options\": [\"" + String.join("\", \"", options) + "\"]}", "nvidia/nemotron", "nvidia");
    }

    @Test
    void keepsTheWordingsThatStayWithTheFacts() {
        when(chat.complete(any())).thenReturn(reply("- Built a mobile app in Flutter with a team of 4.",
                "Built a Flutter app with Firebase in a team of 4", "Developed a mobile app in Flutter in a team of 4"));

        var out = rewriter.rewrite(user, line);

        assertThat(out.options()).containsExactly("Built a mobile app in Flutter with a team of 4",
                "Developed a mobile app in Flutter in a team of 4");
        assertThat(out.model()).isEqualTo("nvidia/nemotron");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Built a mobile app in Flutter used by 200 people",
        "Built a mobile app in Flutter and Firebase with a team of 4",
        "Led a team of 4 that built a mobile app in Flutter",
        "Built a mobile app in Flutter, improving how the team works",
        "Built a mobile app in Flutter for Vodafone with a team of 4",
        "I built a mobile app in Flutter with my team of 4",
        "Successfully built a mobile app in Flutter with a team of 4",
        "Built an app",
    })
    void throwsOutWhatTheLineDoesNotSay(String wording) {
        assertThat(rewriter.problems(wording, line)).isNotEmpty();
    }

    @Test
    void aWordOfTheirOwnMayStay() {
        Line led = new Line(Kind.BULLET, "Led 3 people and reduced the closing time by using SAP", null);
        assertThat(rewriter.problems("Led 3 people and reduced closing time with SAP", led)).isEmpty();
    }

    @Test
    void sendsOnlyTheLineAndItsTitle() {
        when(chat.complete(any())).thenReturn(reply("Built a mobile app in Flutter with a team of 4"));
        rewriter.rewrite(user, line);

        var sent = ArgumentCaptor.forClass(ChatGateway.Prompt.class);
        verify(chat).complete(sent.capture());
        assertThat(sent.getValue().messages().get(1).content()).isEqualTo(
                "UNDER: Trainee, Orbit Trading\nLINE: work on a mobile app in flutter with my team of 4");
    }

    @Test
    void asksOnceMoreThenGivesNothing() {
        when(chat.complete(any())).thenReturn(reply("Led the build of an app for 900 users")).thenReturn(
                new Reply("no", "nvidia/nemotron", "nvidia"));

        gives(AiUnavailable.NO_USE, () -> rewriter.rewrite(user, line));
        verify(chat, times(2)).complete(any());
    }

    @Test
    void theOfflineMockAndAGatewayThatIsDownGiveNothing() {
        when(chat.complete(any())).thenReturn(new Reply("{\"options\": [\"x\"]}", "mock", "mock"));
        gives(AiUnavailable.NOT_SET_UP, () -> rewriter.rewrite(user, line));
        when(chat.complete(any())).thenThrow(mock(DownstreamException.class));
        gives(AiUnavailable.BUSY, () -> rewriter.rewrite(user, line));
    }

    private static void gives(String reason, org.assertj.core.api.ThrowableAssert.ThrowingCallable ask) {
        assertThatThrownBy(ask).isInstanceOfSatisfying(AiUnavailable.class, e -> assertThat(e.reason()).isEqualTo(reason));
    }

    @Test
    void tidiesAWording() {
        assertThat(LineRewriter.tidy(" •  Counted stock — every  week. ")).isEqualTo("Counted stock, every week");
        assertThat(List.of(LineRewriter.tidy("Built it with etc..."))).containsExactly("Built it with etc...");
    }
}
