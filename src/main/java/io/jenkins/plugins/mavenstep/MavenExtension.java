package io.jenkins.plugins.mavenstep;

import hudson.FilePath;
import hudson.model.Node;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.jenkinsci.plugins.workflow.steps.StepContext;

/** Puts classes that run inside Maven on the agent, in the layout of a Maven extension. */
final class MavenExtension {
    private static final String PACKAGE = "io/jenkins/plugins/mavenstep/";
    private static final String EVENT_SPY = "spy/JenkinsEventSpy";
    private static final String[] SPY_CLASSES = {EVENT_SPY, EVENT_SPY + "$1", "spy/EventWriter"};
    private static final String SHARE_SPY = "sharing/ShareSpy";
    private static final String SHARE_TRANSPORT = "sharing/ShareTransporterFactory";
    private static final String[] SHARE_CLASSES = {
        SHARE_SPY,
        SHARE_TRANSPORT,
        "sharing/ShareTransporter",
        "sharing/Sharing",
        "sharing/Peers",
        "sharing/ArtifactStore"
    };

    private final List<String> classes = new ArrayList<>();
    private final List<String> components = new ArrayList<>();
    private final List<String> options = new ArrayList<>();

    /** Reports what the build does. */
    MavenExtension withEvents() {
        classes.addAll(List.of(SPY_CLASSES));
        components.add(EVENT_SPY);
        return this;
    }

    /** Shares artifacts, if the node of the step takes part in that. */
    MavenExtension withSharing(StepContext context) throws IOException, InterruptedException {
        NodeSharing sharing = MavenConfiguration.get().getSharing();
        String directory = sharing == null ? null : ShareNodes.get().directoryOf(context.get(Node.class));
        if (directory != null) {
            classes.addAll(List.of(SHARE_CLASSES));
            components.add(SHARE_SPY);
            components.add(SHARE_TRANSPORT);
            options.add("-Djenkins.maven.share=" + directory);
            options.add("-Djenkins.maven.share.trust=" + sharing.isTrustNodes());
        }
        return this;
    }

    /** Returns the options for Maven. */
    List<String> writeTo(FilePath directory) throws IOException, InterruptedException {
        if (classes.isEmpty()) {
            return List.of();
        }
        StringBuilder index = new StringBuilder();
        for (String component : components) {
            index.append((PACKAGE + component).replace('/', '.')).append('\n');
        }
        for (String name : classes) {
            String path = PACKAGE + name + ".class";
            URL source = MavenExtension.class.getClassLoader().getResource(path);
            if (source == null) {
                throw new IOException("The plugin has no " + path);
            }
            directory.child(path).copyFrom(source);
        }
        // Maven finds extensions through this index
        directory.child("META-INF/sisu/javax.inject.Named").write(index.toString(), StandardCharsets.UTF_8.name());
        List<String> all = new ArrayList<>(options);
        all.add("-Dmaven.ext.class.path=" + directory.getRemote());
        return all;
    }
}
