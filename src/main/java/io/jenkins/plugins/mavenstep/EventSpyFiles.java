package io.jenkins.plugins.mavenstep;

import hudson.FilePath;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Puts the classes of the event spy on the agent, in the layout of a Maven extension. */
final class EventSpyFiles {
    private static final String PACKAGE = "io/jenkins/plugins/mavenstep/spy/";
    private static final String SPY = "JenkinsEventSpy";
    private static final String[] CLASSES = {SPY, "EventWriter", SPY + "$1"};

    private EventSpyFiles() {}

    static void writeTo(FilePath directory) throws IOException, InterruptedException {
        for (String name : CLASSES) {
            String path = PACKAGE + name + ".class";
            URL source = EventSpyFiles.class.getClassLoader().getResource(path);
            if (source == null) {
                throw new IOException("The plugin has no " + path);
            }
            directory.child(path).copyFrom(source);
        }
        // Maven finds extensions through this index
        directory
                .child("META-INF/sisu/javax.inject.Named")
                .write((PACKAGE + SPY).replace('/', '.') + "\n", StandardCharsets.UTF_8.name());
    }
}
