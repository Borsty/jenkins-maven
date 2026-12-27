package io.jenkins.plugins.mavenstep;

import hudson.remoting.VirtualChannel;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.stream.XMLStreamException;
import jenkins.MasterToSlaveFileCallable;

/** Copies the reports that this build wrote into one directory on the agent and counts the tests. */
class CollectTestReports extends MasterToSlaveFileCallable<ArrayList<ModuleTests>> {
    private static final long serialVersionUID = 1L;
    private static final long FILE_TIME_PRECISION = 1000;

    private final ArrayList<TestRun> runs;

    CollectTestReports(List<TestRun> runs) {
        this.runs = new ArrayList<>(runs);
    }

    @Override
    public ArrayList<ModuleTests> invoke(File target, VirtualChannel channel) throws IOException {
        Files.createDirectories(target.toPath());
        Map<String, ModuleTests> byModule = new LinkedHashMap<>();
        Set<File> seen = new HashSet<>(); // several executions may share a directory
        for (TestRun run : runs) {
            File[] files = new File(run.directory()).listFiles((dir, name) -> name.matches("TEST-.*\\.xml"));
            if (files == null) {
                continue; // no tests in this module
            }
            for (File file : files) {
                if (isFrom(run, file) && seen.add(file)) {
                    Files.copy(file.toPath(), new File(target, seen.size() + "-" + file.getName()).toPath());
                    count(file, byModule.computeIfAbsent(run.module(), ModuleTests::new));
                }
            }
        }
        return new ArrayList<>(byModule.values());
    }

    private static boolean isFrom(TestRun run, File file) {
        return file.lastModified() / FILE_TIME_PRECISION >= run.startMillis() / FILE_TIME_PRECISION;
    }

    private static void count(File file, ModuleTests tests) throws IOException {
        try {
            TestReportParser.parse(file, tests);
        } catch (XMLStreamException e) {
            tests.addFailure(file.getName() + " is not a complete report, maybe the test process crashed");
        }
    }
}
