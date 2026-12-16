package com.jobradar.notification.api;

import jakarta.validation.constraints.Size;

/** PUT /channels/{id}: the web app sends the whole channel back; only the switch and an ntfy topic change. */
record ChannelUpdateRequest(@Size(max = 2048) String target, Boolean enabled) {}
