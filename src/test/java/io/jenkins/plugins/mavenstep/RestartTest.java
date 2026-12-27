package io.jenkins.plugins.mavenstep;

import static org.junit.jupiter.api.Assertions.assertEquals;

import hudson.FilePath;
import java.io.File;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.jvnet.hudson.test.junit.jupiter.JenkinsSessionExtension;

class RestartTest {
    @RegisterExtension
    private final JenkinsSessionExtension sessions = new JenkinsSessionExtension();

    @Test
    void mavenGoesOnWhileJenkinsRestarts() throws Throwable {
        sessions.then(j -> {
            WorkflowJob job = j.createProject(WorkflowJob.class, "shop");
            new FilePath(new File("src/test/projects/shop")).copyRecursiveTo(j.jenkins.getWorkspaceFor(job));
            job.setDefinition(new CpsFlowDefinition(
                    "node { echo \"passed: ${maven('clean test -Dsleep=15000').tests.passed}\" }", true));
            j.waitForMessage("Running shop.VoucherTest", job.scheduleBuild2(0).waitForStart());
        });
        sessions.then(j -> {
            WorkflowRun build =
                    j.jenkins.getItemByFullName("shop", WorkflowJob.class).getBuildByNumber(1);
            j.assertBuildStatusSuccess(j.waitForCompletion(build));
            j.assertLogContains("following Maven again", build);
            j.assertLogContains("passed: 2", build);
            assertEquals(1, build.getLog().split("Running shop.VoucherTest", -1).length - 1, "no output twice");
        });
    }
}
