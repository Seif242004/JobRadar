package com.jobradar.profile.api;

import com.jobradar.profile.application.WatchlistService;
import com.jobradar.profile.application.view.WatchlistView;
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
@RequestMapping("/profiles/me/watchlist")
@Tag(name = "Watchlist", description = "Companies the user follows")
class WatchlistController {

    private final WatchlistService watchlist;

    WatchlistController(WatchlistService watchlist) {
        this.watchlist = watchlist;
    }

    @GetMapping
    public List<WatchlistView> list(CurrentUser user) {
        return watchlist.list(user.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WatchlistView add(CurrentUser user, @Valid @RequestBody WatchlistRequest request) {
        return watchlist.add(user.id(), request.companyName(), request.careersUrl(), request.notes());
    }

    @PutMapping("/{id}")
    public WatchlistView update(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody WatchlistRequest request) {
        return watchlist.update(user.id(), id, request.companyName(), request.careersUrl(), request.notes());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(CurrentUser user, @PathVariable UUID id) {
        watchlist.delete(user.id(), id);
    }
}
