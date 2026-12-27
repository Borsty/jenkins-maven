package io.jenkins.plugins.mavenstep;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class BuildOutputTest {
    @Test
    void hidesSecretsAndRemembersErrors() throws Exception {
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        BuildOutput output = new BuildOutput(log, List.of("pass-77"));
        output.write("""
                [INFO] password pass-77 ü
                [ERROR] [ERROR] Some problems:
                [FATAL] Non-readable POM pass-77
                [ERROR] To see the full stack trace of the errors, use -e
                [ERROR] [Help 1] http""".getBytes(StandardCharsets.UTF_8));
        output.forceEol();
        assertEquals(
                "[INFO] password **** ü",
                log.toString(StandardCharsets.UTF_8).lines().findFirst().orElseThrow());
        assertEquals("Some problems:\nNon-readable POM ****", output.getErrors());
    }
}
