package io.jenkins.plugins.mavenstep;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hudson.FilePath;
import hudson.Functions;
import hudson.model.Result;
import hudson.tasks.junit.TestResultAction;
import java.io.File;
import java.util.List;
import org.jenkinsci.plugins.configfiles.GlobalConfigFiles;
import org.jenkinsci.plugins.configfiles.maven.MavenSettingsConfig;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

/** Runs the Maven that is on the PATH. */
@WithJenkins
class MavenStepTest {
    private JenkinsRule j;
    private WorkflowJob job;

    @BeforeEach
    void setUp(JenkinsRule rule) throws Exception {
        j = rule;
        job = j.createProject(WorkflowJob.class, "shop");
        FilePath workspace = j.jenkins.getWorkspaceFor(job);
        new FilePath(new File("src/test/projects/shop")).copyRecursiveTo(workspace);
    }

    private WorkflowRun run(Result expected, String script) throws Exception {
        job.setDefinition(new CpsFlowDefinition("node {\n" + script + "\n}", true));
        return j.buildAndAssertStatus(expected, job);
    }

    private static MavenReport report(WorkflowRun build) {
        return build.getAction(MavenAction.class).getReports().get(0);
    }

    @Test
    void successfulBuild() throws Exception {
        WorkflowRun build = run(Result.SUCCESS, """
                def r = maven goals: 'clean test', properties: [revision: '1.8', unset: null]
                echo "${r.artifactId} ${r.version}: ${r.tests.passed} passed"
                """);
        j.assertLogContains("shop 1.8: 2 passed", build);
        j.assertLogContains("[Maven] mvn clean test -Drevision=1.8", build);
        assertEquals(
                List.of("shop", "shop-api", "shop-service"),
                report(build).getModules().stream().map(MavenModule::getName).toList());
        assertEquals(2, build.getAction(TestResultAction.class).getTotalCount());
        FilePath temp = j.jenkins.getWorkspaceFor(job).sibling("shop@tmp");
        assertTrue(temp.list().stream().noneMatch(f -> f.getName().startsWith("maven-")), "cleaned up");
    }

    @Test
    void failedTestExplainsTheBuild() throws Exception {
        WorkflowRun build = run(Result.FAILURE, "maven 'clean test -Dvoucher=broken'");
        j.assertLogContains("ERROR: surefire:test in shop-api: 1 test(s) failed", build);
        assertEquals(1, build.getAction(TestResultAction.class).getFailCount());
        assertEquals(Status.SKIPPED, report(build).getModules().get(2).getStatus());
        String page = j.createWebClient().getPage(build, "maven-step").asNormalizedText();
        assertTrue(page.contains("VoucherTest.appliesVoucher:10  expected:<[ok]> but was:<[broken]>"), page);
        assertTrue(j.createWebClient().getPage(build).asNormalizedText().contains("surefire:test in shop-api"));
    }

    @Test
    void failedTestsCanBeUnstable() throws Exception {
        WorkflowRun build = run(Result.UNSTABLE, """
                def r = maven goals: 'clean test', properties: [voucher: 'broken'], onTestFailure: 'unstable'
                echo "failed=${r.tests.failed}"
                """);
        j.assertLogContains("failed=1", build);
        assertEquals(Status.UNSTABLE, report(build).getModules().get(1).getStatus());
        assertEquals(Status.SUCCESSFUL, report(build).getModules().get(2).getStatus());
    }

    @Test
    void compilerErrorIsTheReason() throws Exception {
        WorkflowRun build = run(Result.FAILURE, """
                writeFile file: 'service/src/main/java/shop/Broken.java', text: 'package shop; class Broken { Missing m; }'
                maven 'clean compile'
                """);
        String reason = report(build).getFailures().get(0).getLines().toString();
        assertEquals(
                "compiler:compile in shop-service",
                report(build).getFailures().get(0).getTitle());
        assertTrue(reason.contains("service/src/main/java/shop/Broken.java:[1,"), reason);
        assertFalse(reason.contains(j.jenkins.getWorkspaceFor(job).getRemote()), reason);
    }

    @Test
    void failuresBeforeTheFirstModule() throws Exception {
        WorkflowRun build = run(Result.FAILURE, "writeFile file: 'pom.xml', text: '<project>'\nmaven 'verify'");
        assertFalse(report(build).getFailures().get(0).getLines().isEmpty());
        build = run(Result.FAILURE, "maven '--no-such-option'");
        assertFalse(report(build).getFailures().get(0).getLines().isEmpty());
    }

    @Test
    void usesManagedSettings() throws Exception {
        String settings = "<settings><profiles><profile><id>p</id><properties><revision>from-settings</revision>"
                + "</properties></profile></profiles><activeProfiles><activeProfile>p</activeProfile></activeProfiles></settings>";
        GlobalConfigFiles.get().save(new MavenSettingsConfig("company", "Company", "", settings, true, List.of()));
        MavenConfiguration.get().setSettings("company");
        j.assertLogContains(
                "version=from-settings", run(Result.SUCCESS, "echo \"version=${maven('validate').version}\""));
        j.assertLogContains(
                "No settings file with the ID \"other\"",
                run(Result.FAILURE, "maven goals: 'validate', settings: 'other'"));
        j.assertLogContains("No Maven named \"4\"", run(Result.FAILURE, "maven goals: 'validate', maven: '4'"));
    }

    @Test
    void otherToolsGetTheSameMaven() throws Exception {
        String settings = "<settings><profiles><profile><id>p</id><properties><revision>from-settings</revision>"
                + "</properties></profile></profiles><activeProfiles><activeProfile>p</activeProfile></activeProfiles></settings>";
        GlobalConfigFiles.get().save(new MavenSettingsConfig("company", "Company", "", settings, true, List.of()));
        WorkflowRun b = run(
                Result.SUCCESS,
                "mavenEnv(settings: 'company') { sh 'mvn -B validate -pl . \"-Dx=a b\"; command -v mvn > where' }\n"
                        + "sh 'test ! -e \"$(cat where)\" && echo settings are gone'");
        j.assertLogContains("from-settings", b);
        j.assertLogContains("BUILD SUCCESS", b);
        j.assertLogContains("settings are gone", b);
    }

    @Test
    void abortStopsMaven() throws Exception {
        job.setDefinition(new CpsFlowDefinition("node { maven 'clean test -Dsleep=60000' }", true));
        WorkflowRun build = job.scheduleBuild2(0).waitForStart();
        j.waitForMessage("Running shop.VoucherTest", build);
        build.getExecutor().interrupt();
        j.assertBuildStatus(Result.ABORTED, j.waitForCompletion(build));
        if (!Functions.isWindows()) {
            boolean running = ProcessHandle.allProcesses()
                    .map(process -> process.info().commandLine().orElse(""))
                    .anyMatch(line -> line.contains("-Dsleep=60000"));
            assertFalse(running);
        }
    }

    @Test
    void configurationForm() throws Exception {
        GlobalConfigFiles.get().save(new MavenSettingsConfig("company", "Company", "", "<settings/>", true, List.of()));
        MavenConfiguration.get().setSettings("company");
        j.configRoundtrip();
        assertEquals("company", MavenConfiguration.get().getSettings());
    }
}
