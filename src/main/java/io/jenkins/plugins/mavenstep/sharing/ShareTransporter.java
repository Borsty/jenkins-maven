package io.jenkins.plugins.mavenstep.sharing;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.eclipse.aether.spi.connector.transport.GetTask;
import org.eclipse.aether.spi.connector.transport.PeekTask;
import org.eclipse.aether.spi.connector.transport.PutTask;
import org.eclipse.aether.spi.connector.transport.Transporter;
import org.eclipse.aether.transfer.TransferCancelledException;

/**
 * Takes files from this or another node instead of the repository. Unless the nodes trust each other, the checksum always
 * comes from the repository. Then other nodes cannot slip in a different file, and the repository decides who may have it.
 */
class ShareTransporter implements Transporter {
    private static final int BUFFER = 32 * 1024;

    private final Transporter repository;
    private final Sharing sharing;

    ShareTransporter(Transporter repository, Sharing sharing) {
        this.repository = repository;
        this.sharing = sharing;
    }

    @Override
    public void get(GetTask task) throws Exception {
        String path = task.getLocation().getPath();
        if (path == null || !sharing.isShared(path) || task.getResumeOffset() > 0) {
            repository.get(task);
            return;
        }
        String address = ArtifactStore.idOf(task.getLocation().toString());
        String known = sharing.trust ? askNodes(address) : null;
        String sha1 = known == null ? readChecksum(task.getLocation()) : known;
        Path file = sha1 == null ? null : find(sha1);
        if (file == null) {
            repository.get(task);
            sharing.fromRepository.incrementAndGet();
        } else {
            copy(file, task);
        }
        if (sha1 != null && !sha1.equals(known)) {
            remember(address, sha1);
        }
        if (sha1 != null) {
            task.setChecksum("SHA-1", sha1); // saves Maven from asking for it again
        }
    }

    private String askNodes(String address) {
        try {
            String own = sharing.store.findChecksum(address);
            return own == null ? sharing.peers.findChecksum(address) : own;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private void remember(String address, String sha1) {
        try {
            sharing.store.rememberChecksum(address, sha1);
        } catch (IOException | RuntimeException e) {
            // the next build asks the repository again
        }
    }

    private String readChecksum(URI artifact) {
        try {
            GetTask checksum = new GetTask(new URI(artifact.toString() + ".sha1"));
            repository.get(checksum);
            String text = new String(checksum.getDataBytes(), StandardCharsets.UTF_8).trim();
            String sha1 = text.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
            return ArtifactStore.isSha1(sha1) ? sha1 : null;
        } catch (Exception e) {
            return null; // then Maven has to deal with it
        }
    }

    /** Any problem here only means that Maven downloads the file as usual. */
    private Path find(String sha1) {
        try {
            Path own = sharing.store.find(sha1);
            if (own != null) {
                if (sha1.equals(ArtifactStore.sha1Of(own))) {
                    sharing.fromStore.incrementAndGet();
                    return own;
                }
                sharing.store.remove(sha1); // somebody changed it
            }
            Path fetched = sharing.peers.fetch(sha1, sharing.store);
            if (fetched != null) {
                sharing.fromPeers.incrementAndGet();
                sharing.bytesFromPeers.addAndGet(Files.size(fetched));
            }
            return fetched;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Maven calculates its own checksum from what it hears about the progress. */
    private static void copy(Path file, GetTask task) throws IOException, TransferCancelledException {
        try (InputStream in = Files.newInputStream(file);
                OutputStream out = task.newOutputStream()) {
            task.getListener().transportStarted(0, Files.size(file));
            byte[] buffer = new byte[BUFFER];
            for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
                out.write(buffer, 0, n);
                task.getListener().transportProgressed(ByteBuffer.wrap(buffer, 0, n));
            }
        }
    }

    @Override
    public int classify(Throwable error) {
        return repository.classify(error);
    }

    @Override
    public void peek(PeekTask task) throws Exception {
        repository.peek(task);
    }

    @Override
    public void put(PutTask task) throws Exception {
        repository.put(task);
    }

    @Override
    public void close() {
        repository.close();
    }
}
