package com.jobradar.identity.api;

import com.jobradar.identity.api.dto.UpdateUserRequest;
import com.jobradar.identity.api.dto.UserResponse;
import com.jobradar.identity.application.AccountService;
import com.jobradar.starter.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own account; {@code me} is always the JWT subject. */
@RestController
@RequestMapping("/users/me")
public class UserController {

    static final String MERGE_PATCH_JSON = "application/merge-patch+json";

    private final AccountService accounts;

    public UserController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    public UserResponse me(CurrentUser user) {
        return UserResponse.from(accounts.get(user.id()));
    }

    @PatchMapping(consumes = {MERGE_PATCH_JSON, MediaType.APPLICATION_JSON_VALUE})
    public UserResponse update(CurrentUser user, @Valid @RequestBody UpdateUserRequest patch) {
        if (patch.displayName() == null) {
            return me(user);
        }
        return UserResponse.from(accounts.rename(user.id(), patch.displayName()));
    }

    /** Deletes the account; every service erases the user's data when {@code user.deleted} arrives. */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(CurrentUser user) {
        accounts.delete(user.id());
    }
}
