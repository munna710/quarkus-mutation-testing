import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.reflect.AccessFlag;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Spike runner for annotation mutants. For every method or parameter that carries one of the
 * target annotations, it removes that single annotation from the compiled class, runs the tests
 * of the module against the mutated classes, and restores the original class file afterwards.
 * <p>
 * Three ways of running the tests are available. {@code --mode=maven} starts {@code mvn surefire:test}
 * for every mutant. {@code --mode=dev} starts {@code mvn quarkus:dev} once and asks the running
 * dev mode JVM to run the tests for every mutant, through the Dev MCP endpoint. {@code --mode=switch}
 * changes no class file: it starts {@code mvn surefire:test} once, so the application starts once, and
 * switches each mutant on at run time through the mutation testing extension, which the module must
 * have as a dependency. It chooses the tests of a mutant from the coverage that the extension records.
 * <p>
 * {@code --select} applies to the other modes. {@code all} runs every test. In dev mode,
 * {@code affected} uses the dev mode tool that runs the tests affected by the changed classes, and
 * {@code sibling} runs only the test class named after the mutated class ({@code FooResource} to
 * {@code FooTest}), which is a naming convention and not a real selection strategy. In Maven mode,
 * {@code coverage} runs for a mutant only the test classes that reach its method, from the coverage
 * that the last run in switch mode recorded, or from a run of all the tests when there is none.
 * <p>
 * Usage: java AnnotationMutationRunner.java MODULE_DIR [--mode=maven|dev|switch]
 * [--select=all|affected|sibling|coverage]
 * [--include=REGEX] [--batch] [--sample=N] [--port=N] [--csv=FILE] [MAVEN_ARGS...]
 * <p>
 * {@code --include} keeps only the mutants whose label matches, for example the classes changed in
 * a pull request. {@code --batch} applies one mutant per class at the same time and runs all the
 * tests once per batch, instead of restarting the application for every mutant.
 */
public class AnnotationMutationRunner {

    private static final List<String> TARGET_PREFIXES = List.of(
            "Ljakarta/annotation/security/RolesAllowed;",
            "Ljakarta/annotation/security/DenyAll;",
            "Lio/quarkus/security/Authenticated;",
            "Lio/quarkus/security/PermissionsAllowed;",
            "Ljakarta/transaction/Transactional;",
            "Ljakarta/validation/Valid;",
            "Ljakarta/validation/constraints/");

    private static final List<String> SWITCHABLE_SECURITY_ANNOTATIONS = List.of(
            "Ljakarta/annotation/security/RolesAllowed;",
            "Ljakarta/annotation/security/DenyAll;",
            "Lio/quarkus/security/Authenticated;",
            "Lio/quarkus/security/PermissionsAllowed;");

    private static final String TRANSACTIONAL = "Ljakarta/transaction/Transactional;";

    private static final List<String> LATER_RESULTS = List.of(
            "Lio/smallrye/mutiny/Uni;",
            "Lio/smallrye/mutiny/Multi;",
            "Ljava/util/concurrent/CompletionStage;",
            "Ljava/util/concurrent/CompletableFuture;",
            "Ljava/util/concurrent/Flow$Publisher;",
            "Lorg/reactivestreams/Publisher;");

    private static final String VALID = "Ljakarta/validation/Valid;";

    private static final String CONSTRAINTS = "Ljakarta/validation/constraints/";

    private static final List<String> CLASS_LEVEL_SECURITY_ANNOTATIONS = List.of(
            "Ljakarta/annotation/security/RolesAllowed;",
            "Ljakarta/annotation/security/DenyAll;",
            "Ljakarta/annotation/security/PermitAll;",
            "Lio/quarkus/security/Authenticated;",
            "Lio/quarkus/security/PermissionsAllowed;",
            "Lio/quarkus/security/PermissionsAllowed$List;");

    private static final String ACTIVE_MUTANT_PROPERTY = "io.quarkiverse.mutationtesting.active-mutant";

    private static final String COVERAGE_FILE_VARIABLE = "QUARKUS_MUTATION_TESTING_COVERAGE_FILE";

    private static final String RESULTS_FILE_VARIABLE = "QUARKUS_MUTATION_TESTING_RESULTS_FILE";

    private static final String ACTIVE_MUTANT_VARIABLE = "QUARKUS_MUTATION_TESTING_ACTIVE_MUTANT";

    /** What the subclass without a mutant sets as its active mutant. It names no method, so it switches nothing. */
    private static final String CONTROL = "control:";

    private static final String QUARKUS_TEST = "Lio/quarkus/test/junit/QuarkusTest;";

    /**
     * Annotations that a subclass does not take over from the test class. A test resource would be
     * started once more for every subclass.
     */
    private static final Set<String> NOT_FOR_SUBCLASS = Set.of(
            "Lio/quarkus/test/common/QuarkusTestResource;", "Lio/quarkus/test/common/QuarkusTestResource$List;",
            "Lio/quarkus/test/common/WithTestResource;", "Lio/quarkus/test/common/WithTestResource$List;");


    private static final Pattern SUREFIRE_SUMMARY = Pattern
            .compile("Tests run: (\\d+), Failures: (\\d+), Errors: (\\d+), Skipped: (\\d+)\\s*$");

    enum Status {
        KILLED,
        SURVIVED,
        NO_COVERAGE,
        ERROR
    }

    record Target(Path classFile, String methodName, String methodDescriptor, String annotation, int parameterIndex) {
        String label() {
            String where = parameterIndex < 0 ? "method" : "param " + parameterIndex;
            String simple = annotation.substring(annotation.lastIndexOf('/') + 1, annotation.length() - 1);
            String owner = classFile.getFileName().toString().replace(".class", "");
            return owner + "#" + methodName + " (" + where + ") @" + simple;
        }
    }

    record Result(Status status, int testsRun, List<String> failing) {
    }

