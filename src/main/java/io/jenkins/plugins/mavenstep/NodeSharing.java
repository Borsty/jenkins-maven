package io.jenkins.plugins.mavenstep;

import hudson.Extension;
import hudson.model.AbstractDescribableImpl;
import hudson.model.Descriptor;
import hudson.util.FormValidation;
import jenkins.model.Jenkins;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.interceptor.RequirePOST;

/** How nodes share the artifacts that Maven has downloaded. */
public class NodeSharing extends AbstractDescribableImpl<NodeSharing> {
    static final int DEFAULT_PORT = 8317;
    static final int DEFAULT_KEEP_DAYS = 14;

    private int port = DEFAULT_PORT;
    private int keepDays = DEFAULT_KEEP_DAYS;
    private boolean trustNodes;
    private boolean cleanLocalRepository;

    @DataBoundConstructor
    public NodeSharing() {
        // everything has a default
    }

    public int getPort() {
        return port;
    }

    /** The other nodes have to reach it; 0 for any free port. */
    @DataBoundSetter
    public void setPort(int port) {
        this.port = port >= 0 && port <= 65535 ? port : DEFAULT_PORT;
    }

    public int getKeepDays() {
        return keepDays;
    }

    /** Days after which a file that no build has used is removed. */
    @DataBoundSetter
    public void setKeepDays(int keepDays) {
        this.keepDays = keepDays > 0 ? keepDays : DEFAULT_KEEP_DAYS;
    }

    public boolean isTrustNodes() {
        return trustNodes;
    }

    /** Also take POMs and checksums from other nodes, so the repository is not asked at all. */
    @DataBoundSetter
    public void setTrustNodes(boolean trustNodes) {
        this.trustNodes = trustNodes;
    }

    public boolean isCleanLocalRepository() {
        return cleanLocalRepository;
    }

    /** Whether unused files are also deleted in the local Maven repository. */
    @DataBoundSetter
    public void setCleanLocalRepository(boolean cleanLocalRepository) {
        this.cleanLocalRepository = cleanLocalRepository;
    }

    @Extension
    public static class DescriptorImpl extends Descriptor<NodeSharing> {
        @Override
        public String getDisplayName() {
            return "Share artifacts between nodes";
        }

        @RequirePOST
        public FormValidation doCheckPort(@QueryParameter String value) {
            Jenkins.get().checkPermission(Jenkins.ADMINISTER);
            return FormValidation.validateIntegerInRange(value, 0, 65535);
        }

        @RequirePOST
        public FormValidation doCheckKeepDays(@QueryParameter String value) {
            Jenkins.get().checkPermission(Jenkins.ADMINISTER);
            return FormValidation.validatePositiveInteger(value);
        }
    }
}
