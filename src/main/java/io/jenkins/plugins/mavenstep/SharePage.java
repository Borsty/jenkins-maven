package io.jenkins.plugins.mavenstep;

import hudson.Extension;
import hudson.model.ManagementLink;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import jenkins.model.Jenkins;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/** <i>Manage Jenkins » Shared Maven artifacts</i>: which nodes take part and what they have. */
@Extension
@Restricted(NoExternalUse.class)
public class SharePage extends ManagementLink {
    /** Hidden if nothing is shared. */
    @Override
    public String getIconFileName() {
        return isEnabled() ? "symbol-cube" : null;
    }

    @Override
    public String getDisplayName() {
        return "Shared Maven artifacts";
    }

    @Override
    public String getDescription() {
        return "Which nodes give each other the files that Maven has downloaded.";
    }

    @Override
    public String getUrlName() {
        return "maven-share";
    }

    @Override
    public Category getCategory() {
        return Category.STATUS;
    }

    public boolean isEnabled() {
        return MavenConfiguration.get().getSharing() != null;
    }

    public List<Row> getRows() throws InterruptedException {
        Jenkins.get().checkPermission(Jenkins.ADMINISTER);
        List<Row> rows = new ArrayList<>();
        for (Map.Entry<String, String> node : ShareNodes.get().getAddresses().entrySet()) {
            rows.add(new Row(node.getKey(), node.getValue(), ShareNodes.get().readUsage(node.getKey())));
        }
        return rows;
    }

    /** One node. */
    @Restricted(NoExternalUse.class)
    public static class Row {
        private final String name;
        private final String address;
        private final ShareTasks.Usage usage;

        Row(String name, String address, ShareTasks.Usage usage) {
            this.name = name;
            this.address = address;
            this.usage = usage;
        }

        public String getName() {
            return name;
        }

        public String getAddress() {
            return address;
        }

        public String getStored() {
            return usage == null ? "no answer" : describe(usage.files(), usage.bytes());
        }

        public String getSent() {
            return usage == null ? "" : describe(usage.sentFiles(), usage.sentBytes());
        }

        private static String describe(long files, long bytes) {
            return files + (files == 1 ? " file, " : " files, ") + Text.size(bytes);
        }
    }
}
