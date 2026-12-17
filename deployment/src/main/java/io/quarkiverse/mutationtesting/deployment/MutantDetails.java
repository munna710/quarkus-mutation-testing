package io.quarkiverse.mutationtesting.deployment;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import io.quarkiverse.mutationtesting.deployment.LastRun.MutantResult;
import io.quarkiverse.mutationtesting.deployment.MutantSources.MethodSource;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.Switchability;

/**
 * Details of one annotation mutant for coding assistants through Dev MCP: where the mutated method lives,
 * what annotation was removed, what the last run found out, and which test classes reach it.
 */
public record MutantDetails(
        String name,
        String className,
        String methodName,
        String methodDescriptor,
        String annotation,
        int parameterIndex,
        String result,
        String detail,
        SourceLocation sourceLocation,
        List<TestClassLocation> reachingTests) {

    public record SourceLocation(String file, int line) {
    }

    public record TestClassLocation(String className, String sourceFile) {
    }

    private static final List<String> MAIN_SOURCE_ROOTS = List.of("src/main/java", "src/main/kotlin", "src/main/scala");
    private static final Map<String, String> TEST_SOURCE_ROOTS = Map.of(
            "src/test/java", ".java",
            "src/test/kotlin", ".kt",
            "src/test/scala", ".scala");

    static MutantDetails find(Map<Mutant, Switchability> mutants, Path reportDirectory, Path projectDirectory,
            Function<String, byte[]> classFile, String mutantName) {
        return find(mutants, Map.of(), reportDirectory, projectDirectory, classFile, mutantName);
    }

    static MutantDetails find(Map<Mutant, Switchability> mutants, Map<Mutant, String> suppressed, Path reportDirectory,
            Path projectDirectory, Function<String, byte[]> classFile, String mutantName) {
        if (mutantName == null || mutantName.isBlank()) {
            return null;
        }
        Map.Entry<Mutant, Switchability> match = null;
        for (Map.Entry<Mutant, Switchability> entry : mutants.entrySet()) {
            if (mutantName.equals(entry.getKey().name())) {
                match = entry;
                break;
            }
        }
        if (match == null) {
            return null;
        }
        Mutant mutant = match.getKey();
        MutantResult lastResult = LastRun
                .read(Map.of(mutant, match.getValue()), suppressed, reportDirectory.resolve("mutations.tsv"))
                .mutants().get(0);
        MethodSource methodSource = MutantSources.locate(mutant, classFile);
        SourceLocation sourceLocation = new SourceLocation(
                resolveMainSource(projectDirectory, mutant.className(), methodSource.sourceFile()),
                methodSource.line());
        List<TestClassLocation> reachingTests = resolveReachingTests(reportDirectory, projectDirectory, mutant, lastResult);
        return new MutantDetails(lastResult.name(), lastResult.className(), lastResult.methodName(),
                lastResult.methodDescriptor(), lastResult.annotation(), lastResult.parameterIndex(),
                lastResult.result(), lastResult.detail(), sourceLocation, reachingTests);
    }

    private static String resolveMainSource(Path projectDirectory, String className, String sourceFile) {
        String relative = packagePath(className) + sourceFile;
        if (projectDirectory != null) {
            for (String root : MAIN_SOURCE_ROOTS) {
                if (Files.isRegularFile(projectDirectory.resolve(root).resolve(relative))) {
                    return root + "/" + relative;
                }
            }
        }
        return relative;
    }

    private static List<TestClassLocation> resolveReachingTests(Path reportDirectory, Path projectDirectory, Mutant mutant,
            MutantResult lastResult) {
        Set<String> testClasses = readCoverageClasses(reportDirectory.resolve("coverage.tsv"), mutant.method());
        if (testClasses.isEmpty()) {
            testClasses.addAll(classesFromDetail(lastResult.result(), lastResult.detail()));
        }
        List<TestClassLocation> locations = new ArrayList<>();
        for (String testClass : testClasses) {
            locations.add(new TestClassLocation(testClass, resolveTestSource(projectDirectory, testClass)));
        }
        return locations;
    }

    private static Set<String> readCoverageClasses(Path coverageFile, String method) {
        Set<String> testClasses = new TreeSet<>();
        if (!Files.isRegularFile(coverageFile)) {
            return testClasses;
        }
        try {
            for (String line : Files.readAllLines(coverageFile, StandardCharsets.UTF_8)) {
                String[] columns = line.split("\t", 3);
                if (columns.length >= 2 && columns[1].equals(method)) {
                    testClasses.add(columns[0]);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read coverage file " + coverageFile, e);
        }
        return testClasses;
    }

    private static Set<String> classesFromDetail(String result, String detail) {
        Set<String> testClasses = new TreeSet<>();
        if (detail == null || detail.isBlank() || result == null) {
            return testClasses;
        }
        if (!Set.of("SURVIVED", "NOT_RUN", "KILLED", "UNDECIDED").contains(result)) {
            return testClasses;
        }
        for (String part : detail.split("; ")) {
            int hash = part.indexOf('#');
            String className = (hash < 0 ? part : part.substring(0, hash)).trim();
            if (!className.isEmpty()) {
                testClasses.add(className);
            }
        }
        return testClasses;
    }

    private static String resolveTestSource(Path projectDirectory, String testClass) {
        String topLevel = topLevelClass(testClass);
        String basePath = topLevel.replace('.', '/');
        if (projectDirectory != null) {
            for (Map.Entry<String, String> root : TEST_SOURCE_ROOTS.entrySet()) {
                String relative = basePath + root.getValue();
                if (Files.isRegularFile(projectDirectory.resolve(root.getKey()).resolve(relative))) {
                    return root.getKey() + "/" + relative;
                }
            }
        }
        return basePath + ".java";
    }

    private static String packagePath(String className) {
        int lastDot = className.lastIndexOf('.');
        return lastDot < 0 ? "" : className.substring(0, lastDot + 1).replace('.', '/');
    }

    private static String topLevelClass(String className) {
        int nested = className.indexOf('$');
        return nested < 0 ? className : className.substring(0, nested);
    }
}
