package io.jenkins.plugins.mavenstep;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/** Reads what the event spy wrote. */
class BuildEvents {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_LINES = 30;

    private final MavenReport report;
    private final UnaryOperator<String> cleaner;
    private final ArrayList<TestRun> testRuns = new ArrayList<>();

    /** @param cleaner removes secrets and the path of the workspace from messages */
    BuildEvents(MavenReport report, UnaryOperator<String> cleaner) {
        this.report = report;
        this.cleaner = cleaner;
    }

    void read(String events) throws IOException {
        for (String line : events.lines().toList()) {
            if (line.endsWith("}")) { // the last line is incomplete if Maven was killed
                read(JSON.readTree(line));
            }
        }
    }

    private void read(JsonNode event) {
        switch (event.path("type").asText()) {
            case "session" -> readSession(event);
            case "module" ->
                report.findModule(event.path("module").asText())
                        .ifPresent(module -> module.finish(
                                Status.valueOf(event.path("status").asText()),
                                event.path("millis").asLong()));
            case "mojo" -> readMojo(event);
            case "error" -> addFailure(event, null);
            default -> {
                // from a newer version of the spy
            }
        }
    }

    private void readSession(JsonNode event) {
        report.setTools(event.path("maven").asText(), event.path("java").asText());
        report.setProject(
                event.path("groupId").asText(),
                event.path("artifactId").asText(),
                event.path("version").asText());
        event.path("modules").forEach(id -> report.addModule(new MavenModule(id.asText())));
    }

    private void readMojo(JsonNode event) {
        if (event.hasNonNull("reports")) {
            testRuns.add(new TestRun(
                    event.path("module").asText(),
                    event.path("reports").asText(),
                    event.path("start").asLong()));
        }
        if (event.path("status").asText().equals("FAILED")) {
            String plugin = event.path("plugin").asText().replaceAll("^maven-|-maven-plugin$|-plugin$", "");
            addFailure(event, plugin + ":" + event.path("goal").asText());
        }
    }

    private void addFailure(JsonNode event, String plugin) {
        String module = event.hasNonNull("module")
                ? new MavenModule(event.path("module").asText()).getName()
                : null;
        String message = cleaner.apply(event.path("message").asText("No message"));
        report.addFailure(new BuildFailure(module, plugin, Text.lines(message, MAX_LINES)));
    }

    /** Where to look for test results. */
    List<TestRun> getTestRuns() {
        return testRuns;
    }
}
