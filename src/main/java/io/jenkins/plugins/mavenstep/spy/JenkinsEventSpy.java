package io.jenkins.plugins.mavenstep.spy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.inject.Named;
import javax.inject.Singleton;
import org.apache.maven.eventspy.AbstractEventSpy;
import org.apache.maven.execution.ExecutionEvent;
import org.apache.maven.execution.MavenExecutionResult;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.lifecycle.LifecycleExecutionException;
import org.apache.maven.plugin.AbstractMojoExecutionException;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.PluginParameterExpressionEvaluator;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

/**
 * Runs inside Maven and tells Jenkins what the build does, one JSON object per line.
 * Compiled for Java 8 and without any library that Maven does not have.
 */
@Named("jenkins-maven-step")
@Singleton
public class JenkinsEventSpy extends AbstractEventSpy {
    /** The file the events go to. */
    static final String FILE_VARIABLE = "JENKINS_MAVEN_EVENTS";

    private final Map<Object, Long> starts = Collections.synchronizedMap(new IdentityHashMap<Object, Long>());
    private EventWriter writer;

    @Override
    public void init(Context context) {
        String file = System.getenv(FILE_VARIABLE);
        if (file != null && !file.isEmpty()) {
            writer = new EventWriter(file);
        }
    }

    @Override
    public void onEvent(Object event) {
        if (writer == null) {
            return;
        }
        try {
            if (event instanceof ExecutionEvent) {
                onExecution((ExecutionEvent) event);
            } else if (event instanceof MavenExecutionResult) {
                onResult((MavenExecutionResult) event);
            }
        } catch (Exception | LinkageError e) {
            // Reporting must never break the build
            System.err.println("[WARNING] Jenkins cannot report a Maven event: " + e);
        }
    }

    private void onExecution(ExecutionEvent event) throws Exception {
        switch (event.getType()) {
            case SessionStarted:
                onSession(event.getSession());
                break;
            case ProjectStarted:
                starts.put(event.getProject(), System.currentTimeMillis());
                break;
            case ProjectSucceeded:
                onModule(event.getProject(), "SUCCESSFUL");
                break;
            case ProjectFailed:
                onModule(event.getProject(), "FAILED");
                break;
            case MojoStarted:
                starts.put(event.getMojoExecution(), System.currentTimeMillis());
                break;
            case MojoSucceeded:
                onMojo(event, "SUCCESSFUL");
                break;
            case MojoFailed:
                onMojo(event, "FAILED");
                break;
            default:
        }
    }

    private void onSession(MavenSession session) throws Exception {
        MavenProject root = session.getTopLevelProject();
        List<String> modules = new ArrayList<>();
        for (MavenProject project : session.getProjects()) {
            modules.add(id(project));
        }
        writer.write(
                "type", "session",
                "maven", session.getSystemProperties().getProperty("maven.version"),
                "java", System.getProperty("java.version"),
                "groupId", root.getGroupId(),
                "artifactId", root.getArtifactId(),
                "version", root.getVersion(),
                "modules", modules);
    }

    private void onModule(MavenProject project, String status) throws Exception {
        writer.write("type", "module", "module", id(project), "status", status, "millis", millisSince(project));
    }

    private void onMojo(ExecutionEvent event, String status) throws Exception {
        MojoExecution mojo = event.getMojoExecution();
        Long start = starts.get(mojo);
        writer.write(
                "type", "mojo",
                "module", id(event.getProject()),
                "plugin", mojo.getArtifactId(),
                "goal", mojo.getGoal(),
                "execution", mojo.getExecutionId(),
                "status", status,
                "start", start,
                "millis", millisSince(mojo),
                "reports", reportsDirectory(event),
                "message", event.getException() == null ? null : describe(event.getException()));
    }

    /** Failures outside of a plugin, such as a broken POM or a dependency that does not exist. */
    private void onResult(MavenExecutionResult result) throws Exception {
        for (Throwable error : result.getExceptions()) {
            boolean reportedByMojo = error instanceof LifecycleExecutionException
                    && error.getCause() instanceof AbstractMojoExecutionException;
            if (!reportedByMojo) {
                MavenProject project = error instanceof LifecycleExecutionException
                        ? ((LifecycleExecutionException) error).getProject()
                        : null;
                writer.write(
                        "type", "error", "module", project == null ? null : id(project), "message", describe(error));
            }
        }
    }

    private Long millisSince(Object started) {
        Long start = starts.remove(started);
        return start == null ? 0 : System.currentTimeMillis() - start;
    }

    /** Where Surefire or Failsafe writes the XML reports; {@code null} for other plugins. */
    private static String reportsDirectory(ExecutionEvent event) {
        MojoExecution mojo = event.getMojoExecution();
        boolean surefire = mojo.getArtifactId().equals("maven-surefire-plugin")
                && mojo.getGoal().equals("test");
        boolean failsafe = mojo.getArtifactId().equals("maven-failsafe-plugin")
                && mojo.getGoal().equals("integration-test");
        if (!surefire && !failsafe) {
            return null;
        }
        String configured = configuredDirectory(event.getSession(), mojo);
        return configured == null
                ? event.getProject().getBuild().getDirectory() + (surefire ? "/surefire-reports" : "/failsafe-reports")
                : configured;
    }

    private static String configuredDirectory(MavenSession session, MojoExecution mojo) {
        try {
            Xpp3Dom configuration = mojo.getConfiguration();
            Xpp3Dom directory = configuration == null ? null : configuration.getChild("reportsDirectory");
            if (directory == null || directory.getValue() == null) {
                return null;
            }
            Object value = new PluginParameterExpressionEvaluator(session, mojo).evaluate(directory.getValue());
            return value == null ? null : value.toString();
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    /** The compiler plugin has its errors only in the long message. */
    private static String describe(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof AbstractMojoExecutionException) {
                String details = ((AbstractMojoExecutionException) t).getLongMessage();
                if (details != null && !details.trim().isEmpty()) {
                    return details;
                }
            }
        }
        return error.getMessage() == null ? error.toString() : error.getMessage();
    }

    private static String id(MavenProject project) {
        return project.getGroupId() + ":" + project.getArtifactId();
    }
}
