package io.jenkins.plugins.mavenstep;

import hudson.console.LineTransformationOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Passes the output on to the build log, without passwords, and remembers the errors. */
class BuildOutput extends LineTransformationOutputStream {
    private static final Pattern ERROR = Pattern.compile("(?:\\[(?:ERROR|FATAL)] )+(.*)");
    /** After this line, Maven only explains its own options. */
    private static final String END_OF_ERRORS = "To see the full stack trace";

    private static final int MAX_ERRORS = 20;

    private final OutputStream log;
    private final Collection<String> secrets;
    private final List<String> errors = new ArrayList<>();
    private boolean complete;

    BuildOutput(OutputStream log, Collection<String> secrets) {
        this.log = log;
        this.secrets = secrets;
    }

    @Override
    protected void eol(byte[] bytes, int length) throws IOException {
        String line = Text.mask(new String(bytes, 0, length, StandardCharsets.UTF_8), secrets);
        log.write(line.getBytes(StandardCharsets.UTF_8));
        rememberError(line.strip());
    }

    private void rememberError(String line) {
        Matcher error = ERROR.matcher(line);
        if (complete || !error.matches()) {
            return;
        }
        complete = error.group(1).startsWith(END_OF_ERRORS) || errors.size() == MAX_ERRORS;
        if (!complete) {
            errors.add(error.group(1).strip());
        }
    }

    @Override
    public void flush() throws IOException {
        log.flush();
    }

    /** Lines Maven marked as errors; all there is if Maven ended before the event spy ran. */
    String getErrors() {
        return String.join("\n", errors);
    }
}
