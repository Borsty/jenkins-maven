package io.jenkins.plugins.mavenstep;

import hudson.Util;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/** The result of one {@code maven} step. A class, because XStream cannot store records. */
@Restricted(NoExternalUse.class)
public class MavenReport {
    private final String command;
    private Status status = Status.SUCCESSFUL;
    private long millis;
    private String mavenVersion;
    private String javaVersion;
    private String groupId;
    private String artifactId;
    private String version;
    private final List<MavenModule> modules = new ArrayList<>();
    private final List<BuildFailure> failures = new ArrayList<>();

    MavenReport(String command) {
        this.command = command;
    }

    void setTools(String maven, String java) {
        mavenVersion = maven;
        javaVersion = java;
    }

    void setProject(String group, String artifact, String projectVersion) {
        groupId = group;
        artifactId = artifact;
        version = projectVersion;
    }

    void finish(Status result, long duration) {
        status = result;
        millis = duration;
    }

    void addModule(MavenModule module) {
        modules.add(module);
    }

    Optional<MavenModule> findModule(String id) {
        return modules.stream().filter(module -> module.getId().equals(id)).findFirst();
    }

    void addFailure(BuildFailure failure) {
        failures.add(failure);
    }

    public String getCommand() {
        return command;
    }

    public Status getStatus() {
        return status;
    }

    long getMillis() {
        return millis;
    }

    public String getDuration() {
        return Util.getTimeSpanString(millis);
    }

    public String getMavenVersion() {
        return mavenVersion;
    }

    public String getJavaVersion() {
        return javaVersion;
    }

    String getGroupId() {
        return groupId;
    }

    String getArtifactId() {
        return artifactId;
    }

    public String getVersion() {
        return version;
    }

    /** The project and its version; {@code null} if Maven could not read it. */
    public String getProject() {
        return artifactId == null ? null : artifactId + " " + version;
    }

    public List<MavenModule> getModules() {
        return modules;
    }

    public List<BuildFailure> getFailures() {
        return failures;
    }

    public TestCounts getTests() {
        TestCounts sum = new TestCounts();
        modules.forEach(module -> sum.add(module.getTests()));
        return sum;
    }

    /** Length of the bar of a module, compared to the slowest one. */
    public int percentOfSlowest(MavenModule module) {
        long slowest = modules.stream().mapToLong(MavenModule::getMillis).max().orElse(0);
        return slowest == 0 ? 0 : (int) (100 * module.getMillis() / slowest);
    }

    /** One line for the log and the error message of the step. */
    String summarize() {
        if (failures.isEmpty()) {
            return status.getLabel() + " in " + getDuration() + ", " + getTests();
        }
        BuildFailure first = failures.get(0);
        String reason = first.isCausedByTests() && getTests().getFailed() > 0
                ? getTests().getFailed() + " test(s) failed"
                : first.getSummary();
        return first.getTitle() + ": " + reason;
    }
}
