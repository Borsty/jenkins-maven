package io.jenkins.plugins.mavenstep;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

final class Text {
    private static final String MASK = "****";

    private Text() {}

    static String mask(String text, Collection<String> secrets) {
        String masked = text;
        for (String secret : secrets) {
            if (secret != null && !secret.isEmpty()) {
                masked = masked.replace(secret, MASK);
            }
        }
        return masked;
    }

    static String size(long bytes) {
        return bytes < 1_000_000_000
                ? String.format(Locale.ROOT, "%.1f MB", bytes / 1e6)
                : String.format(Locale.ROOT, "%.1f GB", bytes / 1e9);
    }

    /** The first lines that say something. */
    static ArrayList<String> lines(String text, int max) {
        List<String> all = text.lines()
                .map(String::stripTrailing)
                .filter(line -> !line.isBlank() && !line.startsWith("-> [Help"))
                .toList();
        ArrayList<String> lines = new ArrayList<>(all.subList(0, Math.min(max, all.size())));
        if (all.size() > max) {
            lines.add("… " + (all.size() - max) + " more line(s) in the log");
        }
        return lines;
    }
}
