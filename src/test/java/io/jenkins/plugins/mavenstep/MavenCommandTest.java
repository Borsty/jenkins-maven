package io.jenkins.plugins.mavenstep;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jenkinsci.plugins.durabletask.BourneShellScript;
import org.jenkinsci.plugins.durabletask.WindowsBatchScript;
import org.junit.jupiter.api.Test;

class MavenCommandTest {
    @Test
    void buildsTheCommandLine() {
        MavenStep step = new MavenStep("clean verify -T 1C");
        step.setProfiles(Arrays.asList("ci", "it"));
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("revision", 1.2);
        properties.put("tag", null);
        step.setProperties(properties);
        step.setOnTestFailure("unstable");
        MavenCommand command = new MavenCommand(step, "mvn", List.of("--settings", "/tmp/s.xml"));
        assertEquals(
                "mvn clean verify -T 1C -Pci,it -Drevision=1.2 -Dmaven.test.failure.ignore=true", command.toString());
        String script = ((BourneShellScript) command.toTask(true)).getScript();
        assertTrue(script.contains("'--settings' '/tmp/s.xml' 'clean' 'verify'"), script);
    }

    @Test
    void valuesCannotInjectCommands() {
        MavenStep step = new MavenStep("verify");
        step.setProperties(Map.of("a", "'; rm -rf $HOME `x`"));
        MavenCommand command = new MavenCommand(step, "mvn", List.of());
        String script = ((BourneShellScript) command.toTask(true)).getScript();
        assertTrue(script.contains("'-Da='\\''; rm -rf $HOME `x`'"), script);
        assertEquals("\"-Da=%%PATH%% & \"\"x\"\"\"", MavenCommand.quoteForBatch("-Da=%PATH% & \"x\""));
        assertFalse(((WindowsBatchScript) command.toTask(false)).getScript().isEmpty());
    }

    @Test
    void unknownPolicy() {
        MavenStep step = new MavenStep("verify");
        assertThrows(IllegalArgumentException.class, () -> step.setOnTestFailure("ignore"));
    }
}
