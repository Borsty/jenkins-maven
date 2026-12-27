package io.jenkins.plugins.mavenstep.spy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Collection;

/** Appends JSON objects to a file. Maven has no JSON library a spy could rely on. */
class EventWriter {
    private final Path file;

    EventWriter(String file) {
        this.file = Paths.get(file);
    }

    /** @param namesAndValues alternating; values are strings, numbers, collections or {@code null} */
    synchronized void write(Object... namesAndValues) throws IOException {
        StringBuilder json = new StringBuilder("{");
        for (int i = 0; i < namesAndValues.length; i += 2) {
            json.append(i == 0 ? "" : ",");
            appendString(json, namesAndValues[i].toString());
            json.append(':');
            appendValue(json, namesAndValues[i + 1]);
        }
        json.append("}\n");
        Files.write(
                file,
                json.toString().getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
    }

    private static void appendValue(StringBuilder json, Object value) {
        if (value == null || value instanceof Number) {
            json.append(value);
        } else if (value instanceof Collection) {
            String separator = "[";
            for (Object element : (Collection<?>) value) {
                json.append(separator);
                appendValue(json, element);
                separator = ",";
            }
            json.append(((Collection<?>) value).isEmpty() ? "[]" : "]");
        } else {
            appendString(json, value.toString());
        }
    }

    private static void appendString(StringBuilder json, String value) {
        json.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                json.append('\\').append(c);
            } else if (c < ' ') {
                json.append(String.format("\\u%04x", (int) c));
            } else {
                json.append(c);
            }
        }
        json.append('"');
    }
}
