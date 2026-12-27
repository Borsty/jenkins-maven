package io.jenkins.plugins.mavenstep;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import hudson.util.DaemonThreadFactory;
import hudson.util.NamingThreadFactory;
import io.jenkins.plugins.mavenstep.sharing.ArtifactStore;
import java.io.IOException;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/** Runs on a node and gives its files to the other nodes. */
class ShareServer {
    private static final int THREADS = 8;
    private static final String TOKEN_HEADER = "X-Maven-Share-Token";

    private final ArtifactStore store;
    private final byte[] token;
    private final HttpServer server;
    private final ExecutorService threads = Executors.newFixedThreadPool(
            THREADS, new NamingThreadFactory(new DaemonThreadFactory(), ShareServer.class.getSimpleName()));
    private final AtomicLong sentFiles = new AtomicLong();
    private final AtomicLong sentBytes = new AtomicLong();

    /** @param port if it is taken, such as by another agent on the same machine, any other one */
    ShareServer(ArtifactStore store, String token, int port) throws IOException {
        this.store = store;
        this.token = token.getBytes(StandardCharsets.UTF_8);
        server = bind(port);
        server.setExecutor(threads);
        server.createContext("/", this::handle);
        server.start();
    }

    private static HttpServer bind(int port) throws IOException {
        // otherwise every small file takes 40 ms, because the server waits for an answer to the header
        System.setProperty("sun.net.httpserver.nodelay", "true");
        try {
            return HttpServer.create(new InetSocketAddress(port), 0);
        } catch (BindException e) {
            return HttpServer.create(new InetSocketAddress(0), 0);
        }
    }

    int getPort() {
        return server.getAddress().getPort();
    }

    long getSentFiles() {
        return sentFiles.get();
    }

    long getSentBytes() {
        return sentBytes.get();
    }

    void stop() {
        server.stop(0);
        threads.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String given = exchange.getRequestHeaders().getFirst(TOKEN_HEADER);
            if (given == null || !MessageDigest.isEqual(token, given.getBytes(StandardCharsets.UTF_8))) {
                exchange.sendResponseHeaders(403, -1);
                return;
            }
            String path = exchange.getRequestURI().getPath();
            String id = path.substring(path.lastIndexOf('/') + 1);
            if (path.equals("/index")) {
                send(exchange, index());
            } else if (path.equals("/files/" + id) && ArtifactStore.isSha1(id) && store.find(id) != null) {
                send(exchange, store.find(id));
            } else if (path.equals("/addresses/" + id)
                    && ArtifactStore.isAddressId(id)
                    && store.findChecksum(id) != null) {
                send(exchange, store.findChecksum(id).getBytes(StandardCharsets.UTF_8));
            } else {
                exchange.sendResponseHeaders(404, -1);
            }
        }
    }

    private byte[] index() throws IOException {
        List<Path> all = new ArrayList<>(store.list());
        all.addAll(store.listAddresses());
        ByteBuffer keys = ByteBuffer.allocate(all.size() * Long.BYTES);
        all.forEach(file -> keys.putLong(ArtifactStore.key(ArtifactStore.nameOf(file))));
        return keys.array();
    }

    private static void send(HttpExchange exchange, byte[] content) throws IOException {
        exchange.sendResponseHeaders(200, content.length == 0 ? -1 : content.length);
        exchange.getResponseBody().write(content);
    }

    private void send(HttpExchange exchange, Path file) throws IOException {
        long size = Files.size(file);
        exchange.sendResponseHeaders(200, size == 0 ? -1 : size);
        Files.copy(file, exchange.getResponseBody());
        sentFiles.incrementAndGet();
        sentBytes.addAndGet(size);
    }
}
