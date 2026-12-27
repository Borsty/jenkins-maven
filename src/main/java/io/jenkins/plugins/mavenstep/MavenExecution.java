package io.jenkins.plugins.mavenstep;

import hudson.AbortException;
import hudson.EnvVars;
import hudson.FilePath;
import hudson.Launcher;
import hudson.init.Terminator;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.slaves.WorkspaceList;
import hudson.util.DaemonThreadFactory;
import hudson.util.NamingThreadFactory;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jenkinsci.plugins.durabletask.Controller;
import org.jenkinsci.plugins.durabletask.DurableTask;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/**
 * Starts Maven detached from Jenkins and follows it, also across a restart of Jenkins or the agent connection.
 * Public because Jenkins calls the terminator by reflection.
 */
@Restricted(NoExternalUse.class)
public class MavenExecution extends StepExecution {
    private static final long serialVersionUID = 1L;
    private static final Logger LOGGER = Logger.getLogger(MavenExecution.class.getName());
    private static final Set<MavenExecution> ACTIVE = ConcurrentHashMap.newKeySet();
    private static final ExecutorService POOL = Executors.newCachedThreadPool(
            new NamingThreadFactory(new DaemonThreadFactory(), MavenExecution.class.getName()));

    private static final long MIN_PAUSE_MILLIS = 250;
    private static final long MAX_PAUSE_MILLIS = 2000;
    private static final long MAX_OUTAGE_MILLIS = TimeUnit.MINUTES.toMillis(30);
    private static final long MAX_STOP_MILLIS = TimeUnit.SECONDS.toMillis(15);
    private static final String EVENTS_FILE = "events.jsonl";

    private final MavenStep step;
    private String command;
    private String directory;
    private long started;
    private Controller process;
    private transient volatile boolean stopped;
    private transient volatile Future<?> worker;
    private transient BuildOutput output;

    MavenExecution(MavenStep step, StepContext context) {
        super(context);
        this.step = step;
    }

    @Override
    public boolean start() {
        startWorker();
        return false;
    }

    @Override
    public void onResume() {
        startWorker();
    }

