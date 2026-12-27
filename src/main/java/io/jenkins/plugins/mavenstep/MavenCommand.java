package io.jenkins.plugins.mavenstep;

import hudson.Util;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.jenkinsci.plugins.durabletask.BourneShellScript;
import org.jenkinsci.plugins.durabletask.DurableTask;
import org.jenkinsci.plugins.durabletask.WindowsBatchScript;

/** The command line of a build. */
class MavenCommand {
    private final String executable;
    private final List<String> internal;
    private final List<String> visible = new ArrayList<>();

    /** @param internal options the user did not ask for, left out of the log */
    MavenCommand(MavenStep step, String executable, List<String> internal) {
        this.executable = executable;
        this.internal = internal;
        visible.addAll(List.of(Util.tokenize(Util.fixNull(step.getGoals()))));
        if (!step.getProfiles().isEmpty()) {
            visible.add("-P" + String.join(",", step.getProfiles()));
        }
        step.getProperties().forEach((name, value) -> visible.add("-D" + name + "=" + value));
        if (step.testFailurePolicy() == TestFailurePolicy.UNSTABLE) {
            visible.add("-Dmaven.test.failure.ignore=true");
        }
    }

    DurableTask toTask(boolean unix) {
        List<String> all = new ArrayList<>(List.of(executable, "--batch-mode", "--no-transfer-progress"));
        all.addAll(internal);
        all.addAll(visible);
        if (unix) {
            return new BourneShellScript("#!/bin/sh\nexec "
                    + all.stream().map(MavenCommand::quoteForShell).collect(Collectors.joining(" ")) + "\n");
        }
        return new WindowsBatchScript("@echo off\r\ncall "
                + all.stream().map(MavenCommand::quoteForBatch).collect(Collectors.joining(" ")) + "\r\n");
    }

    static String quoteForShell(String argument) {
        return "'" + argument.replace("'", "'\\''") + "'";
    }

    static String quoteForBatch(String argument) {
        return '"' + argument.replace("%", "%%").replace("\"", "\"\"") + '"';
    }

    @Override
    public String toString() {
        return "mvn " + String.join(" ", visible);
    }
}
