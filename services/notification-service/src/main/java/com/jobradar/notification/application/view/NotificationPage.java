package com.jobradar.notification.application.view;

import java.util.List;

/** A page of notifications plus the unread count the bell shows, so the app needs one request. */
public record NotificationPage(List<NotificationView> items, String nextCursor, long unreadCount) {}
