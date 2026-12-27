package io.jenkins.plugins.mavenstep;

import hudson.EnvVars;
import hudson.FilePath;
import hudson.Launcher;
import hudson.console.ConsoleLogFilter;
import hudson.console.LineTransformationOutputStream;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.util.Secret;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.jenkinsci.plugins.workflow.steps.BodyExecutionCallback;
import org.jenkinsci.plugins.workflow.steps.BodyInvoker;
import org.jenkinsci.plugins.workflow.steps.EnvironmentExpander;
import org.jenkinsci.plugins.workflow.steps.GeneralNonBlockingStepExecution;
import org.jenkinsci.plugins.workflow.steps.StepContext;

/** Runs the block of {@code mavenEnv} and deletes the settings afterwards. */
class MavenEnvExecution extends GeneralNonBlockingStepExecution {
    private static final long serialVersionUID = 1L;

    private final MavenEnvStep step;

    MavenEnvExecution(MavenEnvStep step, StepContext context) {
        super(context);
        this.step = step;
    }

    @Override
    public boolean start() {
        run(this::startBody);
        return false;
    }

    private void startBody() throws Exception {
        MavenStep maven = step.toMavenStep();
        SettingsFiles settings = new SettingsFiles(maven, getContext().get(Run.class));
        MavenTool tool = MavenTool.prepare(maven, getContext());
        EnvVars environment = tool.getEnvironment();
        FilePath files = MavenExecution.createDirectory(getContext().get(FilePath.class));
        List<String> options = new ArrayList<>(
                settings.writeTo(files, environment, getContext().get(TaskListener.class)));
        options.addAll(new MavenExtension().withSharing(getContext()).writeTo(files.child("extension")));
        options.addAll(MavenExecution.localRepository(maven, getContext().get(FilePath.class)));

        Map<String, String> variables = changes(getContext().get(EnvVars.class), environment);
        boolean unix = getContext().get(Launcher.class).isUnix();
        String oldPath = environment.get("PATH", "");
        FilePath script = files.child("bin").child(unix ? "mvn" : "mvn.cmd");
        script.write(launcher(tool.getExecutable(), options, oldPath, unix), null);
        script.chmod(0700);
        variables.put("PATH", files.child("bin").getRemote() + (unix ? ":" : ";") + oldPath);
        List<Secret> secrets =
                settings.getSecrets().stream().map(Secret::fromString).toList();
        getContext()
                .newBodyInvoker()
                .withContexts(
                        EnvironmentExpander.merge(
                                getContext().get(EnvironmentExpander.class), EnvironmentExpander.constant(variables)),
                        BodyInvoker.mergeConsoleLogFilters(
                                getContext().get(ConsoleLogFilter.class), new Mask(List.copyOf(secrets))))
                .withCallback(new CleanUp(files.getRemote()))
                .start();
    }

    private static Map<String, String> changes(EnvVars before, EnvVars after) {
        Map<String, String> changes = new HashMap<>(after);
        changes.entrySet().removeIf(variable -> variable.getValue().equals(before.get(variable.getKey())));
        return changes;
    }

    /** A {@code mvn} that calls the chosen Maven with the settings. On the old path, it does not find itself. */
    private static String launcher(String executable, List<String> options, String oldPath, boolean unix) {
        List<String> command = new ArrayList<>(List.of(executable));
        command.addAll(options);
        return unix
                ? "#!/bin/sh\nPATH=" + MavenCommand.quoteForShell(oldPath) + "\nexec "
                        + join(command, MavenCommand::quoteForShell) + " \"$@\"\n"
                : "@echo off\r\nset \"PATH=" + oldPath.replace("%", "%%") + "\"\r\n"
                        + join(command, MavenCommand::quoteForBatch) + " %*\r\n";
    }

    private static String join(List<String> command, UnaryOperator<String> quote) {
        return command.stream().map(quote).collect(Collectors.joining(" "));
    }

    private static class CleanUp extends BodyExecutionCallback.TailCall {
        private static final long serialVersionUID = 1L;

        private final String directory;

        CleanUp(String directory) {
            this.directory = directory;
        }

        @Override
        protected void finished(StepContext context) throws Exception {
            FilePath workspace = context.get(FilePath.class);
            if (workspace != null) {
                workspace.child(directory).deleteRecursive();
            }
        }
    }

    private static class Mask extends ConsoleLogFilter implements Serializable {
        private static final long serialVersionUID = 1L;

        private final List<Secret> secrets;

        Mask(List<Secret> secrets) {
            this.secrets = secrets;
        }

        @Override
        public OutputStream decorateLogger(Run build, OutputStream logger) {
            List<String> values = secrets.stream().map(Secret::getPlainText).toList();
            return new LineTransformationOutputStream.Delegating(logger) {
                @Override
                protected void eol(byte[] bytes, int length) throws IOException {
                    String line = new String(bytes, 0, length, StandardCharsets.UTF_8);
                    out.write(Text.mask(line, values).getBytes(StandardCharsets.UTF_8));
                }
            };
        }
    }
}
