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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.steps.Step;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.kohsuke.stapler.AncestorInPath;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.interceptor.RequirePOST;

/** {@code maven}: runs a Maven build and reports its result. */
public class MavenStep extends Step implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String goals;
    private String maven;
    private String jdk;
    private String settings;
    private String globalSettings;
    private String localRepository;
    private ArrayList<String> profiles = new ArrayList<>();
    private LinkedHashMap<String, String> properties = new LinkedHashMap<>();
    private TestFailurePolicy onTestFailure = TestFailurePolicy.FAILURE;

    @DataBoundConstructor
    public MavenStep(String goals) {
        this.goals = goals;
    }

    /** Goals, phases and options, such as {@code clean verify -T 1C}. */
    public String getGoals() {
        return goals;
    }

    public String getMaven() {
        return maven;
    }

    /** Name of a Maven installation in <i>Manage Jenkins » Tools</i>. */
    @DataBoundSetter
    public void setMaven(String maven) {
        this.maven = Util.fixEmptyAndTrim(maven);
    }

    public String getJdk() {
        return jdk;
    }

    /** Name of a JDK in <i>Manage Jenkins » Tools</i>. */
    @DataBoundSetter
    public void setJdk(String jdk) {
        this.jdk = Util.fixEmptyAndTrim(jdk);
    }

    public String getSettings() {
        return settings;
    }

    /** ID of a Maven settings file in <i>Managed files</i>. */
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

    public List<String> getProfiles() {
        return profiles;
    }

    @DataBoundSetter
    public void setProfiles(List<String> profiles) {
        this.profiles = profiles == null ? new ArrayList<>() : new ArrayList<>(profiles);
    }

    public Map<String, String> getProperties() {
        return properties;
    }

    /** User properties; those that are {@code null}, such as an unset environment variable, are left out. */
    @DataBoundSetter
    public void setProperties(Map<String, ?> properties) {
        this.properties = new LinkedHashMap<>();
        if (properties != null) {
            properties.forEach((name, value) -> {
                if (value != null) {
                    this.properties.put(name, value.toString());
                }
            });
        }
    }

    public String getOnTestFailure() {
        return onTestFailure.getValue();
    }

    @DataBoundSetter
    public void setOnTestFailure(String onTestFailure) {
        this.onTestFailure = TestFailurePolicy.of(onTestFailure);
    }

    TestFailurePolicy testFailurePolicy() {
        return onTestFailure;
    }

    @Override
    public StepExecution start(StepContext context) {
        return new MavenExecution(this, context);
    }

    @Extension
    public static class DescriptorImpl extends StepDescriptor {
        @Override
        public String getFunctionName() {
            return "maven";
        }

        @Override
        public String getDisplayName() {
            return "Maven: run a build";
        }

        /** Shown next to the step name, for example in the Pipeline Graph View. */
        @Override
        public String argumentsToString(Map<String, Object> arguments) {
            Object goals = arguments.get("goals");
            return goals == null ? null : goals.toString();
        }

        @Override
        public Set<? extends Class<?>> getRequiredContext() {
            return Set.of(
                    Run.class,
                    TaskListener.class,
                    FilePath.class,
                    Launcher.class,
                    EnvVars.class,
                    Node.class,
                    FlowNode.class);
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

        @SuppressWarnings("lgtm[jenkins/no-permission-check]") // a constant list
        @RequirePOST
        public ListBoxModel doFillOnTestFailureItems() {
            ListBoxModel items = new ListBoxModel();
            items.add("Fail the build", TestFailurePolicy.FAILURE.getValue());
            items.add("Go on and mark the build as unstable", TestFailurePolicy.UNSTABLE.getValue());
            return items;
        }
    }
}
