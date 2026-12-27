package io.jenkins.plugins.mavenstep;

import hudson.AbortException;
import hudson.EnvVars;
import hudson.FilePath;
import hudson.model.Run;
import hudson.model.TaskListener;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jenkinsci.lib.configprovider.model.Config;
import org.jenkinsci.plugins.configfiles.ConfigFiles;
import org.jenkinsci.plugins.configfiles.buildwrapper.ManagedFile;
import org.jenkinsci.plugins.configfiles.buildwrapper.ManagedFileUtil;

/** The settings files from <i>Managed files</i>, with the credentials of their servers. */
class SettingsFiles {
    private final Run<?, ?> run;
    private final Map<String, Config> byOption = new LinkedHashMap<>();

    SettingsFiles(MavenStep step, Run<?, ?> run) throws AbortException {
        this.run = run;
        MavenConfiguration defaults = MavenConfiguration.get();
        add("--settings", step.getSettings() == null ? defaults.getSettings() : step.getSettings());
        add(
                "--global-settings",
                step.getGlobalSettings() == null ? defaults.getGlobalSettings() : step.getGlobalSettings());
    }

    private void add(String option, String id) throws AbortException {
        if (id == null) {
            return;
        }
        Config config = ConfigFiles.getByIdOrNull(run, id);
        if (config == null) {
            throw new AbortException("No settings file with the ID \"" + id + "\" in Managed files for this job");
        }
        byOption.put(option, config);
    }

    /** Writes the files to a directory on the agent and returns the options for Maven. */
    List<String> writeTo(FilePath directory, EnvVars environment, TaskListener listener) throws Exception {
        List<String> options = new ArrayList<>();
        for (Map.Entry<String, Config> entry : byOption.entrySet()) {
            FilePath target = directory.child(entry.getKey().substring(2) + ".xml");
            ManagedFile file = new ManagedFile(entry.getValue().id, target.getRemote(), null);
            // the list of temporary files is not needed, all of them are in the directory
            ManagedFileUtil.provisionConfigFiles(
                    List.of(file), environment, run, directory, listener, new ArrayList<>());
            options.add(entry.getKey());
            options.add(target.getRemote());
        }
        return options;
    }

    /** Passwords in the files, to hide them in the log. */
    List<String> getSecrets() {
        List<String> secrets = new ArrayList<>();
        for (Config config : byOption.values()) {
            secrets.addAll(config.getProvider().getSensitiveContentForMasking(config, run));
        }
        return secrets;
    }
}
