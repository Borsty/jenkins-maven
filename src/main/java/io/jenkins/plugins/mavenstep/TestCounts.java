package io.jenkins.plugins.mavenstep;

import java.io.Serializable;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

@Restricted(NoExternalUse.class)
public class TestCounts implements Serializable {
    private static final long serialVersionUID = 1L;

    private int total;
    private int failed;
    private int skipped;

    void add(boolean isFailed, boolean isSkipped) {
        total++;
        failed += isFailed ? 1 : 0;
        skipped += isSkipped ? 1 : 0;
    }

    void add(TestCounts other) {
        total += other.total;
        failed += other.failed;
        skipped += other.skipped;
    }

    public int getTotal() {
        return total;
    }

    public int getFailed() {
        return failed;
    }

    public int getSkipped() {
        return skipped;
    }

    public int getPassed() {
        return total - failed - skipped;
    }

    @Override
    public String toString() {
        return total == 0
                ? "no tests"
                : getPassed() + " passed" + (failed == 0 ? "" : ", " + failed + " failed")
                        + (skipped == 0 ? "" : ", " + skipped + " skipped");
    }
}
