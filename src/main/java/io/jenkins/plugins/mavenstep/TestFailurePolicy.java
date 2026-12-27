package io.jenkins.plugins.mavenstep;

import java.util.Arrays;
import java.util.Locale;

/** What failed tests do to the build. */
enum TestFailurePolicy {
    FAILURE,
    UNSTABLE;

    static TestFailurePolicy of(String value) {
        return Arrays.stream(values())
                .filter(policy -> policy.getValue().equals(value))
                .findFirst()
                .orElseThrow(() ->
                        new IllegalArgumentException("onTestFailure is failure or unstable, not \"" + value + "\""));
    }

    String getValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
