package io.jenkins.plugins.mavenstep;

import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

@Restricted(NoExternalUse.class)
public enum Status {
    SUCCESSFUL("Successful", "symbol-status-blue"),
    UNSTABLE("Tests failed", "symbol-status-yellow"),
    FAILED("Failed", "symbol-status-red"),
    SKIPPED("Skipped", "symbol-status-nobuilt");

    private final String label;
    private final String icon;

    Status(String label, String icon) {
        this.label = label;
        this.icon = icon;
    }

    public String getLabel() {
        return label;
    }

    public String getIcon() {
        return icon;
    }
}
