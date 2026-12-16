package com.jobradar.tailoring.domain.selection;

import java.util.List;

/** Outcome of the no-invention validator: valid when there are no problems. */
public record ValidationResult(List<String> problems) {

    public ValidationResult {
        problems = List.copyOf(problems);
    }

    public static ValidationResult ok() {
        return new ValidationResult(List.of());
    }

    public boolean valid() {
        return problems.isEmpty();
    }

    /** One line for logs and for the retry prompt. */
    public String summary() {
        return String.join("; ", problems);
    }
}
