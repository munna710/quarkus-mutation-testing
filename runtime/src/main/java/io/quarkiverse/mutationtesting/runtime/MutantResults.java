package io.quarkiverse.mutationtesting.runtime;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Records how every test ended and which mutant was switched on while it ran, so that a failing test is
 * counted for its mutant whatever the name of the class that reports it. A test of a nested class, for
 * one, is reported under the class it was written in and not under the test class that switched the
 * mutant on.
 * <p>
 * Nothing is recorded unless a file is named, by the system property or by the environment variable.
 * Every line of the file is the active mutant, the test class, the test method, the status and the time
 * in milliseconds, separated by tabs. The mutant is empty when none was active, and the method is empty
 * when the test class itself failed.
 */
public final class MutantResults {

    public static final String FILE_PROPERTY = "io.quarkiverse.mutationtesting.results-file";

    public static final String FILE_ENVIRONMENT_VARIABLE = "QUARKUS_MUTATION_TESTING_RESULTS_FILE";

    private MutantResults() {
    }

    static boolean isRecording() {
        return file() != null;
    }

    static synchronized void finished(String mutant, String testClass, String testMethod, String status, long millis) {
        String file = file();
        if (file == null) {
            return;
        }
        String line = String.join("\t", mutant == null ? "" : mutant, testClass, testMethod, status, String.valueOf(millis));
        try {
            Files.writeString(Path.of(file), line + System.lineSeparator(), StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not record the result of a test in " + file, e);
        }
    }

    private static String file() {
        return System.getProperty(FILE_PROPERTY, System.getenv(FILE_ENVIRONMENT_VARIABLE));
    }
}
