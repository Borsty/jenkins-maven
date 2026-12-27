package io.jenkins.plugins.mavenstep;

import java.util.ArrayList;
import java.util.List;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/** Why a build failed. */
@Restricted(NoExternalUse.class)
public class BuildFailure {
    private final String module;
    private final String plugin;
    private ArrayList<String> lines;

    /**
     * @param module name, {@code null} if Maven did not get to a module
     * @param plugin such as {@code compiler:compile}, {@code null} for a failure of Maven itself
     */
    BuildFailure(String module, String plugin, ArrayList<String> lines) {
        this.module = module;
        this.plugin = plugin;
        this.lines = lines;
    }

    public String getModule() {
        return module;
    }

    public String getPlugin() {
        return plugin;
    }

    public List<String> getLines() {
        return lines;
    }

    void setLines(ArrayList<String> lines) {
        this.lines = lines;
    }

    /** The line that says most; the first ones are often only headings. */
    String getSummary() {
        return lines.stream()
                .filter(line -> line.contains("[FATAL]"))
                .findFirst()
                .or(() -> lines.stream().filter(line -> !line.endsWith(":")).findFirst())
                .orElse("see the log")
                .strip();
    }

    boolean isCausedByTests() {
        return plugin != null && (plugin.startsWith("surefire:") || plugin.startsWith("failsafe:"));
    }

    public String getTitle() {
        String what = plugin == null ? "Maven" : plugin;
        return module == null ? what : what + " in " + module;
    }
}