    @Override
    public void stop(Throwable cause) {
        stopWorker();
        POOL.submit(() -> {
            try {
                killMaven();
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, "Cannot stop Maven", e);
            } finally {
                getContext().onFailure(cause);
            }
        });
    }

    /** Maven goes on; the step follows it again after the next start. */
    @Terminator
    public static void stopAllWorkers() {
        ACTIVE.forEach(MavenExecution::stopWorker);
    }

    private void startWorker() {
        ACTIVE.add(this);
        worker = POOL.submit(this::work);
    }

    private void stopWorker() {
        stopped = true;
        worker.cancel(true);
        ACTIVE.remove(this);
    }

    private void work() {
        try {
            Object result = runStep();
            if (!stopped) {
                getContext().onSuccess(result);
            }
        } catch (Exception e) {
            if (stopped) {
                LOGGER.log(Level.FINE, "After the step was stopped", e);
            } else {
                getContext().onFailure(e);
            }
        } finally {
            ACTIVE.remove(this);
        }
    }

    private Object runStep() throws Exception {
        Run<?, ?> run = getContext().get(Run.class);
        SettingsFiles settings = new SettingsFiles(step, run);
        List<String> secrets = settings.getSecrets();
        output = new BuildOutput(getContext().get(TaskListener.class).getLogger(), secrets);
        try {
            if (process == null) {
                launch(settings, secrets);
            } else {
                log("Jenkins restarted, following Maven again");
            }
            int exitCode = awaitExit();
            output.forceEol();
            BuildResult result = new BuildResult(step, getContext(), workingDirectory(), secrets);
            return result.publish(
                    command, exitCode, System.currentTimeMillis() - started, readEvents(), output.getErrors());
        } finally {
            if (!stopped) {
                cleanUp();
            }
        }
    }

    private void launch(SettingsFiles settings, List<String> secrets) throws Exception {
        FilePath workspace = getContext().get(FilePath.class);
        FilePath files = createDirectory(workspace);
        directory = files.getRemote();

        TaskListener listener = getContext().get(TaskListener.class);
        MavenTool tool = MavenTool.prepare(step, getContext());
        EnvVars environment = tool.getEnvironment();
        List<String> internal = new ArrayList<>(settings.writeTo(files, environment, listener));
        internal.addAll(
                new MavenExtension().withEvents().withSharing(getContext()).writeTo(files.child("extension")));
        internal.addAll(localRepository(step, workspace));
        environment.put("JENKINS_MAVEN_EVENTS", files.child(EVENTS_FILE).getRemote());

        MavenCommand maven = new MavenCommand(step, tool.getExecutable(), internal);
        command = Text.mask(maven.toString(), secrets);
        log(command + "  (" + tool.getExecutable() + ")");
        Launcher launcher = getContext().get(Launcher.class);
        DurableTask task = maven.toTask(launcher.isUnix());
        task.defaultCharset();
        started = System.currentTimeMillis();
        process = task.launch(environment, workspace, launcher, listener);
        getContext().saveState();
    }

    static List<String> localRepository(MavenStep step, FilePath workspace) {
        return step.getLocalRepository() == null
                ? List.of()
                : List.of("-Dmaven.repo.local="
                        + workspace.child(step.getLocalRepository()).getRemote());
    }

    /** For files that only this step uses. */
    static FilePath createDirectory(FilePath workspace) throws IOException, InterruptedException {
        workspace.mkdirs(); // does not exist yet if nothing was checked out
        FilePath temp = WorkspaceList.tempDir(workspace);
        if (temp == null) {
            throw new AbortException("No temporary directory next to the workspace " + workspace);
        }
        FilePath files = temp.child("maven-" + UUID.randomUUID());
        files.mkdirs();
        files.chmod(0700); // the settings contain passwords
        return files;
    }

    private int awaitExit() throws Exception {
        long pause = MIN_PAUSE_MILLIS;
        long lastAnswer = System.currentTimeMillis();
        while (true) {
            try {
                Integer exitCode = poll();
                lastAnswer = System.currentTimeMillis();
                if (exitCode != null) {
                    return exitCode;
                }
            } catch (IOException e) {
                if (System.currentTimeMillis() - lastAnswer > MAX_OUTAGE_MILLIS) {
                    throw e;
                }
                LOGGER.log(Level.FINE, "The agent does not answer, trying again", e);
            }
            Thread.sleep(pause);
            pause = Math.min(pause * 5 / 4, MAX_PAUSE_MILLIS);
        }
    }

    /** Copies new output to the log. Returns the exit code once Maven is done. */
    private Integer poll() throws IOException, InterruptedException {
        FilePath workspace = getContext().get(FilePath.class);
        if (workspace == null) {
            throw new IOException("The agent is not connected");
        }
        // The exit code first: what Maven wrote before it is then in the log for sure
        Integer exitCode = process.exitStatus(
                workspace, getContext().get(Launcher.class), getContext().get(TaskListener.class));
        if (process.writeLog(workspace, output)) {
            getContext().saveState(); // remembers how much of the output is in the log
        }
        return exitCode;
    }

    private void killMaven() throws Exception {
        FilePath workspace = getContext().get(FilePath.class);
        if (process == null || workspace == null) {
            return;
        }
        process.stop(workspace, getContext().get(Launcher.class));
        long deadline = System.currentTimeMillis() + MAX_STOP_MILLIS;
        while (poll() == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(MIN_PAUSE_MILLIS);
        }
        output.forceEol();
        cleanUp();
    }

    private FilePath workingDirectory() throws IOException, InterruptedException {
        return getContext().get(FilePath.class).child(directory);
    }

    private String readEvents() throws IOException, InterruptedException {
        FilePath events = workingDirectory().child(EVENTS_FILE);
        return events.exists() ? events.readToString() : "";
    }

    /** A failure here must not hide the result of the build. */
    private void cleanUp() {
        try {
            FilePath workspace = getContext().get(FilePath.class);
            if (workspace == null) {
                LOGGER.log(Level.WARNING, "The agent is gone, cannot delete {0}", directory);
                return;
            }
            if (process != null) {
                process.cleanup(workspace);
            }
            if (directory != null) {
                workspace.child(directory).deleteRecursive();
            }
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Cannot delete " + directory, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void log(String line) throws IOException, InterruptedException {
        getContext().get(TaskListener.class).getLogger().println("[Maven] " + line);
    }
}
