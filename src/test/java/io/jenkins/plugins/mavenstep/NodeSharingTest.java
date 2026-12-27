package io.jenkins.plugins.mavenstep;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import hudson.FilePath;
import hudson.Functions;
import hudson.model.Result;
import hudson.slaves.DumbSlave;
import io.jenkins.plugins.mavenstep.sharing.ArtifactStore;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

/** Two nodes with a local repository each, and a remote repository that counts its requests. */
@WithJenkins
class NodeSharingTest {
    private static final String JAR = "/demo/lib/1/lib-1.jar";
    private static final String POM = "/demo/lib/1/lib-1.pom";

    private final Map<String, byte[]> repository = new ConcurrentHashMap<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private JenkinsRule j;
    private HttpServer server;

    @BeforeEach
    void setUp(JenkinsRule rule) throws Exception {
        Assumptions.assumeFalse(Functions.isWindows());
        j = rule;
        ByteArrayOutputStream jar = new ByteArrayOutputStream();
        try (JarOutputStream out = new JarOutputStream(jar)) {
            out.putNextEntry(new ZipEntry("hello.txt"));
            out.write("hello".getBytes(StandardCharsets.UTF_8));
        }
        publish(JAR, jar.toByteArray());
        publish(
                POM,
                "<project><modelVersion>4.0.0</modelVersion><groupId>demo</groupId><artifactId>lib</artifactId><version>1</version></project>"
                        .getBytes(StandardCharsets.UTF_8));
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                requests.add(path);
                byte[] content = repository.get(path);
                exchange.sendResponseHeaders(content == null ? 404 : 200, content == null ? -1 : content.length);
                if (content != null) {
                    exchange.getResponseBody().write(content);
                }
            }
        });
        server.start();
    }

    private void publish(String path, byte[] content) throws Exception {
        repository.put(path, content);
        repository.put(path + ".sha1", sha1(content).getBytes(StandardCharsets.UTF_8));
    }

    private static String sha1(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(content));
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private void share(boolean trust) {
        NodeSharing sharing = new NodeSharing();
        sharing.setPort(0);
        sharing.setTrustNodes(trust);
        MavenConfiguration.get().setSharing(sharing);
    }

    private DumbSlave node(String name) throws Exception {
        DumbSlave node = j.createSlave(name, name, null);
        j.waitOnline(node);
        long deadline = System.currentTimeMillis() + 30_000;
        while (!ShareNodes.get().getAddresses().containsKey(name) && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        return node;
    }

    /** The library is a build extension, so Maven needs it before any plugin. */
    private WorkflowRun build(String node, String step) throws Exception {
        requests.clear();
        WorkflowJob job = j.createProject(WorkflowJob.class);
        String pom = "<project><modelVersion>4.0.0</modelVersion><groupId>demo</groupId><artifactId>app</artifactId>"
                + "<version>1</version><packaging>pom</packaging><pluginRepositories><pluginRepository><id>demo</id>"
                + "<url>http://localhost:" + server.getAddress().getPort() + "</url></pluginRepository>"
                + "</pluginRepositories><build><extensions><extension><groupId>demo</groupId>"
                + "<artifactId>lib</artifactId><version>1</version></extension></extensions></build></project>";
        job.setDefinition(new CpsFlowDefinition(
                "node('" + node + "') {\nwriteFile file: 'pom.xml', text: '''" + pom + "'''\n" + step + "\n}", true));
        return j.buildAndAssertStatus(Result.SUCCESS, job);
    }

    private static final String STEP = "maven goals: 'validate', localRepository: '.m2'";

    private static Path files(DumbSlave node) {
        FilePath root = node.getRootPath();
        return Path.of(root.getRemote(), "caches", "maven-share");
    }

    @Test
    void takesFilesFromTheOtherNode() throws Exception {
        share(false);
        DumbSlave a = node("a");
        node("b");
        j.assertLogContains("0 from other nodes", build("a", STEP));
        assertTrue(requests.contains(JAR));
        String sha1 = sha1(repository.get(JAR));
        ArtifactStore store = new ArtifactStore(files(a));
        assertEquals(sha1, ArtifactStore.sha1Of(store.find(sha1)));

        WorkflowRun second = build("b", STEP);
        j.assertLogContains("Shared artifacts: 1 from other nodes", second);
        assertFalse(requests.contains(JAR), requests.toString());
        assertTrue(requests.contains(JAR + ".sha1"), requests.toString());

        String page = j.createWebClient().goTo("manage/maven-share/").asNormalizedText();
        assertTrue(page.contains("1 file, 0.0 MB"), page);

        // a new workspace on the same node
        j.assertLogContains("1 from this node, 0 downloaded", build("b", STEP));
        // a plain mvn
        j.assertLogContains(
                "1 from this node, 0 downloaded",
                build("a", "mavenEnv(localRepository: '.m2') { sh 'mvn -B validate' }"));
    }

    @Test
    void doesNotAcceptAnotherFile() throws Exception {
        share(false);
        DumbSlave a = node("a");
        node("b");
        build("a", STEP);
        Path shared = new ArtifactStore(files(a)).find(sha1(repository.get(JAR)));
        Files.delete(shared);
        Files.writeString(shared, "something else");
        j.assertLogContains("0 from other nodes (0.0 MB), 0 from this node, 1 downloaded", build("b", STEP));
        assertTrue(requests.contains(JAR));
    }

    @Test
    void trustedNodesReplaceTheRepository() throws Exception {
        share(true);
        node("a");
        node("b");
        build("a", STEP);
        assertTrue(requests.contains(POM));
        j.assertLogContains("Shared artifacts: 2 from other nodes", build("b", STEP));
        assertEquals(List.of(), requests);
    }

    @Test
    void onlyNodesMayAsk() throws Exception {
        share(false);
        node("a");
        String address = ShareNodes.get().getAddresses().get("a");
        HttpURLConnection connection = (HttpURLConnection)
                URI.create("http://" + address + "/index").toURL().openConnection();
        assertEquals(403, connection.getResponseCode());
        MavenConfiguration.get().setSharing(null);
        long deadline = System.currentTimeMillis() + 30_000;
        while (!ShareNodes.get().getAddresses().isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        j.assertLogNotContains("Shared artifacts", build("a", STEP));
    }

    @Test
    void removesWhatNobodyUses() throws Exception {
        share(false);
        DumbSlave a = node("a");
        build("a", STEP);
        ArtifactStore store = new ArtifactStore(files(a));
        String sha1 = sha1(repository.get(JAR));
        Path marker = store.find(sha1).resolveSibling(sha1 + ".used");
        Path local = Path.of(Files.readString(marker));
        assertTrue(Files.isSameFile(local, store.find(sha1)));

        NodeSharing sharing = MavenConfiguration.get().getSharing();
        ShareNodes.get().cleanUp(sharing);
        assertTrue(Files.exists(store.find(sha1)));
        Files.setLastModifiedTime(marker, FileTime.fromMillis(0));
        sharing.setCleanLocalRepository(true);
        ShareNodes.get().cleanUp(sharing);
        assertNull(store.find(sha1));
        assertFalse(Files.exists(local));
        assertTrue(Files.exists(local.resolveSibling("lib-1.pom")));
    }

    @Test
    void configurationForm() throws Exception {
        share(true);
        MavenConfiguration.get().getSharing().setKeepDays(3);
        j.configRoundtrip();
        NodeSharing sharing = MavenConfiguration.get().getSharing();
        assertTrue(sharing.isTrustNodes());
        assertEquals(3, sharing.getKeepDays());
        assertEquals(0, sharing.getPort());
        MavenConfiguration.get().setSharing(null);
        j.configRoundtrip();
        assertNull(MavenConfiguration.get().getSharing());
    }
}
