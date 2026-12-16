package com.jobradar.profile.api;

import com.jobradar.profile.application.BaseCvService;
import com.jobradar.profile.application.view.BaseCvView;
import com.jobradar.starter.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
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
@RequestMapping("/profiles/me/base-cvs")
@Tag(name = "Base CVs", description = "Named, ordered selections of active bullets")
class BaseCvController {

    private final BaseCvService baseCvs;

    BaseCvController(BaseCvService baseCvs) {
        this.baseCvs = baseCvs;
    }

    @GetMapping
    public List<BaseCvView> list(CurrentUser user) {
        return baseCvs.list(user.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BaseCvView create(CurrentUser user, @Valid @RequestBody BaseCvRequest request) {
        return baseCvs.create(user.id(), request.name(), request.bulletIds());
    }

    @GetMapping("/{id}")
    public BaseCvView get(CurrentUser user, @PathVariable UUID id) {
        return baseCvs.get(user.id(), id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Rename a base CV")
    public BaseCvView rename(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody NameRequest request) {
        return baseCvs.rename(user.id(), id, request.name());
    }

    @PutMapping("/{id}/bullets")
    @Operation(summary = "Set the base CV's bullets and their order")
    public BaseCvView setBullets(CurrentUser user, @PathVariable UUID id,
            @Valid @RequestBody BulletIdsRequest request) {
        return baseCvs.setBullets(user.id(), id, request.bulletIds());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(CurrentUser user, @PathVariable UUID id) {
        baseCvs.delete(user.id(), id);
    }
}
