package io.jenkins.plugins.mavenstep.sharing;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** What the parts of the extension have in common during one run of Maven. */
class Sharing {
    /** User property with the directory of the store. */
    static final String PROPERTY = "jenkins.maven.share";
    /** User property: whether to believe other nodes which file belongs to an address. */
    static final String TRUST_PROPERTY = "jenkins.maven.share.trust";

    private static final ConcurrentHashMap<String, Sharing> INSTANCES = new ConcurrentHashMap<>();

    final ArtifactStore store;
    final Peers peers;
    final boolean trust;
    final AtomicLong fromPeers = new AtomicLong();
    final AtomicLong bytesFromPeers = new AtomicLong();
    final AtomicLong fromStore = new AtomicLong();
    final AtomicLong fromRepository = new AtomicLong();

    private Sharing(Path directory, boolean trust) {
        this.trust = trust;
        store = new ArtifactStore(directory);
        peers = new Peers(directory);
    }

    static Sharing in(Object directory, Object trust) {
        return INSTANCES.computeIfAbsent(
                directory.toString(), path -> new Sharing(Paths.get(path), "true".equals(trust)));
    }

    /**
     * Only files that never change and are worth it: without trust, the checksum has to come from the repository, and a
     * POM is not much bigger than that.
     */
    boolean isShared(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        return !name.contains("-snapshot")
                && (name.matches(".+\\.(jar|war|ear|aar|zip|tgz|gz|hpi|jpi|exe|so|nar)")
                        || trust && name.matches(".+\\.(pom|module)"));
    }

    /** One line for the log, {@code null} if Maven had everything already. */
    String summarize() {
        if (fromPeers.get() + fromStore.get() + fromRepository.get() == 0) {
            return null;
        }
        String summary = String.format(
                Locale.ROOT,
                "Shared artifacts: %d from other nodes (%.1f MB), %d from this node, %d downloaded",
                fromPeers.get(),
                bytesFromPeers.get() / 1e6,
                fromStore.get(),
                fromRepository.get());
        Set<String> failed = peers.getFailed();
        return failed.isEmpty() ? summary : summary + "; no answer from " + String.join(", ", failed);
    }
}
