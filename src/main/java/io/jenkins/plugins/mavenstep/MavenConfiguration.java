package io.jenkins.plugins.mavenstep;

import hudson.Extension;
import hudson.ExtensionList;
import hudson.Util;
import hudson.util.ListBoxModel;
import jenkins.model.GlobalConfiguration;
import jenkins.model.Jenkins;
import org.jenkinsci.Symbol;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.interceptor.RequirePOST;

/** Defaults for all {@code maven} steps in <i>Manage Jenkins » System</i>. */
@Extension
@Symbol("mavenStep")
public class MavenConfiguration extends GlobalConfiguration {
    private String maven;
    private String settings;
    private String globalSettings;

    public MavenConfiguration() {
        load();
    }

    public static MavenConfiguration get() {
        return ExtensionList.lookupSingleton(MavenConfiguration.class);
    }

    public String getMaven() {
        return maven;
    }

    @DataBoundSetter
    public void setMaven(String maven) {
        this.maven = Util.fixEmptyAndTrim(maven);
        save();
    }

    public String getSettings() {
        return settings;
    }

    @DataBoundSetter
    public void setSettings(String settings) {
        this.settings = Util.fixEmptyAndTrim(settings);
        save();
    }

    public String getGlobalSettings() {
        return globalSettings;
    }

    @DataBoundSetter
    public void setGlobalSettings(String globalSettings) {
        this.globalSettings = Util.fixEmptyAndTrim(globalSettings);
        save();
    }

    @RequirePOST
    public ListBoxModel doFillMavenItems() {
        Jenkins.get().checkPermission(Jenkins.ADMINISTER);
        return Choices.mavenInstallations();
    }

    @RequirePOST
    public ListBoxModel doFillSettingsItems() {
        Jenkins.get().checkPermission(Jenkins.ADMINISTER);
        return Choices.settings(null);
    }

    @RequirePOST
    public ListBoxModel doFillGlobalSettingsItems() {
        Jenkins.get().checkPermission(Jenkins.ADMINISTER);
        return Choices.globalSettings(null);
    }
}
