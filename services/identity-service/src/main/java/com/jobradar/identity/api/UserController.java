package com.jobradar.identity.api;

import com.jobradar.identity.api.dto.ChangePasswordRequest;
import com.jobradar.identity.api.dto.TokenResponse;
import com.jobradar.identity.api.dto.UpdateUserRequest;
import com.jobradar.identity.api.dto.UserResponse;
import com.jobradar.identity.application.AccountService;
import com.jobradar.identity.application.AuthService;
import com.jobradar.starter.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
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
    private final AuthService auth;

    public UserController(AccountService accounts, AuthService auth) {
        this.accounts = accounts;
        this.auth = auth;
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

    /**
     * Changes the password. Every other session is signed out; the response carries a fresh token pair
     * for this device.
     */
    @PostMapping("/password")
    public ResponseEntity<TokenResponse> changePassword(CurrentUser user,
            @Valid @RequestBody ChangePasswordRequest request) {
        TokenResponse tokens = TokenResponse.from(
                auth.changePassword(user.id(), request.currentPassword(), request.newPassword()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tokens);
    }

    /** Signs out every other device; the response carries a fresh token pair for this one. */
    @PostMapping("/sign-out-others")
    public ResponseEntity<TokenResponse> signOutOthers(CurrentUser user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(TokenResponse.from(auth.signOutOthers(user.id())));
    }

    /** Deletes the account; every service erases the user's data when {@code user.deleted} arrives. */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(CurrentUser user) {
        accounts.delete(user.id());
    }
}
