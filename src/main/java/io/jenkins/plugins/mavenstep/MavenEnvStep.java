package io.jenkins.plugins.mavenstep;

import hudson.EnvVars;
import hudson.Extension;
import hudson.FilePath;
import hudson.Launcher;
import hudson.Util;
import hudson.model.Item;
import hudson.model.ItemGroup;
import hudson.model.Node;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.util.ListBoxModel;
import java.io.Serializable;
import java.util.Set;
import org.jenkinsci.plugins.workflow.steps.Step;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.kohsuke.stapler.AncestorInPath;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.interceptor.RequirePOST;

/** {@code mavenEnv}: gives other tools that call Maven the same Maven and the same settings. */
public class MavenEnvStep extends Step implements Serializable {
    private static final long serialVersionUID = 1L;

    private String maven;
    private String jdk;
    private String settings;
    private String globalSettings;
    private String localRepository;

    @DataBoundConstructor
    public MavenEnvStep() {
        // everything is optional
    }

    public String getMaven() {
        return maven;
    }

    @DataBoundSetter
    public void setMaven(String maven) {
        this.maven = Util.fixEmptyAndTrim(maven);
    }

    public String getJdk() {
        return jdk;
    }

    @DataBoundSetter
    public void setJdk(String jdk) {
        this.jdk = Util.fixEmptyAndTrim(jdk);
    }

    public String getSettings() {
        return settings;
    }

    @DataBoundSetter
    public void setSettings(String settings) {
        this.settings = Util.fixEmptyAndTrim(settings);
    }

    public String getGlobalSettings() {
        return globalSettings;
    }

    @DataBoundSetter
    public void setGlobalSettings(String globalSettings) {
        this.globalSettings = Util.fixEmptyAndTrim(globalSettings);
    }

    public String getLocalRepository() {
        return localRepository;
    }

    /** Directory instead of {@code ~/.m2/repository}, relative to the current directory. */
    @DataBoundSetter
    public void setLocalRepository(String localRepository) {
        this.localRepository = Util.fixEmptyAndTrim(localRepository);
    }

    /** The same choice of tools and settings as for a build. */
    MavenStep toMavenStep() {
        MavenStep step = new MavenStep("");
        step.setMaven(maven);
        step.setJdk(jdk);
        step.setSettings(settings);
        step.setGlobalSettings(globalSettings);
        step.setLocalRepository(localRepository);
        return step;
    }

    @Override
    public StepExecution start(StepContext context) {
        return new MavenEnvExecution(this, context);
    }

    @Extension
    public static class DescriptorImpl extends StepDescriptor {
        @Override
        public String getFunctionName() {
            return "mavenEnv";
        }

        @Override
        public String getDisplayName() {
            return "Maven: use the same Maven and settings in other tools";
        }

        @Override
        public boolean takesImplicitBlockArgument() {
            return true;
        }

        @Override
        public Set<? extends Class<?>> getRequiredContext() {
            return Set.of(Run.class, TaskListener.class, FilePath.class, Launcher.class, EnvVars.class, Node.class);
        }

        @RequirePOST
        public ListBoxModel doFillMavenItems(@AncestorInPath Item item) {
            return Choices.mayConfigure(item) ? Choices.mavenInstallations() : new ListBoxModel();
        }

        @RequirePOST
        public ListBoxModel doFillJdkItems(@AncestorInPath Item item) {
            return Choices.mayConfigure(item) ? Choices.jdks() : new ListBoxModel();
        }

        @RequirePOST
        public ListBoxModel doFillSettingsItems(@AncestorInPath Item item, @AncestorInPath ItemGroup<?> group) {
            return Choices.mayConfigure(item) ? Choices.settings(group) : new ListBoxModel();
        }

        @RequirePOST
        public ListBoxModel doFillGlobalSettingsItems(@AncestorInPath Item item, @AncestorInPath ItemGroup<?> group) {
            return Choices.mayConfigure(item) ? Choices.globalSettings(group) : new ListBoxModel();
        }
    }
}
