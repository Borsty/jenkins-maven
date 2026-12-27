package io.jenkins.plugins.mavenstep;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** Reads the part of a Surefire report that explains a failure in one line. */
class TestReportParser {
    private static final int MAX_MESSAGE = 300;

    private final XMLStreamReader xml;
    private final ModuleTests tests;
    private String className;
    private String testName;
    private boolean failed;
    private boolean skipped;

    private TestReportParser(XMLStreamReader xml, ModuleTests tests) {
        this.xml = xml;
        this.tests = tests;
    }

    static void parse(File file, ModuleTests tests) throws IOException, XMLStreamException {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try (InputStream in = Files.newInputStream(file.toPath())) {
            new TestReportParser(factory.createXMLStreamReader(in), tests).parse();
        }
    }

    private void parse() throws XMLStreamException {
        while (xml.hasNext()) {
            int event = xml.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                start();
            } else if (event == XMLStreamConstants.END_ELEMENT
                    && xml.getLocalName().equals("testcase")) {
                tests.getCounts().add(failed, skipped);
            }
        }
    }

    private void start() throws XMLStreamException {
        switch (xml.getLocalName()) {
            case "testcase" -> {
                className = attribute("classname");
                testName = attribute("name");
                failed = false;
                skipped = false;
            }
            case "failure", "error" -> {
                String message = attribute("message");
                String type = attribute("type");
                String stackTrace = xml.getElementText();
                if (!failed) {
                    tests.addFailure(describe(message.isBlank() ? type : message, stackTrace));
                }
                failed = true;
            }
            case "skipped" -> skipped = true;
            default -> {
                // properties, output and tests that passed on a second try
            }
        }
    }

    private String attribute(String name) {
        String value = xml.getAttributeValue(null, name);
        return value == null ? "" : value;
    }

    private String describe(String message, String stackTrace) {
        String simpleName = className.substring(className.lastIndexOf('.') + 1);
        String firstLine = message.strip().lines().findFirst().orElse("");
        String cut = firstLine.length() > MAX_MESSAGE ? firstLine.substring(0, MAX_MESSAGE) + "…" : firstLine;
        return simpleName + "." + testName + lineNumber(stackTrace) + "  " + cut;
    }

    private String lineNumber(String stackTrace) {
        Matcher frame = Pattern.compile("at (?:.*/)?" + Pattern.quote(className) + "[.$].*\\(.*:(\\d+)\\)")
                .matcher(stackTrace);
        return frame.find() ? ":" + frame.group(1) : "";
    }
}
