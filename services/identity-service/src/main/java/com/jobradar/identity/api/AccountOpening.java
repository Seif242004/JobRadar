package com.jobradar.identity.api;

import com.jobradar.identity.api.dto.UserResponse;
import com.jobradar.identity.application.AccountService;
import com.jobradar.starter.web.OpeningPart;
import java.util.Map;
import org.springframework.stereotype.Component;

/** {@code GET /users/me} as part of opening the app. */
@Component
class AccountOpening implements OpeningPart {

    private final AccountService accounts;

    AccountOpening(AccountService accounts) {
        this.accounts = accounts;
    }

    @Override
    public String name() {
        return "me";
    }

    @Override
    public Map<String, Object> read(Request request) {
        return Map.of("me", UserResponse.from(accounts.get(request.userId())));
    }
}
