package io.quarkiverse.mutationtesting.runtime;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The name of a test in the report.
 */
public final class TestName {

    private static final Pattern SEGMENT = Pattern.compile("\\[([^:\\]]+):([^\\]]*)\\]");

    private TestName() {
    }

    /**
     * The name of the test with the given JUnit unique id. It is the same in every repetition of the
     * test class, so that a failure with a mutant can be compared with the run without one.
     */
    public static String of(String uniqueId) {
        StringBuilder name = new StringBuilder();
        Matcher segment = SEGMENT.matcher(uniqueId);
        while (segment.find()) {
            String value = segment.group(2);
            switch (segment.group(1)) {
                case "engine", "class-template-invocation" -> {
                }
                case "class", "class-template" -> name.append(value);
                case "nested-class", "nested-class-template" -> name.append('$').append(value);
                case "method", "test-template", "test-factory" -> name.append('#').append(value);
                default -> name.append('[').append(value).append(']');
            }
        }
        return name.toString();
    }
}
