package io.jenkins.plugins.mavenstep;

import hudson.Extension;
import hudson.model.AsyncPeriodicWork;
import hudson.model.TaskListener;
import java.util.concurrent.TimeUnit;

/** Removes shared files that nobody has used for a while. */
@Extension
public class ShareCleanUp extends AsyncPeriodicWork {
    public ShareCleanUp() {
        super("Clean up shared Maven artifacts");
    }

    @Override
    public long getRecurrencePeriod() {
        return TimeUnit.HOURS.toMillis(6);
    }

    @Override
    protected void execute(TaskListener listener) throws InterruptedException {
        NodeSharing sharing = MavenConfiguration.get().getSharing();
        if (sharing != null) {
            ShareNodes.get().cleanUp(sharing);
        }
    }
}
