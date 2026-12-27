package io.jenkins.plugins.mavenstep;

import hudson.Util;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/** A module of the build. */
@Restricted(NoExternalUse.class)
public class MavenModule {
    /** Maven does not reach the modules after a failed one. */
    private Status status = Status.SKIPPED;

    private final String id;
    private long millis;
    private final TestCounts tests = new TestCounts();

    MavenModule(String id) {
        this.id = id;
    }

    void finish(Status result, long duration) {
        status = result;
        millis = duration;
    }

    void addTests(TestCounts counts) {
        tests.add(counts);
        if (status == Status.SUCCESSFUL && counts.getFailed() > 0) {
            status = Status.UNSTABLE; // Maven was told to ignore them
        }
    }

    String getId() {
        return id;
    }

    public String getName() {
        return id.substring(id.indexOf(':') + 1);
    }

    public Status getStatus() {
        return status;
    }

    public long getMillis() {
        return millis;
    }

    public String getDuration() {
        return status == Status.SKIPPED ? "" : Util.getTimeSpanString(millis);
    }

    public TestCounts getTests() {
        return tests;
    }
}
