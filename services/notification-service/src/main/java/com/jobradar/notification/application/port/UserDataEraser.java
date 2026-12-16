package com.jobradar.notification.application.port;

import java.util.UUID;

/** Deletes every row of a user in every table of this service. */
public interface UserDataEraser {

    int erase(UUID userId);
}
