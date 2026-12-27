package io.jenkins.plugins.mavenstep;

import hudson.remoting.Channel;
import io.jenkins.plugins.mavenstep.sharing.ArtifactStore;
import java.io.IOException;
import java.io.Serializable;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import jenkins.security.MasterToSlaveCallable;

/** What Jenkins asks a node to do for sharing. */
final class ShareTasks {
    /** Set in the environment of an agent if others reach it at another address, such as in a container. */
    static final String ADDRESS_VARIABLE = "MAVEN_SHARE_ADDRESS";

    private static ShareServer server; // on the node, one per agent process

    private ShareTasks() {}

    private static synchronized void replaceServer(ShareServer next) {
        if (server != null) {
            server.stop();
        }
        server = next;
    }

    private static synchronized ShareServer currentServer() {
        return server;
    }

    private static synchronized void stop(ShareServer old) {
        old.stop();
        if (server == old) {
            server = null;
        }
    }

    /** Starts the server and returns its address, {@code null} if the node cannot take part. */
    static class Start extends MasterToSlaveCallable<String, IOException> {
        private static final long serialVersionUID = 1L;

        private final String directory;

        @SuppressWarnings("lgtm[jenkins/plaintext-storage]") // only sent to the node, never saved by Jenkins
        private final String token;

        private final int port;
        private final String controller;

        /** @param controller a host that shows which network the node uses */
        Start(String directory, String token, int port, String controller) {
            this.directory = directory;
            this.token = token;
            this.port = port;
            this.controller = controller;
        }

        @Override
        public String call() throws IOException {
            if (!System.getProperty("os.name").equals("Linux")) {
                return null;
            }
            Files.createDirectories(Path.of(directory));
            replaceServer(null); // frees the port
            ShareServer started = new ShareServer(new ArtifactStore(Path.of(directory)), token, port);
            replaceServer(started);
            Channel channel = Channel.current();
            if (channel != null) {
                channel.addListener(new Channel.Listener() {
                    @Override
                    public void onClosed(Channel closed, IOException cause) {
                        stop(started);
                    }
                });
            }
            String configured = System.getenv(ADDRESS_VARIABLE);
            if (configured != null && !configured.isBlank()) {
                return configured.contains(":") ? configured : configured + ":" + started.getPort();
            }
            return ownAddress() + ":" + started.getPort();
        }

        private String ownAddress() throws IOException {
            try (DatagramSocket socket = new DatagramSocket()) {
                socket.connect(new InetSocketAddress(controller, 9)); // sends nothing, only chooses the interface
                InetAddress address = socket.getLocalAddress();
                if (!address.isAnyLocalAddress()) {
                    return format(address);
                }
            } catch (IOException | RuntimeException e) {
                // the name of the controller may be unknown here
            }
            return format(InetAddress.getLocalHost());
        }

        private static String format(InetAddress address) {
            String text = address.getHostAddress();
            return text.contains(":") ? "[" + text.replaceAll("%.*", "") + "]" : text;
        }
    }

    static class Stop extends MasterToSlaveCallable<Void, IOException> {
        private static final long serialVersionUID = 1L;

        @Override
        public Void call() {
            replaceServer(null);
            return null;
        }
    }

    /** Tells the Maven processes of the node who the others are. */
    static class WritePeers extends MasterToSlaveCallable<Void, IOException> {
        private static final long serialVersionUID = 1L;

        private final String directory;

        @SuppressWarnings("lgtm[jenkins/plaintext-storage]") // only sent to the node, never saved by Jenkins
        private final String token;

        private final List<String> peers;

        WritePeers(String directory, String token, List<String> peers) {
            this.directory = directory;
            this.token = token;
            this.peers = List.copyOf(peers);
        }

        @Override
        public Void call() throws IOException {
            Path temporary = Files.createTempFile(
                    Path.of(directory),
                    "peers",
                    null,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            List<String> lines = new ArrayList<>(List.of(token));
            lines.addAll(peers);
            Files.write(temporary, lines, StandardCharsets.UTF_8);
            Files.move(temporary, Path.of(directory, "peers"), StandardCopyOption.ATOMIC_MOVE);
            return null;
        }
    }

    static class CleanUp extends MasterToSlaveCallable<Integer, IOException> {
        private static final long serialVersionUID = 1L;

        private final String directory;
        private final int days;
        private final boolean localRepository;

        CleanUp(String directory, int days, boolean localRepository) {
            this.directory = directory;
            this.days = days;
            this.localRepository = localRepository;
        }

        @Override
        public Integer call() throws IOException {
            ArtifactStore store = new ArtifactStore(Path.of(directory));
            store.removeTemporaryFilesBefore(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1));
            return store.removeUnusedSince(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days), localRepository);
        }
    }

    static class ReadUsage extends MasterToSlaveCallable<Usage, IOException> {
        private static final long serialVersionUID = 1L;

        private final String directory;

        ReadUsage(String directory) {
            this.directory = directory;
        }

        @Override
        public Usage call() throws IOException {
            long size = 0;
            List<Path> files = new ArtifactStore(Path.of(directory)).list();
            for (Path file : files) {
                size += Files.exists(file) ? Files.size(file) : 0;
            }
            ShareServer current = currentServer();
            return new Usage(
                    files.size(),
                    size,
                    current == null ? 0 : current.getSentFiles(),
                    current == null ? 0 : current.getSentBytes());
        }
    }

    record Usage(int files, long bytes, long sentFiles, long sentBytes) implements Serializable {}
}
