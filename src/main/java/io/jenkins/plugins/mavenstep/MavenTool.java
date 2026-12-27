package io.jenkins.plugins.mavenstep;

import hudson.AbortException;
import hudson.EnvVars;
import hudson.FilePath;
import hudson.Launcher;
import hudson.model.JDK;
import hudson.model.Node;
import hudson.model.TaskListener;
import hudson.tasks.Maven.MavenInstallation;
import java.util.Arrays;
import java.util.stream.Collectors;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.steps.StepContext;

/** Finds the Maven and the JDK for a step and installs them on the agent if needed. */
class MavenTool {
    private final MavenStep step;
    private final StepContext context;
    private final EnvVars environment;
    private String executable;

    private MavenTool(MavenStep step, StepContext context) throws Exception {
        this.step = step;
        this.context = context;
        environment = new EnvVars(context.get(EnvVars.class));
    }

    static MavenTool prepare(MavenStep step, StepContext context) throws Exception {
        MavenTool tool = new MavenTool(step, context);
        tool.useJdk();
        tool.executable = tool.findExecutable();
        return tool;
    }

    String getExecutable() {
        return executable;
    }

    EnvVars getEnvironment() {
        return environment;
    }

    private void useJdk() throws Exception {
        if (step.getJdk() == null) {
            return;
        }
        JDK jdk = Jenkins.get().getJDK(step.getJdk());
        if (jdk == null) {
            throw new AbortException("No JDK named \"" + step.getJdk() + "\" in Manage Jenkins » Tools");
        }
        EnvVars variables = new EnvVars();
        jdk.forNode(context.get(Node.class), context.get(TaskListener.class))
                .forEnvironment(environment)
                .buildEnvVars(variables);
        environment.overrideAll(variables);
    }

    /** The step wins, then the tools block, the wrapper of the project, the default and finally the PATH. */
    private String findExecutable() throws Exception {
        boolean unix = context.get(Launcher.class).isUnix();
        if (step.getMaven() != null) {
            return install(find(step.getMaven()));
        }
        String home = environment.get("MAVEN_HOME", environment.get("M2_HOME"));
        if (home != null) {
            return home + (unix ? "/bin/mvn" : "\\bin\\mvn.cmd");
        }
        FilePath wrapper = context.get(FilePath.class).child(unix ? "mvnw" : "mvnw.cmd");
        if (wrapper.exists()) {
            if (unix) {
                wrapper.chmod(0755);
            }
            return wrapper.getRemote();
        }
        if (MavenConfiguration.get().getMaven() != null) {
            return install(find(MavenConfiguration.get().getMaven()));
        }
        MavenInstallation[] installations = Choices.installations();
        return installations.length == 1 ? install(installations[0]) : unix ? "mvn" : "mvn.cmd";
    }

    private static MavenInstallation find(String name) throws AbortException {
        return Arrays.stream(Choices.installations())
                .filter(installation -> installation.getName().equals(name))
                .findFirst()
                .orElseThrow(() ->
                        new AbortException("No Maven named \"" + name + "\" in Manage Jenkins » Tools. There are: "
                                + Arrays.stream(Choices.installations())
                                        .map(MavenInstallation::getName)
                                        .collect(Collectors.joining(", ", "[", "]"))));
    }

    private String install(MavenInstallation installation) throws Exception {
        MavenInstallation installed = installation
                .forNode(context.get(Node.class), context.get(TaskListener.class))
                .forEnvironment(environment);
        String found = installed.getExecutable(context.get(Launcher.class));
        if (found == null) {
            throw new AbortException(
                    "Maven \"" + installation.getName() + "\" is not on this agent: " + installed.getHome());
        }
        EnvVars variables = new EnvVars();
        installed.buildEnvVars(variables);
        environment.overrideAll(variables);
        return found;
    }
}