    record Outcome(Target target, Result result, long millis) {
    }

    interface TestExecutor extends AutoCloseable {
        Result baseline() throws Exception;

        Result run(Target target) throws Exception;

        @Override
        default void close() {
        }
    }

    public static void main(String[] args) throws Exception {
        Path module = Path.of(args[0]).toAbsolutePath();
        Path classes = module.resolve("target/classes");
        String mode = "maven";
        String select = "all";
        int sample = 0;
        int port = 18080;
        Pattern include = null;
        boolean batch = false;
        Path csv = null;
        List<String> mavenArgs = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if (arg.startsWith("--mode=")) {
                mode = arg.substring(7);
            } else if (arg.startsWith("--select=")) {
                select = arg.substring(9);
            } else if (arg.startsWith("--sample=")) {
                sample = Integer.parseInt(arg.substring(9));
            } else if (arg.startsWith("--port=")) {
                port = Integer.parseInt(arg.substring(7));
            } else if (arg.equals("--batch")) {
                batch = true;
                select = "all";
            } else if (arg.startsWith("--include=")) {
                include = Pattern.compile(arg.substring(10));
            } else if (arg.startsWith("--csv=")) {
                csv = Path.of(arg.substring(6)).toAbsolutePath();
            } else {
                mavenArgs.add(arg);
            }
        }

        List<Target> scanned = scan(classes);
        if (include != null) {
            Pattern only = include;
            scanned = scanned.stream().filter(t -> only.matcher(t.label()).find()).toList();
        }
        List<Target> targets = sample(scanned, sample);
        System.out.println("Mode: " + mode + ", test selection: " + (mode.equals("switch") ? "coverage" : select)
                + ", annotation targets: " + targets.size());
        if (mode.equals("switch")) {
            runSwitched(module, classes, targets, mavenArgs, csv);
            return;
        }

        Result reference = null;
        long referenceMillis = 0;
        if (mode.equals("dev")) {
            long referenceStart = System.currentTimeMillis();
            reference = new MavenExecutor(module, mavenArgs).run(null);
            referenceMillis = System.currentTimeMillis() - referenceStart;
        }

        Map<String, Set<String>> testsReaching = null;
        if (mode.equals("maven") && select.equals("coverage")) {
            Path coverageFile = module.resolve("target/mutation-coverage.txt").toAbsolutePath();
            if (!Files.exists(coverageFile)) {
                new MavenExecutor(module, mavenArgs, Map.of(COVERAGE_FILE_VARIABLE, coverageFile.toString())).run(null);
            }
            testsReaching = testsReaching(coverageFile, module.resolve("target/test-classes"));
            Set<String> reached = testsReaching.keySet();
            List<Target> covered = targets.stream().filter(target -> reached.contains(methodOf(classes, target))).toList();
            System.out.println("Mutants that no test reaches and are not run: " + (targets.size() - covered.size()));
            targets = covered;
        }

