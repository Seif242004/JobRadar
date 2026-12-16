package com.jobradar.notification.api;

import com.jobradar.notification.application.PreferencesService;
import com.jobradar.notification.application.view.PreferencesView;
import com.jobradar.starter.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Quiet hours, time zone, apply-now threshold, daily push cap, digest time and per-channel switches. */
@RestController
@RequestMapping("/notifications/preferences")
class PreferencesController {

    private final PreferencesService preferences;

    PreferencesController(PreferencesService preferences) {
        this.preferences = preferences;
    }

    @GetMapping
    PreferencesView get(CurrentUser user) {
        return preferences.view(user.id(), user.email());
    }

    @PutMapping
    PreferencesView update(CurrentUser user, @Valid @RequestBody PreferencesRequest request) {
        return preferences.update(user.id(), user.email(), request.toChanges());
    }
}
