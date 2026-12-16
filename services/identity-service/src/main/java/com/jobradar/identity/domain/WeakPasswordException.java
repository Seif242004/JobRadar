package com.jobradar.identity.domain;

import java.util.List;

/** The chosen password breaks {@link PasswordPolicy}; {@link #violations()} says how, one line each. */
public class WeakPasswordException extends RuntimeException {

    private final List<String> violations;

    public WeakPasswordException(List<String> violations) {
        super("password does not meet the policy: " + String.join("; ", violations));
        this.violations = List.copyOf(violations);
    }

    public List<String> violations() {
        return violations;
    }
}
