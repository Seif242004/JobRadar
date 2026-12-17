package com.jobradar.profile.api;

import com.jobradar.profile.application.CvPreferencesService;
import com.jobradar.profile.application.HeaderService;
import com.jobradar.profile.domain.CvPreferenceInference;
import com.jobradar.profile.application.OnboardingService;
import com.jobradar.profile.application.PreferencesService;
import com.jobradar.profile.application.ProfileQueryService;
import com.jobradar.profile.application.view.HeaderView;
import com.jobradar.profile.application.view.OnboardingView;
import com.jobradar.profile.application.view.PreferencesView;
import com.jobradar.profile.application.view.ProfileView;
import com.jobradar.starter.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/profiles/me")
@Tag(name = "Profile", description = "The caller's profile, preferences, header and onboarding")
class ProfileController {

    private final ProfileQueryService queries;
    private final PreferencesService preferences;
    private final HeaderService headers;
    private final OnboardingService onboarding;

    private final CvPreferencesService cvPreferences;

    ProfileController(ProfileQueryService queries, PreferencesService preferences, HeaderService headers,
            OnboardingService onboarding, CvPreferencesService cvPreferences) {
        this.cvPreferences = cvPreferences;
        this.queries = queries;
        this.preferences = preferences;
        this.headers = headers;
        this.onboarding = onboarding;
    }

    @GetMapping
    @Operation(summary = "The full profile, with every bullet and its status")
    public ProfileView get(CurrentUser user) {
        return queries.forOwner(user.id());
    }

    @PutMapping("/preferences")
    @Operation(summary = "Replace the search preferences")
    public PreferencesView replacePreferences(CurrentUser user, @Valid @RequestBody PreferencesRequest request) {
        return preferences.replace(user.id(), request.toValues());
    }

    @PatchMapping(path = "/preferences",
            consumes = {MediaType.APPLICATION_JSON_VALUE, "application/merge-patch+json"})
    @Operation(summary = "Change some search preferences (JSON Merge Patch)")
    public PreferencesView patchPreferences(CurrentUser user, @Valid @RequestBody PreferencesRequest request) {
        return preferences.patch(user.id(), request.toPatch());
    }

    @GetMapping("/preferences/from-cv")
    @Operation(summary = "Search preferences worked out from the CV: roles from its skills, levels and job "
            + "types from whether its education is finished. Reads only; nothing is saved")
    public CvPreferenceInference.Result preferencesFromCv(CurrentUser user) {
        return cvPreferences.suggest(user.id());
    }

    @PutMapping("/header")
    @Operation(summary = "Replace the CV header")
    public HeaderView replaceHeader(CurrentUser user, @Valid @RequestBody HeaderRequest request) {
        return headers.replace(user.id(), request.toValues());
    }

    @GetMapping("/onboarding")
    @Operation(summary = "Which onboarding steps are done")
    public OnboardingView onboarding(CurrentUser user) {
        return onboarding.status(user.id());
    }

    @PostMapping("/onboarding/complete")
    @Operation(summary = "Finish onboarding; 409 while steps are open")
    public OnboardingView completeOnboarding(CurrentUser user) {
        return onboarding.complete(user.id());
    }
}
