package io.quarkiverse.mutationtesting.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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

    /**
     * Between the tests of a detail. A comma would not do, because the name of a test has the types of its
     * parameters.
     */
    private static final String SEPARATOR = "; ";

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
         * A test reaches the method, but the run was at its limit of mutants or of time before the mutant
         * was tried with every test class that reaches it.
         */
        NOT_RUN,

        /**
         * No test reaches the method.
         */
        NO_COVERAGE,

        /**
         * The mutant cannot be switched on at run time.
         */
        NOT_SWITCHED,

        /**
         * The mutant was suppressed by annotation or configuration.
         */
        SUPPRESSED
    }

    /**
     * @param detail the test that killed the mutant, the tests that could not decide it, the test classes
     *        that reach a mutant that survived or was not run, each separated by a semicolon and a space, or
     *        why it was not switched
     */
    public record Entry(Mutant mutant, Status status, String detail) {
    }

    /**
     * What one test class found out about a mutant that it reaches.
     *
     * @param reachedBy the tests of the class that reach the method of the mutant
     * @param failedWithMutant the tests of the class that failed while the mutant was switched on
     * @param failedWithoutMutant the tests of the class that failed in a run without a mutant, before or
     *        after the mutants
     */
    public static Entry verdict(Mutant mutant, Set<String> reachedBy, Set<String> failedWithMutant,
            Set<String> failedWithoutMutant) {
        Set<String> killers = new TreeSet<>(failedWithMutant);
        killers.removeAll(failedWithoutMutant);
        if (!killers.isEmpty()) {
            return new Entry(mutant, Status.KILLED, killers.iterator().next());
        }
        Set<String> cannotDecide = new TreeSet<>(reachedBy);
        cannotDecide.retainAll(failedWithoutMutant);
        if (!cannotDecide.isEmpty()) {
            return new Entry(mutant, Status.UNDECIDED, String.join(SEPARATOR, cannotDecide));
        }
        return new Entry(mutant, Status.SURVIVED, testClassesOf(reachedBy));
    }

    /**
     * What a test class says about a mutant that it reaches and was not allowed to try.
     *
     * @param reachedBy the tests of the class that reach the method of the mutant
     */
    public static Entry notRun(Mutant mutant, Set<String> reachedBy) {
        return new Entry(mutant, Status.NOT_RUN, testClassesOf(reachedBy));
    }

    private static String testClassesOf(Set<String> tests) {
        Set<String> testClasses = new TreeSet<>();
        for (String test : tests) {
            int method = test.indexOf('#');
            testClasses.add(method < 0 ? test : test.substring(0, method));
        }
        return String.join(SEPARATOR, testClasses);
    }

    private MutationReport() {
    }

    /**
     * The report before any test ran: every mutant that can be switched is without coverage.
     */
    public static MutationReport of(Map<Mutant, Switchability> mutants) {
        return of(mutants, Map.of());
    }

    /**
     * The report before any test ran: suppressed mutants stay suppressed with their reason, unswitchable
     * mutants are reported as not switched, and the rest start without coverage.
     */
    public static MutationReport of(Map<Mutant, Switchability> mutants, Map<Mutant, String> suppressed) {
        MutationReport report = new MutationReport();
        for (Map.Entry<Mutant, Switchability> mutant : mutants.entrySet()) {
            String reason = suppressed.get(mutant.getKey());
            if (reason != null) {
                report.entries.put(mutant.getKey(), new Entry(mutant.getKey(), Status.SUPPRESSED, reason));
            } else {
                report.entries.put(mutant.getKey(), mutant.getValue() == Switchability.SWITCHABLE
                        ? new Entry(mutant.getKey(), Status.NO_COVERAGE, "")
                        : new Entry(mutant.getKey(), Status.NOT_SWITCHED, mutant.getValue().name()));
            }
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
     * killed, whatever the others say, and a mutant that survived one class is not known to survive while
     * another class that reaches it did not try it.
     */
    public void add(Entry entry) {
        Entry known = entries.get(entry.mutant());
        if (known == null || known.status() == Status.NOT_SWITCHED || known.status() == Status.SUPPRESSED) {
            return;
        }
        if (weight(entry.status()) > weight(known.status())) {
            entries.put(entry.mutant(), entry);
        } else if (entry.status() == known.status() && entry.status() != Status.KILLED) {
            Set<String> details = new LinkedHashSet<>(split(known.detail()));
            details.addAll(split(entry.detail()));
            entries.put(entry.mutant(), new Entry(entry.mutant(), entry.status(), String.join(SEPARATOR, details)));
        }
    }

    private static List<String> split(String detail) {
        return detail.isEmpty() ? List.of() : List.of(detail.split(SEPARATOR));
    }

    private static int weight(Status status) {
        return switch (status) {
            case KILLED -> 4;
            case UNDECIDED -> 3;
            case NOT_RUN -> 2;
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
     *
     * @param nonRepeatableTests the tests that passed before the mutants and failed after them
     */
    public static List<String> summary(List<Entry> entries, List<String> nonRepeatableTests) {
        int[] count = new int[Status.values().length];
        List<String> survived = new ArrayList<>();
        List<String> withoutCoverage = new ArrayList<>();
        List<String> undecided = new ArrayList<>();
        List<String> notSwitched = new ArrayList<>();
        List<String> suppressed = new ArrayList<>();
        for (Entry entry : entries) {
            count[entry.status().ordinal()]++;
            Mutant mutant = entry.mutant();
            String method = simpleName(mutant.className()) + "#" + mutant.methodName();
            String annotation = "@" + simpleName(mutant.annotation());
            boolean onMethod = mutant.parameterIndex() == ActiveMutant.ON_METHOD;
            String place = onMethod ? method : "parameter " + mutant.parameterIndex() + " of " + method;
            List<String> tests = new ArrayList<>();
            for (String test : split(entry.detail())) {
                tests.add(simpleName(test));
            }
            switch (entry.status()) {
                case SURVIVED -> survived.add("No test notices when " + place + " is no longer " + annotation + "."
                        + (tests.isEmpty() ? "" : " Reached by: " + String.join(", ", tests)));
                case NO_COVERAGE -> withoutCoverage.add("No test reaches " + method
                        + (onMethod ? ", which is " : ", whose parameter " + mutant.parameterIndex() + " is ")
                        + annotation + ".");
                case UNDECIDED -> undecided.add("Not decided for " + place + ", which is " + annotation + ": "
                        + String.join(", ", tests) + (tests.size() == 1 ? " also fails" : " also fail")
                        + " without a mutant.");
                case NOT_SWITCHED -> notSwitched.add("Not tried for " + place + ", which is " + annotation + ": "
                        + reason(entry.detail()) + ".");
                case SUPPRESSED -> suppressed.add("Suppressed for " + place + ", which is " + annotation + ": "
                        + entry.detail() + (entry.detail().endsWith(".") ? "" : "."));
                default -> {
                }
            }
        }
        List<String> lines = new ArrayList<>();
        int suppressedCount = count[Status.SUPPRESSED.ordinal()];
        lines.add("Mutation testing: " + entries.size() + " mutants, "
                + count[Status.KILLED.ordinal()] + " killed, "
                + count[Status.SURVIVED.ordinal()] + " survived, "
                + count[Status.UNDECIDED.ordinal()] + " undecided, "
                + count[Status.NO_COVERAGE.ordinal()] + " without coverage, "
                + count[Status.NOT_RUN.ordinal()] + " not run, "
                + count[Status.NOT_SWITCHED.ordinal()] + " not switched"
                + (suppressedCount > 0 ? ", " + suppressedCount + " suppressed" : ""));
        lines.addAll(survived);
        lines.addAll(withoutCoverage);
        lines.addAll(undecided);
        lines.addAll(notSwitched);
        lines.addAll(suppressed);
        if (count[Status.NOT_RUN.ordinal()] > 0) {
            lines.add("The run reached quarkus.mutation-testing.max-mutants or quarkus.mutation-testing.time-budget"
                    + " before it tried " + count[Status.NOT_RUN.ordinal()] + " of the mutants that the tests reach.");
        }
        if (!nonRepeatableTests.isEmpty()) {
            List<String> tests = new ArrayList<>();
            for (String test : nonRepeatableTests) {
                tests.add(simpleName(test));
            }
            lines.add("Tests that do not pass twice in the same application and so cannot decide a mutant: "
                    + String.join(", ", tests));
        }
        return lines;
    }

    /**
     * The name of a class, or of a test, without the package of the class.
     */
    private static String simpleName(String name) {
        int method = name.indexOf('#');
        int packageEnd = name.lastIndexOf('.', method < 0 ? name.length() : method);
        return name.substring(packageEnd + 1);
    }

    private static String reason(String switchability) {
        for (Switchability known : Switchability.values()) {
            if (known.name().equals(switchability)) {
                return known.reason();
            }
        }
        return switchability;
    }
}
