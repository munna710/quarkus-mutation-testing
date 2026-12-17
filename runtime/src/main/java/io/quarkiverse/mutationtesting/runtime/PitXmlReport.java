package io.quarkiverse.mutationtesting.runtime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;

/**
 * The result of a run in the format of the {@code mutations.xml} file of PIT, which build servers and
 * dashboards already read.
 * <p>
 * What PIT has and an annotation mutant does not is mapped as follows. The line is the first line of the body
 * of the method. The mutator names the kind of annotation. The index tells the mutants of one method apart.
 * The number of tests is the number of tests that reach the method. A mutant that could not be decided or
 * was not run is {@code NOT_STARTED}, and a mutant that cannot be switched is left out.
 */
public final class PitXmlReport {

    public static final String FILE = "mutations.xml";

    /**
     * The file next to the report with the source file and the line of every mutant, written when the
     * application is built: class, method, descriptor, source file and line, separated by tabs.
     */
    public static final String SOURCES_FILE = "mutant-sources.tsv";

    private PitXmlReport() {
    }

    /**
     * @param sources the lines of {@link #SOURCES_FILE}
     * @param coverage the lines of the coverage file of the run. A line without the name of a test comes
     *        from a test class that was not repeated for the mutants, so its tests ran with none
     */
    public static List<String> lines(List<Entry> entries, List<String> sources, List<String> coverage) {
        Map<String, String[]> sourceOf = new HashMap<>();
        for (String line : sources) {
            String[] columns = line.split("\t", -1);
            if (columns.length == 5) {
                sourceOf.put(columns[0] + '\t' + columns[1] + '\t' + columns[2], columns);
            }
        }
        Map<String, Set<String>> testsReaching = new HashMap<>();
        for (String line : coverage) {
            String[] columns = line.split("\t", 3);
            if (columns.length == 3) {
                testsReaching.computeIfAbsent(columns[1], method -> new HashSet<>()).add(columns[2]);
            }
        }
        Map<String, Integer> mutantsOfMethod = new HashMap<>();
        List<String> lines = new ArrayList<>();
        lines.add("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        lines.add("<mutations>");
        for (Entry entry : entries) {
            Mutant mutant = entry.mutant();
            String method = mutant.className() + '\t' + mutant.methodName() + '\t' + mutant.methodDescriptor();
            int index = mutantsOfMethod.merge(method, 1, Integer::sum) - 1;
            if (entry.status() == Status.NOT_SWITCHED || entry.status() == Status.SUPPRESSED) {
                continue;
            }
            String[] source = sourceOf.get(method);
            boolean killed = entry.status() == Status.KILLED;
            int tests = entry.status() == Status.NO_COVERAGE || entry.status() == Status.NOT_RUN ? 0
                    : testsReaching.getOrDefault(mutant.method(), Set.of()).size();
            lines.add("<mutation detected='" + killed + "' status='" + pitStatus(entry.status())
                    + "' numberOfTestsRun='" + tests + "'>"
                    + element("sourceFile", source == null ? sourceFileOf(mutant.className()) : source[3])
                    + element("mutatedClass", mutant.className())
                    + element("mutatedMethod", mutant.methodName())
                    + element("methodDescription", mutant.methodDescriptor())
                    + element("lineNumber", source == null ? "1" : source[4])
                    + element("mutator", mutator(mutant.annotation()))
                    + "<indexes><index>" + index + "</index></indexes><blocks><block>0</block></blocks>"
                    + (killed ? element("killingTest", entry.detail()) : "<killingTest/>")
                    + element("description", description(mutant))
                    + "</mutation>");
        }
        lines.add("</mutations>");
        return lines;
    }

    private static String pitStatus(Status status) {
        return status == Status.UNDECIDED || status == Status.NOT_RUN ? "NOT_STARTED" : status.name();
    }

    private static String mutator(String annotation) {
        if (annotation.startsWith("jakarta.transaction.")) {
            return "RemoveTransactionAnnotation";
        }
        if (annotation.startsWith("jakarta.validation.")) {
            return "RemoveValidationAnnotation";
        }
        return "RemoveSecurityAnnotation";
    }

    private static String description(Mutant mutant) {
        String annotation = mutant.annotation().substring(mutant.annotation().lastIndexOf('.') + 1).replace('$', '.');
        return "removed @" + annotation + (mutant.parameterIndex() == ActiveMutant.ON_METHOD ? " from the method"
                : " from parameter " + mutant.parameterIndex());
    }

    private static String sourceFileOf(String className) {
        String simpleName = className.substring(className.lastIndexOf('.') + 1);
        int nested = simpleName.indexOf('$');
        return (nested < 0 ? simpleName : simpleName.substring(0, nested)) + ".java";
    }

    private static String element(String name, String text) {
        return "<" + name + ">" + text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("'", "&apos;").replace("\"", "&quot;") + "</" + name + ">";
    }
}
