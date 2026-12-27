package io.jenkins.plugins.mavenstep;

import hudson.Extension;
import hudson.ExtensionList;
import hudson.FilePath;
import hudson.model.Computer;
import hudson.model.Node;
import hudson.model.TaskListener;
import hudson.remoting.VirtualChannel;
import hudson.slaves.ComputerListener;
import hudson.slaves.OfflineCause;
import hudson.util.DaemonThreadFactory;
import hudson.util.NamingThreadFactory;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;
import jenkins.model.Jenkins;

/** Knows which nodes share artifacts and tells them about each other. Never includes the built-in node. */
@Extension
public class ShareNodes extends ComputerListener {
    private static final Logger LOGGER = Logger.getLogger(ShareNodes.class.getName());
    private static final String ADDRESS = "[A-Za-z0-9.-]+:\\d{1,5}|\\[[0-9a-fA-F:.]+\\]:\\d{1,5}";

    /** One thread, so that an older list never overwrites a newer one. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            new NamingThreadFactory(new DaemonThreadFactory(), ShareNodes.class.getName()));

    private final Map<String, String> addresses = new ConcurrentSkipListMap<>();

    static ShareNodes get() {
        return ExtensionList.lookupSingleton(ShareNodes.class);
    }

    /** The addresses by the names of the nodes. */
    Map<String, String> getAddresses() {
        return new TreeMap<>(addresses);
    }

    /** Where a node keeps the shared files, {@code null} if it does not take part. */
    String directoryOf(Node node) {
        return addresses.containsKey(node.getNodeName()) ? directory(node.toComputer()) : null;
    }

    private static String directory(Computer computer) {
        Node node = computer == null ? null : computer.getNode();
        FilePath root = node == null ? null : node.getRootPath();
        return root == null ? null : root.child("caches/maven-share").getRemote();
    }

    @Override
    public void onOnline(Computer computer, TaskListener listener) throws InterruptedException {
        NodeSharing sharing = MavenConfiguration.get().getSharing();
        if (sharing != null && start(computer, sharing)) {
            listener.getLogger().println("[Maven] Shares artifacts at " + addresses.get(computer.getName()));
            writePeers(computer); // before the first build
            worker.execute(this::writeAllPeers);
        }
    }

    @Override
    public void onOffline(Computer computer, OfflineCause cause) {
        if (addresses.remove(computer.getName()) != null) {
            worker.execute(this::writeAllPeers);
        }
    }

    /** After a change of the configuration. */
    void restart() {
        worker.execute(() -> {
            try {
                restartNodes(MavenConfiguration.get().getSharing());
                writeAllPeers();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private void restartNodes(NodeSharing sharing) throws InterruptedException {
        for (Computer computer : Jenkins.get().getComputers()) {
            if (sharing != null) {
                start(computer, sharing);
            } else if (addresses.remove(computer.getName()) != null) {
                call(computer, new ShareTasks.Stop());
            }
        }
    }

    private boolean start(Computer computer, NodeSharing sharing) throws InterruptedException {
        String directory = directory(computer);
        if (computer instanceof Jenkins.MasterComputer || directory == null) {
            return false;
        }
        String address = call(
                computer,
                new ShareTasks.Start(
                        directory,
                        MavenConfiguration.get().shareToken().getPlainText(),
                        sharing.getPort(),
                        controllerHost()));
        if (address == null || !address.matches(ADDRESS)) {
            addresses.remove(computer.getName());
            return false;
        }
        addresses.put(computer.getName(), address);
        return true;
    }

    private static String controllerHost() {
        String url = Jenkins.get().getRootUrl();
        String host = url == null ? null : URI.create(url).getHost();
        return host == null ? "localhost" : host;
    }

    private void writeAllPeers() {
        for (String name : addresses.keySet()) {
            Computer computer = Jenkins.get().getComputer(name);
            if (computer != null) {
                try {
                    writePeers(computer);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void writePeers(Computer computer) throws InterruptedException {
        String directory = directory(computer);
        if (directory != null) {
            List<String> others = addresses.entrySet().stream()
                    .filter(node -> !node.getKey().equals(computer.getName()))
                    .map(Map.Entry::getValue)
                    .toList();
            call(
                    computer,
                    new ShareTasks.WritePeers(
                            directory, MavenConfiguration.get().shareToken().getPlainText(), others));
        }
    }

    void cleanUp(NodeSharing sharing) throws InterruptedException {
        for (String name : addresses.keySet()) {
            Computer computer = Jenkins.get().getComputer(name);
            String directory = directory(computer);
            if (directory != null) {
                call(
                        computer,
                        new ShareTasks.CleanUp(directory, sharing.getKeepDays(), sharing.isCleanLocalRepository()));
            }
        }
    }

    /** {@code null} if the node does not answer. */
    ShareTasks.Usage readUsage(String name) throws InterruptedException {
        Computer computer = Jenkins.get().getComputer(name);
        String directory = directory(computer);
        return directory == null ? null : call(computer, new ShareTasks.ReadUsage(directory));
    }

    /** A problem with sharing must not keep a node from building. */
    private static <T> T call(Computer computer, hudson.remoting.Callable<T, IOException> task)
            throws InterruptedException {
        VirtualChannel channel = computer.getChannel();
        if (channel == null) {
            return null;
        }
        try {
            return channel.call(task);
        } catch (IOException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Sharing Maven artifacts does not work on " + computer.getName(), e);
            return null;
        }
    }
}
