package io.jenkins.plugins.mavenstep.sharing;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** The other nodes. Asked for their files once, when Maven has to download something for the first time. */
class Peers {
    private static final String TOKEN_HEADER = "X-Maven-Share-Token";
    private static final int CONNECT_MILLIS = 1000;
    private static final int READ_MILLIS = 10_000;

    private final Path directory;
    private final Map<String, Set<Long>> known = new ConcurrentHashMap<>();
    private final Set<String> failed = ConcurrentHashMap.newKeySet();

    @SuppressWarnings("lgtm[jenkins/plaintext-storage]") // only in the memory of Maven
    private String token = "";

    private boolean asked;

    Peers(Path directory) {
        this.directory = directory;
    }

    /** Copies the file from another node, {@code null} if none of them has it. */
    Path fetch(String sha1, ArtifactStore store) throws IOException {
        for (String peer : owners(sha1)) {
            Path download = store.temporaryFile();
            try {
                try (InputStream in = open(peer, "files/" + sha1)) {
                    Files.copy(in, download, StandardCopyOption.REPLACE_EXISTING);
                }
                return store.adopt(sha1, download);
            } catch (IOException e) {
                Files.deleteIfExists(download);
                drop(peer);
            }
        }
        return null;
    }

    /** What another node says the checksum at an address is, {@code null} if none of them knows it. */
    String findChecksum(String addressId) throws IOException {
        for (String peer : owners(addressId)) {
            try (InputStream in = open(peer, "addresses/" + addressId)) {
                String sha1 = new String(readAll(in), StandardCharsets.UTF_8);
                if (ArtifactStore.isSha1(sha1)) {
                    return sha1;
                }
            } catch (IOException e) {
                drop(peer);
            }
        }
        return null;
    }

    private List<String> owners(String id) throws IOException {
        askOnce();
        long key = ArtifactStore.key(id);
        List<String> owners = new ArrayList<>();
        known.forEach((peer, keys) -> {
            if (keys.contains(key)) {
                owners.add(peer);
            }
        });
        Collections.shuffle(owners); // spreads the load
        return owners;
    }

    Set<String> getFailed() {
        return failed;
    }

    private void drop(String peer) {
        known.remove(peer);
        failed.add(peer);
    }

    private synchronized void askOnce() throws IOException {
        if (asked) {
            return;
        }
        asked = true;
        Path list = directory.resolve("peers"); // written by Jenkins
        if (!Files.exists(list)) {
            return;
        }
        List<String> lines = Files.readAllLines(list, StandardCharsets.UTF_8);
        if (lines.isEmpty()) {
            return;
        }
        token = lines.get(0);
        List<Thread> threads = new ArrayList<>();
        for (String peer : lines.subList(1, lines.size())) {
            Thread thread = new Thread(() -> ask(peer), "maven-share " + peer);
            thread.setDaemon(true);
            thread.start();
            threads.add(thread);
        }
        long deadline = System.currentTimeMillis() + 2L * CONNECT_MILLIS;
        for (Thread thread : threads) {
            try {
                thread.join(Math.max(1, deadline - System.currentTimeMillis()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void ask(String peer) {
        try (InputStream in = open(peer, "index")) {
            ByteBuffer keys = ByteBuffer.wrap(readAll(in));
            Set<Long> set = new HashSet<>();
            while (keys.remaining() >= Long.BYTES) {
                set.add(keys.getLong());
            }
            known.put(peer, set);
        } catch (IOException | RuntimeException e) {
            failed.add(peer);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
            content.write(buffer, 0, n);
        }
        return content.toByteArray();
    }

    private InputStream open(String peer, String path) throws IOException {
        HttpURLConnection connection =
                (HttpURLConnection) new URL("http://" + peer + "/" + path).openConnection(Proxy.NO_PROXY);
        connection.setConnectTimeout(CONNECT_MILLIS);
        connection.setReadTimeout(READ_MILLIS);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty(TOKEN_HEADER, token);
        if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
            throw new IOException("HTTP status " + connection.getResponseCode());
        }
        return connection.getInputStream();
    }
}
