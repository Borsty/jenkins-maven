package io.jenkins.plugins.mavenstep;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CollectTestReportsTest {
    private static final String REPORT = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testsuite name="shop.CartTest" tests="4">
              <properties><property name="a" value="b"/></properties>
              <testcase name="passes" classname="shop.CartTest" time="0.1"><system-out>x</system-out></testcase>
              <testcase name="flaky" classname="shop.CartTest"><flakyFailure message="once" type="E">trace</flakyFailure></testcase>
              <testcase name="skips" classname="shop.CartTest"><skipped/></testcase>
              <testcase name="appliesVoucher" classname="shop.CartTest"><failure message="expected: &lt;1&gt; but was: &lt;2&gt;&#10;more" type="E">E: x
                at org.junit.Assert.fail(Assert.java:5)
                at shop.CartTest.appliesVoucher(CartTest.java:87)
            </failure></testcase>
            </testsuite>
            """;

    @TempDir
    private Path directory;

    private Path reports;

    @BeforeEach
    void setUp() throws Exception {
        reports = Files.createDirectories(directory.resolve("surefire-reports"));
    }

    private List<ModuleTests> collect(long start) throws Exception {
        TestRun run = new TestRun("g:cart", reports.toString(), start);
        return new CollectTestReports(List.of(run, run))
                .invoke(directory.resolve("out").toFile(), null);
    }

    @Test
    void countsAndExplains() throws Exception {
        Files.writeString(reports.resolve("TEST-shop.CartTest.xml"), REPORT);
        List<ModuleTests> found = collect(System.currentTimeMillis() - 5000);
        assertEquals("2 passed, 1 failed, 1 skipped", found.get(0).getCounts().toString());
        assertEquals(
                List.of("CartTest.appliesVoucher:87  expected: <1> but was: <2>"),
                found.get(0).getFailures());
        assertTrue(Files.exists(directory.resolve("out/1-TEST-shop.CartTest.xml")));
    }

    @Test
    void ignoresReportsOfEarlierBuilds() throws Exception {
        Files.writeString(reports.resolve("TEST-shop.CartTest.xml"), REPORT);
        assertTrue(collect(System.currentTimeMillis() + 10_000).isEmpty());
    }

    @Test
    void incompleteReport() throws Exception {
        Files.writeString(reports.resolve("TEST-shop.CartTest.xml"), REPORT.substring(0, 300));
        assertTrue(collect(0).get(0).getFailures().get(0).contains("not a complete report"));
    }
}
