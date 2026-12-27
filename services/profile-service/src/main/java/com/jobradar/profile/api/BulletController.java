package com.jobradar.profile.api;

import com.jobradar.profile.application.BulletService;
import com.jobradar.profile.application.view.BulletView;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.starter.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/profiles/me/bullets")
@Tag(name = "Bullets", description = "CV bullets with stable IDs, drafts and their confirmation")
class BulletController {

    private final BulletService bullets;

    BulletController(BulletService bullets) {
        this.bullets = bullets;
    }

    @GetMapping
    public List<BulletView> list(CurrentUser user, @RequestParam(required = false) BulletStatus status,
            @RequestParam(required = false) BulletSection section) {
        return bullets.list(user.id(), status, section);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add a bullet (active immediately)")
    public BulletView create(CurrentUser user, @Valid @RequestBody BulletRequest request) {
        return bullets.create(user.id(), request.toInput());
    }

    @PostMapping("/batch")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add the lines of a CV at once (active immediately); ones already there are skipped")
    public List<BulletView> createAll(CurrentUser user, @Valid @RequestBody BulletsRequest request) {
        return bullets.createAll(user.id(), request.bullets().stream().map(BulletRequest::toInput).toList());
    }

    @GetMapping("/{id}")
    public BulletView get(CurrentUser user, @PathVariable UUID id) {
        return bullets.get(user.id(), id);
    }

    @PutMapping("/{id}")
    public BulletView update(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody BulletRequest request) {
        return bullets.update(user.id(), id, request.toInput());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(CurrentUser user, @PathVariable UUID id) {
        bullets.delete(user.id(), id);
    }

    @PostMapping("/{id}/archive")
    public BulletView archive(CurrentUser user, @PathVariable UUID id) {
        return bullets.archive(user.id(), id);
    }

    @PostMapping("/{id}/restore")
    public BulletView restore(CurrentUser user, @PathVariable UUID id) {
        return bullets.restore(user.id(), id);
    }

    @PutMapping("/order")
    @Operation(summary = "Reorder bullets: the listed ones take positions 0, 1, 2 …")
    public List<BulletView> reorder(CurrentUser user, @Valid @RequestBody IdsRequest request) {
        return bullets.reorder(user.id(), request.ids());
    }

    @PostMapping("/confirm")
    @Operation(summary = "Confirm drafts (from a PDF import or the agent): they become active")
    public List<BulletView> confirm(CurrentUser user, @Valid @RequestBody IdsRequest request) {
        return bullets.confirmDrafts(user.id(), request.ids());
    }

    @DeleteMapping("/drafts")
    @Operation(summary = "Discard the given drafts, or all drafts when no ids are given")
    public Map<String, Integer> discardDrafts(CurrentUser user, @RequestParam(required = false) List<UUID> ids) {
        return Map.of("discarded", bullets.discardDrafts(user.id(), ids));
    }
}
