package io.jenkins.plugins.mavenstep.sharing;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * The files a node shares, by their SHA-1. They are hard links to the local Maven repository, so they need no space.
 * Used by Maven and by the Jenkins agent, therefore compiled for Java 8 and without libraries.
 */
public class ArtifactStore {
    private static final String USED = ".used";
    private static final long TOUCH_MILLIS = TimeUnit.HOURS.toMillis(1);
    private static final int BUFFER = 64 * 1024;

    private final Path directory;

    public ArtifactStore(Path directory) {
        this.directory = directory;
    }

    public static boolean isSha1(String text) {
        return text.matches("[0-9a-f]{40}");
    }

    /** What nodes tell each other about a file or address: whether they know it, but not what it is. */
    public static long key(String id) {
        byte[] hash = digest("SHA-256").digest(id.getBytes(StandardCharsets.US_ASCII));
        long key = 0;
        for (int i = 0; i < Long.BYTES; i++) {
            key = key << 8 | hash[i] & 0xff;
        }
        return key;
    }

    /** {@code null} if it is not here. */
    public Path find(String sha1) {
        Path file = path(sha1);
        return Files.isRegularFile(file) ? file : null;
    }

    private Path path(String sha1) {
        return directory.resolve("files").resolve(sha1.substring(0, 2)).resolve(sha1);
    }

    private static Path marker(Path file) {
        return file.resolveSibling(nameOf(file) + USED);
    }

    /** The ID of an address in a repository. */
    public static String idOf(String address) {
        return hex(digest("SHA-256").digest(address.getBytes(StandardCharsets.UTF_8)));
    }

    public static boolean isAddressId(String text) {
        return text.matches("[0-9a-f]{64}");
    }

    private Path addressPath(String id) {
        return directory.resolve("addresses").resolve(id.substring(0, 2)).resolve(id);
    }

    /** The checksum of the file at an address, {@code null} if unknown. */
    public String findChecksum(String addressId) throws IOException {
        Path file = addressPath(addressId);
        if (!Files.isRegularFile(file)) {
            return null;
        }
        String sha1 = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        return isSha1(sha1) ? sha1 : null;
    }

    public void rememberChecksum(String addressId, String sha1) throws IOException {
        Path file = addressPath(addressId);
        if (sha1.equals(findChecksum(addressId))) {
            return;
        }
        Path temporary = temporaryFile();
        Files.write(temporary, sha1.getBytes(StandardCharsets.UTF_8));
        move(temporary, file);
    }

    /** Shares a file of the local repository and remembers that it is in use. */
    public void add(String sha1, Path artifact) throws IOException {
        Path file = path(sha1);
        Path marker = marker(file);
        if (Files.exists(file) && Files.isSameFile(file, artifact)) {
            if (Files.exists(marker)
                    && Files.getLastModifiedTime(marker).toMillis() > System.currentTimeMillis() - TOUCH_MILLIS) {
                return;
            }
        } else {
            Path link = temporaryFile();
            Files.delete(link);
            try {
                Files.createLink(link, artifact);
            } catch (IOException | UnsupportedOperationException e) {
                Files.copy(artifact, link); // the repository is on another file system
            }
            move(link, file);
        }
        Files.write(marker, artifact.toAbsolutePath().toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Takes over a complete download, unless it is not what it should be. */
    public Path adopt(String sha1, Path download) throws IOException {
        if (!sha1.equals(sha1Of(download))) {
            Files.delete(download);
            throw new IOException("wrong checksum");
        }
        Path file = path(sha1);
        move(download, file);
        Files.write(marker(file), new byte[0]);
        return file;
    }

    public void remove(String sha1) throws IOException {
        Files.deleteIfExists(path(sha1));
        Files.deleteIfExists(marker(path(sha1)));
    }

    public Path temporaryFile() throws IOException {
        Path temporary = directory.resolve("tmp");
        Files.createDirectories(temporary);
        return Files.createTempFile(temporary, "download", null);
    }

    /** The ID in the name of a shared file or address. */
    public static String nameOf(Path file) {
        return Objects.toString(file.getFileName(), "");
    }

    private static void move(Path from, Path to) throws IOException {
        Files.createDirectories(Objects.requireNonNull(to.getParent()));
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.deleteIfExists(from); // moving a hard link over another one to the same file does nothing
    }

    public static String sha1Of(Path file) throws IOException {
        MessageDigest digest = digest("SHA-1");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[BUFFER];
            for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
                digest.update(buffer, 0, n);
            }
        }
        return hex(digest.digest());
    }

    private static String hex(byte[] bytes) {
        StringBuilder hex = new StringBuilder();
        for (byte b : bytes) {
            hex.append(String.format(Locale.ROOT, "%02x", b));
        }
        return hex.toString();
    }

    @SuppressWarnings("lgtm[jenkins/unsafe-hash]")
    private static MessageDigest digest(String algorithm) {
        try {
            return MessageDigest.getInstance(algorithm); // SHA-1 is what Maven repositories have for every file
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The shared files, named by their SHA-1. */
    public List<Path> list() throws IOException {
        return list("files");
    }

    /** The known addresses, named by their ID. */
    public List<Path> listAddresses() throws IOException {
        return list("addresses");
    }

    private List<Path> list(String kind) throws IOException {
        List<Path> files = new ArrayList<>();
        Path root = directory.resolve(kind);
        if (!Files.isDirectory(root)) {
            return files;
        }
        try (DirectoryStream<Path> groups = Files.newDirectoryStream(root)) {
            for (Path group : groups) {
                try (DirectoryStream<Path> entries = Files.newDirectoryStream(group)) {
                    for (Path entry : entries) {
                        if (!nameOf(entry).endsWith(USED)) {
                            files.add(entry);
                        }
                    }
                }
            }
        }
        return files;
    }

    /**
     * Removes what no build has used for a while.
     *
     * @param alsoLocalRepository whether to delete the file in the local repository, too
     * @return how many files were removed
     */
    public int removeUnusedSince(long millis, boolean alsoLocalRepository) throws IOException {
        int removed = 0;
        for (Path file : list()) {
            Path marker = marker(file);
            FileTime used = Files.getLastModifiedTime(Files.exists(marker) ? marker : file);
            if (used.toMillis() >= millis) {
                continue;
            }
            if (alsoLocalRepository && Files.exists(marker)) {
                String artifact = new String(Files.readAllBytes(marker), StandardCharsets.UTF_8);
                Path local = directory.resolve(artifact);
                // only the very same file, whatever is written in the marker
                if (!artifact.isEmpty() && Files.isRegularFile(local) && Files.isSameFile(local, file)) {
                    Files.delete(local);
                }
            }
            remove(nameOf(file));
            removed++;
        }
        for (Path address : listAddresses()) {
            String sha1 = findChecksum(nameOf(address));
            if (Files.getLastModifiedTime(address).toMillis() < millis && (sha1 == null || find(sha1) == null)) {
                Files.deleteIfExists(address);
            }
        }
        return removed;
    }

    /** Leftovers of builds that were killed. */
    public void removeTemporaryFilesBefore(long millis) throws IOException {
        Path temporary = directory.resolve("tmp");
        if (Files.isDirectory(temporary)) {
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(temporary)) {
                for (Path entry : entries) {
                    if (Files.getLastModifiedTime(entry).toMillis() < millis) {
                        Files.deleteIfExists(entry);
                    }
                }
            }
        }
    }
}
