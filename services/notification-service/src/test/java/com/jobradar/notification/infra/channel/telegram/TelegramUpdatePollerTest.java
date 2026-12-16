package com.jobradar.notification.infra.channel.telegram;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import com.jobradar.notification.application.ChannelException;
import com.jobradar.notification.application.TelegramBindingService;
import java.util.List;
import org.junit.jupiter.api.Test;

class TelegramUpdatePollerTest {

    final TelegramApi api = mock(TelegramApi.class);
    final TelegramBindingService bindings = mock(TelegramBindingService.class);
    final TelegramUpdatePoller poller = new TelegramUpdatePoller(api, bindings);

    @Test
    void handsEachMessageToTheBindingFlowAndMovesTheOffsetOn() throws Exception {
        given(api.getUpdates(eq(0L), anyInt())).willReturn(new TelegramApi.Updates(6,
                List.of(new TelegramApi.IncomingMessage(4, 1, "/start a"), new TelegramApi.IncomingMessage(5, 2, "/start b"))));
        given(bindings.onMessage(1, "/start a")).willThrow(new IllegalStateException("db down"));
        given(api.getUpdates(eq(6L), anyInt())).willReturn(new TelegramApi.Updates(6, List.of()));

        poller.pollOnce();
        poller.pollOnce();

        then(bindings).should().onMessage(2, "/start b");
        then(api).should().getUpdates(eq(6L), anyInt());
    }

    @Test
    void aFailedPollKeepsTheOffset() throws Exception {
        given(api.getUpdates(eq(0L), anyInt())).willThrow(ChannelException.transientFailure("timeout"));

        poller.pollOnce();
        poller.pollOnce();

        then(api).should(org.mockito.Mockito.times(2)).getUpdates(eq(0L), anyInt());
        then(bindings).should(org.mockito.Mockito.never()).onMessage(org.mockito.ArgumentMatchers.anyLong(), anyString());
    }
}
