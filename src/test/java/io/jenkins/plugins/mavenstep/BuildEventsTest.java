package io.jenkins.plugins.mavenstep;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class BuildEventsTest {
    private final MavenReport report = new MavenReport("mvn verify");
    private final BuildEvents events = new BuildEvents(report, message -> message.replace("/ws/", ""));

    @Test
    void readsModulesAndTheFailure() throws Exception {
        events.read("""
                {"type":"session","maven":"3.9.16","java":"21","groupId":"g","artifactId":"shop","version":"1.8","modules":["g:api","g:service","g:web"]}
                {"type":"module","module":"g:api","status":"SUCCESSFUL","millis":1000}
                {"type":"mojo","module":"g:service","plugin":"maven-compiler-plugin","goal":"compile","status":"FAILED","start":1,"millis":5,"message":"/ws/A.java:[3,5] cannot find symbol\\n\\n-> [Help 1]"}
                {"type":"module","module":"g:service","status":"FAILED","millis":4000}
                {"type":"future"}
                {"type":"mod""");
        assertEquals("shop 1.8", report.getProject());
        assertEquals(
                List.of(Status.SUCCESSFUL, Status.FAILED, Status.SKIPPED),
                report.getModules().stream().map(MavenModule::getStatus).toList());
        assertEquals(25, report.percentOfSlowest(report.getModules().get(0)));
        assertEquals("compiler:compile in service: A.java:[3,5] cannot find symbol", report.summarize());
        assertEquals(1, report.getFailures().get(0).getLines().size());
    }

    @Test
    void shortensPluginNames() throws Exception {
        for (String plugin : List.of("maven-jar-plugin", "jar-maven-plugin")) {
            events.read("{\"type\":\"mojo\",\"module\":\"g:a\",\"plugin\":\"" + plugin
                    + "\",\"goal\":\"jar\",\"status\":\"FAILED\"}");
        }
        assertEquals(
                List.of("jar:jar in a", "jar:jar in a"),
                report.getFailures().stream().map(BuildFailure::getTitle).toList());
    }
}
