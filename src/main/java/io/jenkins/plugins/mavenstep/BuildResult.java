package io.jenkins.plugins.mavenstep;

import hudson.AbortException;
import hudson.FilePath;
import hudson.Launcher;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.tasks.junit.JUnitResultArchiver;
import hudson.tasks.junit.pipeline.JUnitResultsStepExecution;
import hudson.tasks.test.PipelineTestDetails;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jenkinsci.plugins.workflow.actions.WarningAction;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.steps.StepContext;

/** Turns what a finished Maven left behind into the result of the step. */
class BuildResult {
    private static final int MAX_LINES = 20;

    private static final int COMMAND_NOT_FOUND = 127;

    private final MavenStep step;
    private final StepContext context;
    private final FilePath files;
    private final List<String> secrets;
    private final String workspace;

    /** @param files directory on the agent for temporary files */
    BuildResult(MavenStep step, StepContext context, FilePath files, List<String> secrets)
            throws IOException, InterruptedException {
        this.step = step;
        this.context = context;
        this.files = files;
        this.secrets = secrets;
        workspace = context.get(FilePath.class).getRemote();
    }

    /**
     * Adds everything to the build.
     *
     * @return what the pipeline gets as the return value of the step
     * @throws AbortException if the build failed
     */
    Map<String, Object> publish(String command, int exitCode, long millis, String events, String loggedErrors)
            throws Exception {
        MavenReport report = new MavenReport(command);
        BuildEvents reader = new BuildEvents(report, this::clean);
        reader.read(events);
        collectTests(report, reader.getTestRuns());
        if (exitCode != 0) {
            explainWithLog(report, exitCode, clean(loggedErrors));
        }
        report.finish(statusOf(exitCode, report), millis);
        MavenAction.add(context.get(Run.class), report);
        context.get(Run.class).save();
        applyStatus(report);
        return toMap(report);
    }

    private static Status statusOf(int exitCode, MavenReport report) {
        if (exitCode != 0) {
            return Status.FAILED;
        }
        return report.getTests().getFailed() > 0 ? Status.UNSTABLE : Status.SUCCESSFUL;
    }

    private String clean(String message) {
        return Text.mask(message, secrets).replace(workspace + "/", "").replace(workspace + "\\", "");
    }

    /** Before the first module, Maven explains some errors only in the log. */
    private static void explainWithLog(MavenReport report, int exitCode, String loggedErrors) {
        ArrayList<String> logged = Text.lines(loggedErrors, MAX_LINES);
        if (report.getFailures().isEmpty()) {
            report.addFailure(new BuildFailure(null, null, Text.lines(describe(exitCode), 1)));
        }
        BuildFailure first = report.getFailures().get(0);
        if (first.getPlugin() == null && first.getLines().size() < 2 && !logged.isEmpty()) {
            first.setLines(logged);
        }
    }

    private static String describe(int exitCode) {
        return exitCode == COMMAND_NOT_FOUND
                ? "There is no mvn on this agent; choose a Maven with the parameter maven or in Manage Jenkins » System"
                : "Maven ended with exit code " + exitCode;
    }

    private void collectTests(MavenReport report, List<TestRun> runs) throws Exception {
        if (runs.isEmpty()) {
            return;
        }
        FilePath target = files.child("tests");
        for (ModuleTests tests : target.act(new CollectTestReports(runs))) {
            report.findModule(tests.getModule()).ifPresent(module -> module.addTests(tests.getCounts()));
            explainFailure(report, tests);
        }
        if (report.getTests().getTotal() > 0) {
            publishToJUnit(target);
        }
    }

    /** Surefire itself only says "There are test failures". */
    private void explainFailure(MavenReport report, ModuleTests tests) {
        if (tests.getFailures().isEmpty()) {
            return;
        }
        String module = new MavenModule(tests.getModule()).getName();
        ArrayList<String> lines = Text.lines(clean(String.join("\n", tests.getFailures())), MAX_LINES);
        report.getFailures().stream()
                .filter(failure -> failure.isCausedByTests() && module.equals(failure.getModule()))
                .findFirst()
                .ifPresentOrElse(
                        failure -> failure.setLines(lines),
                        () -> report.addFailure(new BuildFailure(module, "surefire:test", lines)));
    }

    private void publishToJUnit(FilePath reports) throws Exception {
        JUnitResultArchiver.parseAndSummarize(
                new JUnitResultArchiver("*.xml"),
                pipelineDetails(context.get(FlowNode.class)),
                context.get(Run.class),
                reports,
                context.get(Launcher.class),
                context.get(TaskListener.class));
    }

    /** Lets Jenkins show the results at the stage and branch they belong to. */
    private static PipelineTestDetails pipelineDetails(FlowNode node) {
        List<FlowNode> enclosing = JUnitResultsStepExecution.getEnclosingStagesAndParallels(node);
        PipelineTestDetails details = new PipelineTestDetails();
        details.setNodeId(node.getId());
        details.setEnclosingBlocks(JUnitResultsStepExecution.getEnclosingBlockIds(enclosing));
        details.setEnclosingBlockNames(JUnitResultsStepExecution.getEnclosingBlockNames(enclosing));
        return details;
    }

    private void applyStatus(MavenReport report) throws Exception {
        String summary = report.summarize();
        if (report.getStatus() == Status.FAILED) {
            throw new AbortException(summary);
        }
        context.get(TaskListener.class).getLogger().println("[Maven] " + summary);
        if (report.getStatus() == Status.UNSTABLE && step.testFailurePolicy() == TestFailurePolicy.UNSTABLE) {
            context.get(Run.class).setResult(Result.UNSTABLE);
            context.get(FlowNode.class).addOrReplaceAction(new WarningAction(Result.UNSTABLE).withMessage(summary));
        }
    }

    private static Map<String, Object> toMap(MavenReport report) {
        TestCounts counts = report.getTests();
        Map<String, Object> tests = new HashMap<>();
        tests.put("total", counts.getTotal());
        tests.put("passed", counts.getPassed());
        tests.put("failed", counts.getFailed());
        tests.put("skipped", counts.getSkipped());
        Map<String, Object> result = new HashMap<>();
        result.put("groupId", report.getGroupId());
        result.put("artifactId", report.getArtifactId());
        result.put("version", report.getVersion());
        result.put("tests", tests);
        result.put("durationMillis", report.getMillis());
        return result;
    }
}
