package io.jenkins.plugins.mavenstep.sharing;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.inject.Named;
import javax.inject.Singleton;
import org.apache.maven.eventspy.AbstractEventSpy;
import org.eclipse.aether.RepositoryEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Shares every file that Maven uses from its local repository. */
@Named("jenkins-share")
@Singleton
public class ShareSpy extends AbstractEventSpy {
    private static final Logger LOGGER = LoggerFactory.getLogger("Maven Step");

    private final Set<File> seen = ConcurrentHashMap.newKeySet();
    private Sharing sharing;

    @Override
    public void init(Context context) {
        Object properties = context.getData().get("userProperties");
        if (properties instanceof Properties && ((Properties) properties).getProperty(Sharing.PROPERTY) != null) {
            Properties user = (Properties) properties;
            sharing = Sharing.in(user.getProperty(Sharing.PROPERTY), user.getProperty(Sharing.TRUST_PROPERTY));
        }
    }

    @Override
    public void onEvent(Object event) {
        if (sharing == null || !(event instanceof RepositoryEvent)) {
            return;
        }
        RepositoryEvent resolved = (RepositoryEvent) event;
        if (resolved.getType() == RepositoryEvent.EventType.ARTIFACT_RESOLVED && resolved.getArtifact() != null) {
            File file = resolved.getArtifact().getFile();
            if (file != null && sharing.isShared(file.getName()) && seen.add(file)) {
                share(file.toPath());
            }
        }
    }

    /** Files from a repository have their checksum next to them, those that were built here do not. */
    private void share(Path file) {
        try {
            Path checksum = file.resolveSibling(file.getFileName() + ".sha1");
            if (Files.exists(checksum)) {
                String text = new String(Files.readAllBytes(checksum), StandardCharsets.UTF_8).trim();
                String sha1 = text.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
                if (ArtifactStore.isSha1(sha1)) {
                    sharing.store.add(sha1, file);
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Cannot share {}", file, e);
        }
    }

    @Override
    public void close() {
        String summary = sharing == null ? null : sharing.summarize();
        if (summary != null) {
            LOGGER.info(summary);
        }
    }
}
