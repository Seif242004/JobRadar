package com.jobradar.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.jobradar.notification.TestClock;
import com.jobradar.notification.application.port.NotificationRepository;
import com.jobradar.notification.application.view.NotificationPage;
import com.jobradar.notification.domain.Notification;
import com.jobradar.notification.domain.NotificationDraft;
import com.jobradar.notification.domain.NotificationKind;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class NotificationQueryServiceTest {

    static final UUID USER = UUID.randomUUID();

    final TestClock clock = TestClock.at("2026-12-16T10:00:00Z");
    final NotificationRepository notifications = mock(NotificationRepository.class);
    final NotificationQueryService service = new NotificationQueryService(notifications, clock);

    @Test
    void aFullPageCarriesACursorToTheNextOne() {
        List<Notification> rows = IntStream.range(0, 3).mapToObj(i -> notification()).toList();
        given(notifications.findPage(USER, false, null, 3)).willReturn(rows);
        given(notifications.countUnread(USER)).willReturn(7L);

        NotificationPage page = service.page(USER, false, null, 2);

        assertThat(page.items()).hasSize(2);
        assertThat(page.unreadCount()).isEqualTo(7);
        assertThat(CursorPage.decode(page.nextCursor())).isEqualTo(rows.get(1).id().toString());
    }

    @Test
    void theCursorPagesOnFromTheLastId() {
        UUID last = UUID.randomUUID();
        given(notifications.findPage(eq(USER), eq(true), eq(last), anyInt())).willReturn(List.of(notification()));

        NotificationPage page = service.page(USER, true, CursorPage.encode(last.toString()), 20);

        assertThat(page.items()).hasSize(1);
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void aForeignCursorIsABadRequest() {
        assertThatThrownBy(() -> service.page(USER, false, CursorPage.encode("nope"), 20))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void markReadStampsTheTime() {
        Notification n = notification();
        given(notifications.findByIdAndUserId(n.id(), USER)).willReturn(Optional.of(n));

        service.markRead(USER, n.id());

        assertThat(n.readAt()).isEqualTo(clock.instant());
    }

    @Test
    void someoneElsesNotificationIsNotFound() {
        given(notifications.findByIdAndUserId(org.mockito.ArgumentMatchers.any(), eq(USER))).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.markRead(USER, UUID.randomUUID()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private Notification notification() {
        return Notification.create(UUID.randomUUID(), USER, new NotificationDraft(NotificationKind.MATCH, "Hot match",
                "Fit 90", "/postings/1", null, null), true, clock.instant());
    }
}
