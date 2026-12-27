package io.jenkins.plugins.mavenstep;

import hudson.model.Run;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import jenkins.model.RunAction2;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/** The <i>Maven</i> page of a build. */
@Restricted(NoExternalUse.class)
public class MavenAction implements RunAction2 {
    private final List<MavenReport> reports = new CopyOnWriteArrayList<>();
    private transient Run<?, ?> run;

    /** Adds a report; steps of parallel branches share one action. */
    static void add(Run<?, ?> run, MavenReport report) {
        synchronized (run) {
            MavenAction action = run.getAction(MavenAction.class);
            if (action == null) {
                action = new MavenAction();
                action.reports.add(report);
                run.addAction(action);
            } else {
                action.reports.add(report);
            }
        }
    }

    public List<MavenReport> getReports() {
        return reports;
    }

    public Run<?, ?> getRun() {
        return run;
    }

    @Override
    public void onAttached(Run<?, ?> r) {
        run = r;
    }

    @Override
    public void onLoad(Run<?, ?> r) {
        run = r;
    }

    @Override
    public String getIconFileName() {
        return "symbol-cube";
    }

    @Override
    public String getDisplayName() {
        return "Maven";
    }

    @Override
    public String getUrlName() {
        return "maven-step";
    }
}
