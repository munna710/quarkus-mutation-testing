package io.quarkiverse.mutationtesting.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * What a run of the tests found out about every mutant of the application.
 */
public final class MutationReport {

    /**
     * The resource of the application under test that lists its mutants, as the lines of a report in
     * which no test ran yet.
     */
    public static final String MUTANTS_RESOURCE = "META-INF/quarkus-mutation-testing/mutants.tsv";

    private static final int COLUMNS = 7;

    private final Map<Mutant, Entry> entries = new LinkedHashMap<>();

    public enum Status {

        /**
         * A test that passes without a mutant failed with this one.
         */
        KILLED,

        /**
         * Every test that reaches the method passed with the mutant.
         */
        SURVIVED,

        /**
         * Only tests that also fail without a mutant failed with this one, so they do not show anything.
         */
        UNDECIDED,

        /**
         * No test reaches the method.
         */
        NO_COVERAGE,

        /**
         * The mutant cannot be switched on at run time.
         */
        NOT_SWITCHED
    }

    /**
     * @param detail the test that killed the mutant, the tests that could not decide it, or why it was not
     *        switched
     */
    public record Entry(Mutant mutant, Status status, String detail) {
    }

    /**
     * What one test class found out about a mutant that it reaches.
     *
     * @param failedWithMutant the tests of the class that failed while the mutant was switched on
     * @param failedWithoutMutant the tests of the class that failed in a run without a mutant, before or
     *        after the mutants
     */
    public static Entry verdict(Mutant mutant, Set<String> failedWithMutant, Set<String> failedWithoutMutant) {
        if (failedWithMutant.isEmpty()) {
            return new Entry(mutant, Status.SURVIVED, "");
        }
        Set<String> onlyWithMutant = new TreeSet<>(failedWithMutant);
        onlyWithMutant.removeAll(failedWithoutMutant);
        if (onlyWithMutant.isEmpty()) {
            return new Entry(mutant, Status.UNDECIDED, String.join(", ", new TreeSet<>(failedWithMutant)));
        }
        return new Entry(mutant, Status.KILLED, onlyWithMutant.iterator().next());
    }

    private MutationReport() {
    }

    /**
     * The report before any test ran: every mutant that can be switched is without coverage.
     */
    public static MutationReport of(Map<Mutant, Switchability> mutants) {
        MutationReport report = new MutationReport();
        for (Map.Entry<Mutant, Switchability> mutant : mutants.entrySet()) {
            report.entries.put(mutant.getKey(), mutant.getValue() == Switchability.SWITCHABLE
                    ? new Entry(mutant.getKey(), Status.NO_COVERAGE, "")
                    : new Entry(mutant.getKey(), Status.NOT_SWITCHED, mutant.getValue().name()));
        }
        return report;
    }

    /**
     * The report as other test classes left it.
     */
    public static MutationReport of(List<Entry> entries) {
        MutationReport report = new MutationReport();
        for (Entry entry : entries) {
            report.entries.put(entry.mutant(), entry);
        }
        return report;
    }

    /**
     * Adds what one test class found out about a mutant of the report. A mutant that one class kills is
     * killed, whatever the others say.
     */
    public void add(Entry entry) {
        Entry known = entries.get(entry.mutant());
        if (known != null && known.status() != Status.NOT_SWITCHED
                && weight(entry.status()) > weight(known.status())) {
            entries.put(entry.mutant(), entry);
        }
    }

    private static int weight(Status status) {
        return switch (status) {
            case KILLED -> 3;
            case UNDECIDED -> 2;
            case SURVIVED -> 1;
            default -> 0;
        };
    }

    /**
     * One entry for every mutant of the application.
     */
    public List<Entry> entries() {
        return new ArrayList<>(entries.values());
    }

    /**
     * One line for every entry: status, class, method, descriptor, annotation, parameter index and detail,
     * separated by tabs.
     */
    public static List<String> lines(List<Entry> entries) {
        List<String> lines = new ArrayList<>();
        for (Entry entry : entries) {
            Mutant mutant = entry.mutant();
            lines.add(String.join("\t", entry.status().name(), mutant.className(), mutant.methodName(),
                    mutant.methodDescriptor(), mutant.annotation(), Integer.toString(mutant.parameterIndex()),
                    entry.detail().replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')));
        }
        return lines;
    }

    public static List<Entry> parse(List<String> lines) {
        List<Entry> entries = new ArrayList<>();
        for (String line : lines) {
            String[] columns = line.split("\t", COLUMNS);
            if (columns.length < COLUMNS) {
                continue;
            }
            entries.add(new Entry(
                    new Mutant(columns[1], columns[2], columns[3], columns[4], Integer.parseInt(columns[5])),
                    Status.valueOf(columns[0]), columns[6]));
        }
        return entries;
    }

    public static void write(Path file, List<Entry> entries) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.write(file, lines(entries), StandardCharsets.UTF_8);
    }

    public static List<Entry> read(Path file) throws IOException {
        return parse(Files.readAllLines(file, StandardCharsets.UTF_8));
    }

    /**
     * The lines that tell the result of the run to the person who started it.
     */
    public static List<String> summary(List<Entry> entries) {
        int[] count = new int[Status.values().length];
        List<String> notKilled = new ArrayList<>();
        for (Entry entry : entries) {
            count[entry.status().ordinal()]++;
            if (entry.status() == Status.SURVIVED || entry.status() == Status.UNDECIDED
                    || entry.status() == Status.NO_COVERAGE) {
                notKilled.add("  " + entry.status() + " " + entry.mutant().name()
                        + (entry.detail().isEmpty() ? "" : ": " + entry.detail()));
            }
        }
        List<String> lines = new ArrayList<>();
        lines.add("Mutation testing: " + entries.size() + " mutants, "
                + count[Status.KILLED.ordinal()] + " killed, "
                + count[Status.SURVIVED.ordinal()] + " survived, "
                + count[Status.UNDECIDED.ordinal()] + " undecided, "
                + count[Status.NO_COVERAGE.ordinal()] + " without coverage, "
                + count[Status.NOT_SWITCHED.ordinal()] + " not switched");
        lines.addAll(notKilled);
        return lines;
    }
}