        long startupStart = System.currentTimeMillis();
        try (TestExecutor executor = mode.equals("dev") ? new DevModeExecutor(module, classes, port, select, mavenArgs)
                : new MavenExecutor(module, mavenArgs, Map.of(), classes, testsReaching, targets)) {
            long startupMillis = System.currentTimeMillis() - startupStart;
            long baselineStart = System.currentTimeMillis();
            Result baseline = executor.baseline();
            long baselineMillis = System.currentTimeMillis() - baselineStart;
            System.out.println("Startup: " + startupMillis + " ms, baseline: " + baseline.status + ", " + baseline.testsRun
                    + " tests in " + baselineMillis + " ms");
            if (baseline.status != Status.SURVIVED) {
                System.out.println("The tests do not pass without mutants: " + baseline.failing);
                System.exit(2);
            }
            if (reference == null) {
                reference = baseline;
                referenceMillis = baselineMillis;
            }

            List<Outcome> outcomes = new ArrayList<>();
            long totalStart = System.currentTimeMillis();
            if (batch) {
                List<List<Target>> batches = batches(targets);
                System.out.println("Batches: " + batches.size());
                for (List<Target> group : batches) {
                    outcomes.addAll(runBatch(executor, group));
                }
                targets = List.of();
            }
            for (Target target : targets) {
                byte[] original = Files.readAllBytes(target.classFile);
                Thread restore = new Thread(() -> restore(target.classFile, original));
                Runtime.getRuntime().addShutdownHook(restore);
                long start = System.currentTimeMillis();
                try {
                    Files.write(target.classFile, mutate(target, original));
                    Result result = executor.run(target);
                    if (result.status == Status.ERROR) {
                        result = executor.run(target);
                    }
                    outcomes.add(new Outcome(target, result, System.currentTimeMillis() - start));
                } finally {
                    restore(target.classFile, original);
                    Runtime.getRuntime().removeShutdownHook(restore);
                }
            }
            report(outcomes, System.currentTimeMillis() - totalStart, startupMillis + baselineMillis, csv);
            compare(outcomes, System.currentTimeMillis() - startupStart, reference.testsRun, referenceMillis);
        }
    }

    /**
     * Runs the mutants that can be switched at run time in one {@code mvn surefire:test}. The run of the
     * tests without mutants also records which test classes reach each annotated method. For every mutant
     * and every test class that reaches its method, a subclass of the test class is written to the test
     * classes. The subclass inherits the tests, switches the mutant on before them and off after them.
     * <p>
     * The extension records how every test ended and which mutant was active, and the results are read
     * from that record, because a test of a nested class is not reported under the subclass.
     * <p>
     * For every test class there are also two subclasses that switch nothing on, one that runs before
     * the subclasses of its mutants and one that runs after them. A test that fails in one of them fails
     * because of the subclass or because it cannot run a second time in the same application, so here
     * it kills no mutant. A mutant that such a test reaches, and that no other test kills, is run once
     * more with these test classes in an application of their own. A test class that fails as a whole
     * while a mutant is active, and not without it, kills the mutant.
     * <p>
     * A mutant that no test reaches is reported as {@link Status#NO_COVERAGE} without running anything,
     * and a mutant left without a usable test as {@link Status#ERROR}. The generated classes are deleted
     * afterwards.
     */
    private static void runSwitched(Path module, Path classes, List<Target> targets, List<String> mavenArgs, Path csv)
            throws Exception {
        Path testClasses = module.resolve("target/test-classes");
        Path coverageFile = module.resolve("target/mutation-coverage.txt").toAbsolutePath();
        Path resultsFile = module.resolve("target/mutation-results.txt").toAbsolutePath();
        Files.deleteIfExists(coverageFile);
        Files.deleteIfExists(resultsFile);
        long referenceStart = System.currentTimeMillis();
        Result reference = new MavenExecutor(module, mavenArgs, Map.of(COVERAGE_FILE_VARIABLE, coverageFile.toString()))
                .run(null);
        long referenceMillis = System.currentTimeMillis() - referenceStart;
        if (reference.status != Status.SURVIVED) {
            System.out.println("The tests do not pass without mutants: " + reference.failing);
            System.exit(2);
        }
        Map<String, Set<String>> testsReaching = testsReaching(coverageFile, testClasses);

        Map<Target, String> mutants = new LinkedHashMap<>();
        Map<Target, Set<String>> testClassesOf = new LinkedHashMap<>();
        Map<String, Generated> subclasses = new LinkedHashMap<>();
        Set<String> controlled = new TreeSet<>();
        Set<String> notSubclassed = new TreeSet<>();
        List<Path> generated = new ArrayList<>();
        int skipped = 0;
        try {
            for (Target target : targets) {
                if (!canBeSwitched(target)) {
                    skipped++;
                    continue;
                }
                String mutant = methodOf(classes, target) + ":"
                        + target.annotation.substring(1, target.annotation.length() - 1).replace('/', '.')
                        + (target.parameterIndex < 0 ? "" : "@" + target.parameterIndex);
                Set<String> usable = new TreeSet<>();
                for (String testClass : testsReaching.getOrDefault(methodOf(classes, target), Set.of())) {
                    if (!canBeSubclassed(testClasses, testClass)) {
                        notSubclassed.add(testClass);
                        continue;
                    }
                    if (controlled.add(testClass)) {
                        generated.add(writeSubclass(testClasses, testClass, CONTROL + testClass, subclasses));
                    }
                    generated.add(writeSubclass(testClasses, testClass, mutant, subclasses));
                    usable.add(testClass);
                }
                mutants.put(target, mutant);
                testClassesOf.put(target, usable);
            }
            for (String testClass : controlled) {
                generated.add(writeSubclass(testClasses, testClass, CONTROL + testClass, subclasses));
            }
            System.out.println("Mutants that can be switched: " + mutants.size() + ", left out: " + skipped
                    + ", test classes to run: " + subclasses.size() + " (" + 2 * controlled.size()
                    + " of them without a mutant)");
            if (!notSubclassed.isEmpty()) {
                System.out.println("Test classes that cannot be subclassed and are not used: " + notSubclassed);
            }

            long start = System.currentTimeMillis();
            if (!generated.isEmpty()) {
                List<String> command = new ArrayList<>(
                        List.of("mvn", "-B", "surefire:test", "-Dcacheteria.enabled=false", "-Dtest=Mutant*"));
                command.addAll(mavenArgs);
                ProcessBuilder builder = new ProcessBuilder(command).directory(module.toFile()).redirectErrorStream(true)
                        .redirectOutput(module.resolve("target/mutation-run.log").toFile());
                builder.environment().put(RESULTS_FILE_VARIABLE, resultsFile.toString());
                builder.start().waitFor();
            }
            long wall = System.currentTimeMillis() - start;

            Map<String, List<TestResult>> resultsOf = results(resultsFile, subclasses);

            Set<String> unusable = new TreeSet<>();
            Set<String> failingWithoutMutant = new TreeSet<>();
            Set<String> passingWithoutMutant = new TreeSet<>();
            for (String testClass : controlled) {
                List<TestResult> control = resultsOf.getOrDefault(CONTROL + testClass, List.of());
                if (control.isEmpty() || control.stream().anyMatch(TestResult::ofClass)) {
                    unusable.add(testClass);
                }
                control.stream().filter(result -> !result.failed).forEach(result -> passingWithoutMutant.add(result.test));
                control.stream().filter(TestResult::failed).forEach(result -> failingWithoutMutant.add(result.test));
            }
            if (!unusable.isEmpty()) {
                System.out.println("Test classes whose subclass does not run and are not used: " + unusable);
            }
            if (!failingWithoutMutant.isEmpty()) {
                System.out.println("Tests that fail in a subclass without a mutant and are not counted: "
                        + failingWithoutMutant);
            }
            Map<Target, Set<String>> inDoubt = new LinkedHashMap<>();

            List<Outcome> outcomes = new ArrayList<>();
            long inTests = 0;
            for (Map.Entry<Target, String> entry : mutants.entrySet()) {
                Target target = entry.getKey();
                if (testClassesOf.get(target).isEmpty()) {
                    outcomes.add(new Outcome(target, new Result(Status.NO_COVERAGE, 0, List.of()), 0));
                    continue;
                }
                long millis = 0;
                int testsRun = 0;
                List<String> killedBy = new ArrayList<>();
                Set<String> doubtful = new TreeSet<>(testClassesOf.get(target));
                doubtful.retainAll(unusable);
                for (TestResult result : resultsOf.getOrDefault(entry.getValue(), List.of())) {
                    millis += result.millis;
                    if (unusable.contains(result.testClass)) {
                        continue;
                    }
                    if (failingWithoutMutant.contains(result.test) || !result.ofClass && !passingWithoutMutant.contains(result.test)) {
                        doubtful.add(result.testClass);
                        continue;
                    }
                    testsRun++;
                    if (result.failed) {
                        killedBy.add(result.test.substring(result.test.lastIndexOf('.') + 1) + (result.ofClass ? "(class)" : ""));
                    }
                }
                inTests += millis;
                if (killedBy.isEmpty() && !doubtful.isEmpty()) {
                    inDoubt.put(target, doubtful);
                    continue;
                }
                Status status = testsRun == 0 ? Status.ERROR : killedBy.isEmpty() ? Status.SURVIVED : Status.KILLED;
                outcomes.add(new Outcome(target, new Result(status, testsRun, killedBy), millis));
            }
            if (!inDoubt.isEmpty()) {
                System.out.println("Mutants that are run once more in an application of their own: " + inDoubt.size());
            }
            for (Path file : generated) {
                Files.deleteIfExists(file);
            }
            for (Map.Entry<Target, Set<String>> entry : inDoubt.entrySet()) {
                long freshStart = System.currentTimeMillis();
                Result result = runAlone(module, mavenArgs, mutants.get(entry.getKey()), entry.getValue(), resultsFile);
                outcomes.add(new Outcome(entry.getKey(), result, System.currentTimeMillis() - freshStart));
            }
            wall = System.currentTimeMillis() - start;
            report(outcomes, inTests, wall - inTests, csv);
            compare(outcomes, wall, reference.testsRun, referenceMillis);
        } finally {
            for (Path file : generated) {
                Files.deleteIfExists(file);
            }
        }
    }

    /**
     * Reads what the extension recorded about every test: the results by active mutant. A test that a
     * generated subclass inherited is given back under the name of the test class it was written in.
     */
    private static Map<String, List<TestResult>> results(Path resultsFile, Map<String, Generated> subclasses)
            throws IOException {
        Map<String, List<TestResult>> resultsOf = new LinkedHashMap<>();
        if (!Files.exists(resultsFile)) {
            return resultsOf;
        }
        for (String line : Files.readAllLines(resultsFile)) {
            String[] fields = line.split("\t", -1);
            if (fields.length != 5) {
                continue;
            }
            String reportedBy = fields[1];
            int nested = reportedBy.indexOf('$');
            if (nested > 0) {
                reportedBy = reportedBy.substring(0, nested);
            }
            Generated subclass = subclasses.get(reportedBy);
            String testClass = subclass == null ? reportedBy : subclass.testClass;
            String mutant = !fields[0].isEmpty() ? fields[0] : subclass == null ? "" : subclass.mutant;
            resultsOf.computeIfAbsent(mutant, k -> new ArrayList<>()).add(new TestResult(testClass,
                    fields[1].replace(reportedBy, testClass) + "#" + fields[2], fields[2].isEmpty(),
                    fields[3].equals("FAILED"), Long.parseLong(fields[4])));
        }
        return resultsOf;
    }

    /**
     * Runs the given test classes in an application of their own, with the mutant switched on from start
     * to end. This is for the tests that cannot run a second time in the same application, because of
     * what the first run left behind: they fail in a subclass whatever the mutant. The generated
     * subclasses must be gone by then. A test class is a bean, and with its subclasses around it cannot
     * be told apart from them.
     */
    private static Result runAlone(Path module, List<String> mavenArgs, String mutant, Set<String> tests, Path resultsFile)
            throws Exception {
        Files.deleteIfExists(resultsFile);
        List<String> command = new ArrayList<>(List.of("mvn", "-B", "surefire:test", "-Dcacheteria.enabled=false",
                "-Dtest=" + String.join(",", tests)));
        command.addAll(mavenArgs);
        ProcessBuilder builder = new ProcessBuilder(command).directory(module.toFile()).redirectErrorStream(true)
                .redirectOutput(module.resolve("target/mutation-run-alone.log").toFile());
        builder.environment().put(RESULTS_FILE_VARIABLE, resultsFile.toString());
        builder.environment().put(ACTIVE_MUTANT_VARIABLE, mutant);
        builder.start().waitFor();
        List<TestResult> results = results(resultsFile, Map.of()).getOrDefault(mutant, List.of());
        List<String> killedBy = results.stream().filter(TestResult::failed)
                .map(result -> result.test.substring(result.test.lastIndexOf('.') + 1) + (result.ofClass ? "(class)" : ""))
                .toList();
        Status status = results.isEmpty() ? Status.ERROR : killedBy.isEmpty() ? Status.SURVIVED : Status.KILLED;
        return new Result(status, results.size(), killedBy);
    }

    /**
     * Reads the coverage that the extension recorded: for every {@code <class>#<method>}, the test classes
     * that reached it. A test of a nested class counts for the class that encloses it, and a test class
     * that is not in the test classes of the module is left out.
     */
    private static Map<String, Set<String>> testsReaching(Path coverageFile, Path testClasses) throws IOException {
        Map<String, Set<String>> testsReaching = new LinkedHashMap<>();
        if (!Files.exists(coverageFile)) {
            return testsReaching;
        }
        for (String line : Files.readAllLines(coverageFile)) {
            int tab = line.indexOf('\t');
            if (tab < 0) {
                continue;
            }
            String testClass = line.substring(0, tab);
            int nested = testClass.indexOf('$');
            if (nested > 0) {
                testClass = testClass.substring(0, nested);
            }
            if (Files.exists(testClasses.resolve(testClass.replace('.', '/') + ".class"))) {
                testsReaching.computeIfAbsent(line.substring(tab + 1), k -> new TreeSet<>()).add(testClass);
            }
        }
        return testsReaching;
    }

    /** The method of a target the way the extension names it in the coverage: {@code <class>#<method>}. */
    private static String methodOf(Path classes, Target target) {
        return classes.relativize(target.classFile).toString().replace(".class", "").replace('/', '.') + "#"
                + target.methodName;
    }

    /**
     * A test class can get a subclass in its own package when it is not final and has a constructor
     * without parameters that is not private.
     */
    private static boolean canBeSubclassed(Path testClasses, String testClass) throws IOException {
        ClassModel model = ClassFile.of().parse(Files.readAllBytes(testClasses.resolve(testClass.replace('.', '/') + ".class")));
        if (model.flags().has(AccessFlag.FINAL)) {
            return false;
        }
        for (MethodModel method : model.methods()) {
            if (method.methodName().equalsString(ConstantDescs.INIT_NAME) && method.methodType().equalsString("()V")) {
                return !method.flags().has(AccessFlag.PRIVATE);
            }
        }
        return false;
    }

    private static Path writeSubclass(Path testClasses, String testClass, String mutant, Map<String, Generated> subclasses)
            throws IOException {
        int dot = testClass.lastIndexOf('.');
        String name = testClass.substring(0, dot + 1) + String.format("Mutant%05d", subclasses.size())
                + testClass.substring(dot + 1);
        Path file = testClasses.resolve(name.replace('.', '/') + ".class");
        byte[] parent = Files.readAllBytes(testClasses.resolve(testClass.replace('.', '/') + ".class"));
        Files.write(file, mutantTestClass(name, testClass, mutant, parent));
        subclasses.put(name, new Generated(testClass, mutant));
        return file;
    }

    /**
     * How one test ended. {@code ofClass} marks the failure of a test class as a whole, which has no
     * test method.
     */
    record TestResult(String testClass, String test, boolean ofClass, boolean failed, long millis) {
    }

    record Generated(String testClass, String mutant) {
    }

    /**
     * Whether the extension can switch the mutant at run time with the same result as removing the
     * annotation from the class file. The extension identifies a method by its name, so an overloaded
     * method is left to the other modes. So are these cases, where the switch would give another result:
     * <ul>
     * <li>a security annotation or {@code @Transactional} on a method of a class that has such an
     * annotation of its own, because the one of the class would apply;</li>
     * <li>a constraint declared in an interface or an abstract class, because the validated method is the
     * one of the implementing class;</li>
     * <li>{@code @Transactional} with {@code MANDATORY} or {@code NEVER}, which reject the call before the
     * method, and on a method that returns its result later, such as a {@code Uni}.</li>
     * </ul>
     */
    private static boolean canBeSwitched(Target target) throws IOException {
        boolean onMethod = target.parameterIndex < 0;
        boolean security = onMethod && SWITCHABLE_SECURITY_ANNOTATIONS.contains(target.annotation);
        boolean transaction = onMethod && target.annotation.equals(TRANSACTIONAL);
        boolean validation = target.annotation.equals(VALID)
                || target.annotation.startsWith(CONSTRAINTS) && !target.annotation.contains("$");
        if (!security && !transaction && !validation) {
            return false;
        }
        ClassModel model = ClassFile.of().parse(target.classFile);
        List<MethodModel> sameName = model.methods().stream()
                .filter(method -> method.methodName().stringValue().equals(target.methodName)).toList();
        if (sameName.size() != 1) {
            return false;
        }
        if (validation) {
            return !model.flags().has(AccessFlag.INTERFACE) && !model.flags().has(AccessFlag.ABSTRACT);
        }
        List<String> ofClass = model.findAttribute(java.lang.classfile.Attributes.runtimeVisibleAnnotations())
                .map(attribute -> attribute.annotations().stream().map(a -> a.className().stringValue()).toList())
                .orElse(List.of());
        if (security) {
            return ofClass.stream().noneMatch(CLASS_LEVEL_SECURITY_ANNOTATIONS::contains);
        }
        MethodModel method = sameName.get(0);
        String returnType = method.methodTypeSymbol().returnType().descriptorString();
        boolean rejectsTheCall = method.findAttribute(java.lang.classfile.Attributes.runtimeVisibleAnnotations())
                .stream().flatMap(attribute -> attribute.annotations().stream())
                .filter(a -> a.className().stringValue().equals(TRANSACTIONAL))
                .flatMap(a -> a.elements().stream())
                .filter(element -> element.name().stringValue().equals("value"))
                .anyMatch(element -> element.value() instanceof AnnotationValue.OfEnum type
                        && List.of("MANDATORY", "NEVER").contains(type.constantName().stringValue()));
        return !ofClass.contains(TRANSACTIONAL) && !rejectsTheCall && !LATER_RESULTS.contains(returnType);
    }

    private static byte[] mutantTestClass(String name, String testClass, String mutant, byte[] parentClass) {
        ClassDesc parent = ClassDesc.of(testClass);
        ClassDesc system = ClassDesc.of("java.lang.System");
        ClassDesc string = ConstantDescs.CD_String;
        List<Annotation> annotations = new ArrayList<>();
        ClassFile.of().parse(parentClass).findAttribute(Attributes.runtimeVisibleAnnotations())
                .ifPresent(ofParent -> ofParent.annotations().stream()
                        .filter(annotation -> !NOT_FOR_SUBCLASS.contains(annotation.className().stringValue()))
                        .forEach(annotations::add));
        if (annotations.stream().noneMatch(annotation -> annotation.className().equalsString(QUARKUS_TEST))) {
            annotations.add(Annotation.of(ClassDesc.ofDescriptor(QUARKUS_TEST)));
        }
        return ClassFile.of().build(ClassDesc.of(name), type -> type
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER)
                .withSuperclass(parent)
                .with(RuntimeVisibleAnnotationsAttribute.of(annotations))
                .withMethodBody(ConstantDescs.INIT_NAME, ConstantDescs.MTD_void, ClassFile.ACC_PUBLIC,
                        code -> code.aload(0).invokespecial(parent, ConstantDescs.INIT_NAME, ConstantDescs.MTD_void)
                                .return_())
                .withMethod("switchMutantOn", ConstantDescs.MTD_void, ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        method -> method
                                .with(RuntimeVisibleAnnotationsAttribute
                                        .of(Annotation.of(ClassDesc.of("org.junit.jupiter.api.BeforeAll"))))
                                .withCode(code -> code.ldc(ACTIVE_MUTANT_PROPERTY).ldc(mutant)
                                        .invokestatic(system, "setProperty", MethodTypeDesc.of(string, string, string))
                                        .pop().return_()))
                .withMethod("switchMutantOff", ConstantDescs.MTD_void, ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        method -> method
                                .with(RuntimeVisibleAnnotationsAttribute
                                        .of(Annotation.of(ClassDesc.of("org.junit.jupiter.api.AfterAll"))))
                                .withCode(code -> code.ldc(ACTIVE_MUTANT_PROPERTY)
                                        .invokestatic(system, "clearProperty", MethodTypeDesc.of(string, string))
                                        .pop().return_())));
    }

    /**
     * Groups the mutants so that a batch never has two mutants of the same class. The first mutant
     * of every class goes to the first batch, the second to the second batch, and so on.
     */
    private static List<List<Target>> batches(List<Target> targets) {
        List<List<Target>> batches = new ArrayList<>();
        java.util.Map<Path, Integer> seen = new java.util.HashMap<>();
        for (Target target : targets) {
            int index = seen.merge(target.classFile, 1, Integer::sum) - 1;
            while (batches.size() <= index) {
                batches.add(new ArrayList<>());
            }
            batches.get(index).add(target);
        }
        return batches;
    }

    /**
     * Applies every mutant of the batch at once and runs all the tests one time. A mutant is killed
     * when a test of the test class named after its class fails ({@code FooResource} to
     * {@code FooTest}). That attribution is a naming convention and stands in for real coverage data.
     * A failing test that belongs to no mutant of the batch makes the whole batch an error.
     */
    private static List<Outcome> runBatch(TestExecutor executor, List<Target> group) throws Exception {
        java.util.Map<Target, byte[]> originals = new java.util.LinkedHashMap<>();
        for (Target target : group) {
            originals.put(target, Files.readAllBytes(target.classFile));
        }
        Thread restore = new Thread(() -> originals.forEach((target, bytes) -> restore(target.classFile, bytes)));
        Runtime.getRuntime().addShutdownHook(restore);
        long start = System.currentTimeMillis();
        Result result;
        try {
            for (Target target : group) {
                Files.write(target.classFile, mutate(target, originals.get(target)));
            }
            result = executor.run(group.get(0));
        } finally {
            originals.forEach((target, bytes) -> restore(target.classFile, bytes));
            Runtime.getRuntime().removeShutdownHook(restore);
        }
        long millis = (System.currentTimeMillis() - start) / group.size();
        int tests = result.testsRun / group.size();
        List<String> unclaimed = new ArrayList<>(result.failing);
        List<Outcome> outcomes = new ArrayList<>();
        for (Target target : group) {
            String owner = target.classFile.getFileName().toString().replace(".class", "").replaceAll("Resource$", "");
            List<String> failing = result.failing.stream().filter(name -> name.startsWith(owner + "Test#")).toList();
            unclaimed.removeAll(failing);
            Status status = result.status == Status.ERROR ? Status.ERROR : failing.isEmpty() ? Status.SURVIVED : Status.KILLED;
            outcomes.add(new Outcome(target, new Result(status, tests, failing), millis));
        }
        if (!unclaimed.isEmpty()) {
            System.out.println("Failing tests that belong to no mutant of the batch: " + unclaimed);
            return group.stream().map(target -> new Outcome(target, new Result(Status.ERROR, tests, unclaimed), millis))
                    .toList();
        }
        return outcomes;
    }

    private static List<Target> sample(List<Target> targets, int sample) {
        if (sample <= 0 || sample >= targets.size()) {
            return targets;
        }
        List<Target> picked = new ArrayList<>();
        for (int i = 0; i < sample; i++) {
            picked.add(targets.get((int) (((long) i * targets.size() / sample + i) % targets.size())));
        }
        return picked;
    }

    private static void report(List<Outcome> outcomes, long total, long fixedCost, Path csv) throws IOException {
        System.out.println();
        System.out.printf("%-11s %-60s %8s %6s  %s%n", "STATUS", "MUTANT", "TIME", "TESTS", "KILLED BY");
        List<String> lines = new ArrayList<>(List.of("status,mutant,millis,tests_run"));
        for (Outcome o : outcomes) {
            System.out.printf("%-11s %-60s %6d ms %6d  %s%n", o.result.status, o.target.label(), o.millis, o.result.testsRun,
                    String.join(", ", o.result.failing));
            lines.add(o.result.status + "," + o.target.label() + "," + o.millis + "," + o.result.testsRun);
        }
        long[] sorted = outcomes.stream().mapToLong(Outcome::millis).sorted().toArray();
        long median = sorted.length == 0 ? 0 : sorted[sorted.length / 2];
        System.out.printf(
                "%nMutants: %d, killed: %d, survived: %d, no coverage: %d, errors: %d%nMutant time: %d s total, %d ms median. Startup and baseline: %d s%n",
                outcomes.size(), count(outcomes, Status.KILLED), count(outcomes, Status.SURVIVED),
                count(outcomes, Status.NO_COVERAGE), count(outcomes, Status.ERROR), total / 1000, median,
                fixedCost / 1000);
        if (csv != null) {
            Files.write(csv, lines);
        }
    }

    /**
     * Compares the mutation run with one normal run of the tests, which is one {@code mvn surefire:test}
     * of the module without any mutant.
     */
    private static void compare(List<Outcome> outcomes, long mutationMillis, int referenceTests, long referenceMillis) {
        long executions = outcomes.stream().mapToLong(o -> o.result.testsRun).sum();
        double time = (double) mutationMillis / referenceMillis;
        double tests = (double) executions / referenceTests;
        System.out.printf("Normal test run: %d tests in %.1f s%n", referenceTests, referenceMillis / 1000.0);
        System.out.printf("Mutation run: %d mutants, %d test executions in %.1f s, startup and baseline included%n",
                outcomes.size(), executions, mutationMillis / 1000.0);
        System.out.printf("Compared with the normal test run: %.1f times the time (%+.0f%%), %.1f times the test executions (%+.0f%%)%n",
                time, (time - 1) * 100, tests, (tests - 1) * 100);
    }

    private static long count(List<Outcome> outcomes, Status status) {
        return outcomes.stream().filter(o -> o.result.status == status).count();
    }

    /**
     * Starts one Maven build per test run. A run whose tests all end in error, or that prints no
     * test summary, is reported as {@link Status#ERROR} because the application did not start, which
     * says nothing about the tests.
     */
    static final class MavenExecutor implements TestExecutor {
        private final Path module;
        private final List<String> command;
        private final Map<String, String> environment;
        private final Path classes;
        private final Map<String, Set<String>> testsReaching;
        private final List<Target> targets;

        MavenExecutor(Path module, List<String> mavenArgs) {
            this(module, mavenArgs, Map.of());
        }

        MavenExecutor(Path module, List<String> mavenArgs, Map<String, String> environment) {
            this(module, mavenArgs, environment, null, null, List.of());
        }

        /**
         * With {@code testsReaching}, a mutant only runs the test classes that reach its method, and the
         * run without a mutant those that reach any of the targets.
         */
        MavenExecutor(Path module, List<String> mavenArgs, Map<String, String> environment, Path classes,
                Map<String, Set<String>> testsReaching, List<Target> targets) {
            this.module = module;
            this.environment = environment;
            this.classes = classes;
            this.testsReaching = testsReaching;
            this.targets = targets;
            this.command = new ArrayList<>(List.of("mvn", "-B", "surefire:test", "-Dcacheteria.enabled=false"));
            this.command.addAll(mavenArgs);
        }

        private List<String> commandFor(Target target) {
            if (testsReaching == null) {
                return command;
            }
            Set<String> tests = new TreeSet<>();
            for (Target each : target == null ? targets : List.of(target)) {
                tests.addAll(testsReaching.getOrDefault(methodOf(classes, each), Set.of()));
            }
            List<String> selected = new ArrayList<>(command);
            selected.add("-Dtest=" + String.join(",", tests));
            return selected;
        }

        @Override
        public Result baseline() throws Exception {
            return run(null);
        }

        @Override
        public Result run(Target target) throws Exception {
            ProcessBuilder builder = new ProcessBuilder(commandFor(target)).directory(module.toFile())
                    .redirectErrorStream(true);
            builder.environment().putAll(environment);
            Process process = builder.start();
            List<String> failing = new ArrayList<>();
            int tests = -1;
            int failures = 0;
            int errors = 0;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    Matcher summary = SUREFIRE_SUMMARY.matcher(line);
                    if (summary.find()) {
                        tests = Integer.parseInt(summary.group(1));
                        failures = Integer.parseInt(summary.group(2));
                        errors = Integer.parseInt(summary.group(3));
                    }
                    int marker = line.indexOf(" <<< ");
                    if (marker > 0 && !line.contains("Tests run:") && line.contains("--")) {
                        String name = line.substring(0, marker);
                        name = name.substring(name.lastIndexOf('.', name.lastIndexOf('.') - 1) + 1);
                        name = name.replaceAll(" -- Time elapsed.*", "");
                        if (!failing.contains(name)) {
                            failing.add(name);
                        }
                    }
                }
            }
            int exit = process.waitFor();
            if (tests <= 0 || errors == tests) {
                return new Result(Status.ERROR, Math.max(tests, 0), failing);
            }
            if (failures > 0 || errors > 0) {
                return new Result(Status.KILLED, tests, failing);
            }
            return new Result(exit == 0 ? Status.SURVIVED : Status.ERROR, tests, failing);
        }
    }

    /**
     * Keeps one dev mode JVM running and asks it to run the tests through the Dev MCP endpoint. Dev
     * mode notices the changed class file, augments the application again inside the same JVM and
     * runs the tests, so a mutant pays neither for a Maven start nor for a new JVM.
     */
    static final class DevModeExecutor implements TestExecutor {
        private static final Pattern PASSED = Pattern.compile("\\\\\"currentPassedCount\\\\\" : (\\d+)");
        private static final Pattern FAILED = Pattern.compile("\\\\\"currentFailedCount\\\\\" : (\\d+)");
        private static final Pattern DISPLAY_NAME = Pattern.compile("\\\\\"displayName\\\\\" : \\\\\"([^\\\\]+)\\\\\"");

        private final Process process;
        private final HttpClient client = HttpClient.newHttpClient();
        private final URI endpoint;
        private final Path classes;
        private final String select;

        DevModeExecutor(Path module, Path classes, int port, String select, List<String> mavenArgs) throws Exception {
            this.endpoint = URI.create("http://localhost:" + port + "/q/dev-mcp");
            this.classes = classes;
            this.select = select;
            List<String> command = new ArrayList<>(List.of("mvn", "-B", "quarkus:dev", "-Dcacheteria.enabled=false",
                    "-Ddebug=false", "-Dquarkus.http.port=" + port, "-Dquarkus.http.test-port=" + (port + 1),
                    "-Dquarkus.dev-mcp.enabled=true", "-Dquarkus.console.enabled=false",
                    "-Dquarkus.live-reload.enabled=false", "-Dquarkus.analytics.disabled=true"));
            command.addAll(mavenArgs);
            Path log = module.resolve("target/mutation-dev-mode.log");
            this.process = new ProcessBuilder(command).directory(module.toFile()).redirectErrorStream(true)
                    .redirectOutput(log.toFile()).start();
            long deadline = System.currentTimeMillis() + Duration.ofMinutes(5).toMillis();
            while (true) {
                if (!process.isAlive()) {
                    throw new IllegalStateException("Dev mode stopped, see " + log);
                }
                try {
                    post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}", Duration.ofSeconds(5));
                    return;
                } catch (IOException e) {
                    if (System.currentTimeMillis() > deadline) {
                        close();
                        throw new IllegalStateException("Dev mode did not start, see " + log);
                    }
                    Thread.sleep(500);
                }
            }
        }

        @Override
        public Result baseline() throws Exception {
            call("devui-testing_runTests", "");
            return call("devui-testing_runTests", "");
        }

        @Override
        public Result run(Target target) throws Exception {
            if (select.equals("sibling")) {
                String mutated = classes.relativize(target.classFile).toString().replace(".class", "").replace('/', '.');
                String testClass = mutated.replaceAll("Resource$", "") + "Test";
                return call("devui-testing_runTest", "\"className\":\"" + testClass + "\"");
            }
            return call(select.equals("affected") ? "devui-testing_runAffectedTests" : "devui-testing_runTests", "");
        }

        private Result call(String name, String arguments) throws Exception {
            String body;
            try {
                body = post("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"" + name
                        + "\",\"arguments\":{" + arguments + "}}}", Duration.ofMinutes(10));
            } catch (IOException e) {
                return new Result(Status.ERROR, 0, List.of(e.toString()));
            }
            Matcher passed = PASSED.matcher(body);
            Matcher failed = FAILED.matcher(body);
            if (!passed.find() || !failed.find() || body.contains("\"isError\" : true")) {
                return new Result(Status.ERROR, 0, List.of(body.length() > 300 ? body.substring(0, 300) : body));
            }
            int passedCount = Integer.parseInt(passed.group(1));
            int failedCount = Integer.parseInt(failed.group(1));
            if (passedCount + failedCount == 0) {
                return new Result(Status.ERROR, 0, List.of("no test was run"));
            }
            List<String> failing = new ArrayList<>();
            int from = body.indexOf("\\\"failing\\\" : [");
            int to = body.indexOf("\\\"full\\\"");
            if (from >= 0 && to > from) {
                Matcher names = DISPLAY_NAME.matcher(body.substring(from, to));
                while (names.find()) {
                    failing.add(names.group(1));
                }
            }
            return new Result(failedCount > 0 ? Status.KILLED : Status.SURVIVED, passedCount + failedCount, failing);
        }

        private String post(String json, Duration timeout) throws IOException, InterruptedException {
            HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode());
            }
            return response.body();
        }

        @Override
        public void close() {
            process.descendants().forEach(ProcessHandle::destroy);
            process.destroy();
        }
    }

    private static void restore(Path classFile, byte[] original) {
        try {
            Files.write(classFile, original);
        } catch (IOException e) {
            System.err.println("FAILED TO RESTORE " + classFile + ": " + e);
        }
    }

    private static boolean isTarget(String descriptor) {
        return TARGET_PREFIXES.stream().anyMatch(descriptor::startsWith);
    }

    private static List<Target> scan(Path classes) throws IOException {
        List<Target> targets = new ArrayList<>();
        ClassFile cf = ClassFile.of();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(classes)) {
            files = walk.filter(p -> p.toString().endsWith(".class")).sorted().toList();
        }
        for (Path file : files) {
            ClassModel model = cf.parse(file);
            for (MethodModel method : model.methods()) {
                String name = method.methodName().stringValue();
                String descriptor = method.methodType().stringValue();
                method.findAttribute(java.lang.classfile.Attributes.runtimeVisibleAnnotations()).ifPresent(attribute -> {
                    for (Annotation a : attribute.annotations()) {
                        if (isTarget(a.className().stringValue())) {
                            targets.add(new Target(file, name, descriptor, a.className().stringValue(), -1));
                        }
                    }
                });
                method.findAttribute(java.lang.classfile.Attributes.runtimeVisibleParameterAnnotations()).ifPresent(attribute -> {
                    List<List<Annotation>> perParameter = attribute.parameterAnnotations();
                    for (int i = 0; i < perParameter.size(); i++) {
                        for (Annotation a : perParameter.get(i)) {
                            if (isTarget(a.className().stringValue())) {
                                targets.add(new Target(file, name, descriptor, a.className().stringValue(), i));
                            }
                        }
                    }
                });
            }
        }
        return targets;
    }

    private static byte[] mutate(Target target, byte[] original) {
        ClassFile cf = ClassFile.of();
        return cf.transformClass(cf.parse(original), ClassTransform.transformingMethods(
                m -> m.methodName().stringValue().equals(target.methodName)
                        && m.methodType().stringValue().equals(target.methodDescriptor),
                (builder, element) -> {
                    if (target.parameterIndex < 0 && element instanceof RuntimeVisibleAnnotationsAttribute attribute) {
                        builder.with(RuntimeVisibleAnnotationsAttribute.of(attribute.annotations().stream()
                                .filter(a -> !a.className().stringValue().equals(target.annotation)).toList()));
                    } else if (target.parameterIndex >= 0
                            && element instanceof RuntimeVisibleParameterAnnotationsAttribute attribute) {
                        List<List<Annotation>> updated = new ArrayList<>();
                        List<List<Annotation>> current = attribute.parameterAnnotations();
                        for (int i = 0; i < current.size(); i++) {
                            if (i == target.parameterIndex) {
                                updated.add(current.get(i).stream()
                                        .filter(a -> !a.className().stringValue().equals(target.annotation)).toList());
                            } else {
                                updated.add(current.get(i));
                            }
                        }
                        builder.with(RuntimeVisibleParameterAnnotationsAttribute.of(updated));
                    } else {
                        builder.with(element);
                    }
                }));
    }
}
