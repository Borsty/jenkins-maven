package io.jenkins.plugins.mavenstep;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** Test results of a module, on their way from the agent. */
class ModuleTests implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String module;
    private final TestCounts counts = new TestCounts();
    private final ArrayList<String> failures = new ArrayList<>();

    ModuleTests(String module) {
        this.module = module;
    }

    String getModule() {
        return module;
    }

    TestCounts getCounts() {
        return counts;
    }

    /** Failed tests like {@code CartTest.appliesVoucher:87  expected: <1> but was: <2>}. */
    List<String> getFailures() {
        return failures;
    }

    void addFailure(String description) {
        failures.add(description);
    }
}
