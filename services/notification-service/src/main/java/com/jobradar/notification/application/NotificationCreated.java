package com.jobradar.notification.application;

import com.jobradar.notification.application.view.NotificationView;
import java.util.UUID;

/**
 * Published in-process when a notification row is written. Its listener runs after the commit, so the
 * live stream and the channels never announce a notification that was rolled back.
 */
public record NotificationCreated(UUID userId, NotificationView notification, boolean hasDeliveries) {}
