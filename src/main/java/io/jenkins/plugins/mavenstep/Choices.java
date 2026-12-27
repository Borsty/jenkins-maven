package io.jenkins.plugins.mavenstep;

import hudson.model.Descriptor;
import hudson.model.Item;
import hudson.model.ItemGroup;
import hudson.model.JDK;
import hudson.tasks.Maven.MavenInstallation;
import hudson.util.ListBoxModel;
import jenkins.model.Jenkins;
import org.jenkinsci.lib.configprovider.model.Config;
import org.jenkinsci.plugins.configfiles.ConfigFiles;
import org.jenkinsci.plugins.configfiles.maven.GlobalMavenSettingsConfig.GlobalMavenSettingsConfigProvider;
import org.jenkinsci.plugins.configfiles.maven.MavenSettingsConfig.MavenSettingsConfigProvider;

/** Items of the drop-down lists; the callers check permissions. */
final class Choices {
    private Choices() {}

    static boolean mayConfigure(Item item) {
        return item == null ? Jenkins.get().hasPermission(Jenkins.ADMINISTER) : item.hasPermission(Item.CONFIGURE);
    }

    static MavenInstallation[] installations() {
        return Jenkins.get()
                .getDescriptorByType(MavenInstallation.DescriptorImpl.class)
                .getInstallations();
    }

    static ListBoxModel mavenInstallations() {
        ListBoxModel items = withDefault();
        for (MavenInstallation installation : installations()) {
            items.add(installation.getName());
        }
        return items;
    }

    static ListBoxModel jdks() {
        ListBoxModel items = withDefault();
        for (JDK jdk : Jenkins.get().getJDKs()) {
            items.add(jdk.getName());
        }
        return items;
    }

    static ListBoxModel settings(ItemGroup<?> group) {
        return files(group, MavenSettingsConfigProvider.class);
    }

    static ListBoxModel globalSettings(ItemGroup<?> group) {
        return files(group, GlobalMavenSettingsConfigProvider.class);
    }

    private static ListBoxModel files(ItemGroup<?> group, Class<? extends Descriptor> type) {
        ListBoxModel items = withDefault();
        for (Config file : ConfigFiles.getConfigsInContext(group == null ? Jenkins.get() : group, type)) {
            items.add(file.name, file.id);
        }
        return items;
    }

    private static ListBoxModel withDefault() {
        ListBoxModel items = new ListBoxModel();
        items.add("- default -", "");
        return items;
    }
}
