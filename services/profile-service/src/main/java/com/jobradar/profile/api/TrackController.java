package com.jobradar.profile.api;

import com.jobradar.profile.application.TrackService;
import com.jobradar.profile.application.view.TrackView;
import com.jobradar.starter.security.CurrentUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/profiles/me/tracks")
@Tag(name = "Tracks", description = "Several kinds of role searched in parallel, each with its own base CV")
class TrackController {

    private final TrackService tracks;

    TrackController(TrackService tracks) {
        this.tracks = tracks;
    }

    @GetMapping
    public List<TrackView> list(CurrentUser user) {
        return tracks.list(user.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TrackView create(CurrentUser user, @Valid @RequestBody TrackRequest request) {
        return tracks.create(user.id(), request.toValues());
    }

    @GetMapping("/{id}")
    public TrackView get(CurrentUser user, @PathVariable UUID id) {
        return tracks.get(user.id(), id);
    }

    @PutMapping("/{id}")
    public TrackView update(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody TrackRequest request) {
        return tracks.update(user.id(), id, request.toValues());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(CurrentUser user, @PathVariable UUID id) {
        tracks.delete(user.id(), id);
    }
}
