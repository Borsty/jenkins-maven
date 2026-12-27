package io.jenkins.plugins.mavenstep;

import hudson.Extension;
import hudson.ExtensionList;
import hudson.Util;
import hudson.util.ListBoxModel;
import hudson.util.Secret;
import java.security.SecureRandom;
import jenkins.model.GlobalConfiguration;
import jenkins.model.Jenkins;
import net.sf.json.JSONObject;
import org.jenkinsci.Symbol;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.StaplerRequest2;
import org.kohsuke.stapler.interceptor.RequirePOST;

/** Defaults for all {@code maven} steps in <i>Manage Jenkins » System</i>. */
@Extension
@Symbol("mavenStep")
public class MavenConfiguration extends GlobalConfiguration {
    private static final SecureRandom RANDOM = new SecureRandom();

    private String maven;
    private String settings;
    private String globalSettings;
    private NodeSharing sharing;
    private Secret shareToken;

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

    /** {@code null} if nodes do not share artifacts. */
    public NodeSharing getSharing() {
        return sharing;
    }

    @DataBoundSetter
    public void setSharing(NodeSharing sharing) {
        this.sharing = sharing;
        save();
        ShareNodes.get().restart();
    }

    /** Lets nodes recognize each other. */
    synchronized Secret shareToken() {
        if (shareToken == null) {
            byte[] random = new byte[32];
            RANDOM.nextBytes(random);
            shareToken = Secret.fromString(Util.toHexString(random));
            save();
        }
        return shareToken;
    }

    /** The form leaves out what is switched off. */
    @Override
    public boolean configure(StaplerRequest2 request, JSONObject json) throws FormException {
        if (!json.has("sharing")) {
            setSharing(null);
        }
        return super.configure(request, json);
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
