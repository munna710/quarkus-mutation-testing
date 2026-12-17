import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationValue;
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
 * have as a dependency. Only {@code @RolesAllowed} on a method can be switched for now.
 * <p>
 * {@code --select} only applies to dev mode. {@code all} runs every test, {@code affected} uses the
 * dev mode tool that runs the tests affected by the changed classes, and {@code sibling} runs only
 * the test class named after the mutated class ({@code FooResource} to {@code FooTest}). The last
 * one is a naming convention, not a real selection strategy. It shows what a mutant costs when only
 * the right test class runs.
 * <p>
 * Usage: java AnnotationMutationRunner.java MODULE_DIR [--mode=maven|dev|switch] [--select=all|affected|sibling]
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

    private static final Pattern SUREFIRE_CLASS = Pattern.compile(
            "Tests run: (\\d+), Failures: (\\d+), Errors: (\\d+), Skipped: (\\d+), Time elapsed: ([\\d.]+) s.* -- in (\\S+)");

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

        long startupStart = System.currentTimeMillis();
        try (TestExecutor executor = mode.equals("dev") ? new DevModeExecutor(module, classes, port, select, mavenArgs)
                : new MavenExecutor(module, mavenArgs)) {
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
     * classes. The subclass inherits the tests, switches the mutant on before them and off after them, so
     * the mutant is killed when a test of one of its subclasses fails. A mutant that no test reaches is
     * reported as {@link Status#NO_COVERAGE} without running anything. A mutant whose subclasses all end
     * in error says nothing and is reported as {@link Status#ERROR}. The generated classes are deleted
     * afterwards.
     */
    private static void runSwitched(Path module, Path classes, List<Target> targets, List<String> mavenArgs, Path csv)
            throws Exception {
        Path testClasses = module.resolve("target/test-classes");
        Path coverageFile = module.resolve("target/mutation-coverage.txt").toAbsolutePath();
        Files.deleteIfExists(coverageFile);
        long referenceStart = System.currentTimeMillis();
        Result reference = new MavenExecutor(module, mavenArgs, Map.of(COVERAGE_FILE_VARIABLE, coverageFile.toString()))
                .run(null);
        long referenceMillis = System.currentTimeMillis() - referenceStart;
        if (reference.status != Status.SURVIVED) {
            System.out.println("The tests do not pass without mutants: " + reference.failing);
            System.exit(2);
        }
        Map<String, Set<String>> testsReaching = testsReaching(coverageFile, testClasses);

        Map<Target, List<String>> mutantClasses = new LinkedHashMap<>();
        List<Path> generated = new ArrayList<>();
        int skipped = 0;
        int count = 0;
        try {
            for (Target target : targets) {
                if (!canBeSwitched(target)) {
                    skipped++;
                    continue;
                }
                String mutated = classes.relativize(target.classFile).toString().replace(".class", "").replace('/', '.');
                String mutant = mutated + "#" + target.methodName + ":"
                        + target.annotation.substring(1, target.annotation.length() - 1).replace('/', '.')
                        + (target.parameterIndex < 0 ? "" : "@" + target.parameterIndex);
                List<String> names = new ArrayList<>();
                for (String testClass : testsReaching.getOrDefault(mutated + "#" + target.methodName, Set.of())) {
                    int dot = testClass.lastIndexOf('.');
                    String name = testClass.substring(0, dot + 1) + String.format("Mutant%05d", count++)
                            + testClass.substring(dot + 1);
                    Path file = testClasses.resolve(name.replace('.', '/') + ".class");
                    Files.write(file, mutantTestClass(name, testClass, mutant));
                    generated.add(file);
                    names.add(name);
                }
                mutantClasses.put(target, names);
            }
            System.out.println("Mutants that can be switched: " + mutantClasses.size() + ", left out: " + skipped
                    + ", test classes to run: " + count);

            Map<String, Result> results = new LinkedHashMap<>();
            Map<String, Long> times = new LinkedHashMap<>();
            Map<String, List<String>> failing = new LinkedHashMap<>();
            long start = System.currentTimeMillis();
            if (count > 0) {
                runMutantClasses(module, mavenArgs, results, times, failing);
            }
            long wall = System.currentTimeMillis() - start;

            List<Outcome> outcomes = new ArrayList<>();
            long inTests = 0;
            for (Map.Entry<Target, List<String>> entry : mutantClasses.entrySet()) {
                List<String> names = entry.getValue();
                if (names.isEmpty()) {
                    outcomes.add(new Outcome(entry.getKey(), new Result(Status.NO_COVERAGE, 0, List.of()), 0));
                    continue;
                }
                long millis = 0;
                int testsRun = 0;
                boolean killed = false;
                boolean survived = false;
                List<String> killedBy = new ArrayList<>();
                for (String name : names) {
                    Result result = results.get(name);
                    millis += times.getOrDefault(name, 0L);
                    if (result == null) {
                        continue;
                    }
                    testsRun += result.testsRun;
                    killed |= result.status == Status.KILLED;
                    survived |= result.status == Status.SURVIVED;
                    killedBy.addAll(failing.getOrDefault(name, List.of()));
                }
                inTests += millis;
                Status status = killed ? Status.KILLED : survived ? Status.SURVIVED : Status.ERROR;
                outcomes.add(new Outcome(entry.getKey(), new Result(status, testsRun, killedBy), millis));
            }
            report(outcomes, inTests, wall - inTests, csv);
            compare(outcomes, wall, reference.testsRun, referenceMillis);
        } finally {
            for (Path file : generated) {
                Files.deleteIfExists(file);
            }
        }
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

    private static void runMutantClasses(Path module, List<String> mavenArgs, Map<String, Result> results,
            Map<String, Long> times, Map<String, List<String>> failing) throws Exception {
        List<String> command = new ArrayList<>(
                List.of("mvn", "-B", "surefire:test", "-Dcacheteria.enabled=false", "-Dtest=Mutant*"));
        command.addAll(mavenArgs);
        Process process = new ProcessBuilder(command).directory(module.toFile()).redirectErrorStream(true).start();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                Matcher perClass = SUREFIRE_CLASS.matcher(line);
                if (perClass.find()) {
                    int tests = Integer.parseInt(perClass.group(1));
                    int failures = Integer.parseInt(perClass.group(2));
                    int errors = Integer.parseInt(perClass.group(3));
                    String name = perClass.group(6);
                    Status status = tests == 0 || errors == tests ? Status.ERROR
                            : failures + errors > 0 ? Status.KILLED : Status.SURVIVED;
                    results.put(name, new Result(status, tests, failing.getOrDefault(name, List.of())));
                    times.put(name, Math.round(Double.parseDouble(perClass.group(5)) * 1000));
                    continue;
                }
                int marker = line.indexOf(" <<< ");
                int elapsed = line.indexOf(" -- Time elapsed");
                if (marker > 0 && elapsed > 0 && line.startsWith("[ERROR] ")) {
                    String test = line.substring("[ERROR] ".length(), elapsed);
                    int method = test.lastIndexOf('.');
                    failing.computeIfAbsent(test.substring(0, method), k -> new ArrayList<>())
                            .add(test.substring(method + 1));
                }
            }
        }
        process.waitFor();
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

    private static byte[] mutantTestClass(String name, String testClass, String mutant) {
        ClassDesc parent = ClassDesc.of(testClass);
        ClassDesc system = ClassDesc.of("java.lang.System");
        ClassDesc string = ConstantDescs.CD_String;
        return ClassFile.of().build(ClassDesc.of(name), type -> type
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER)
                .withSuperclass(parent)
                .with(RuntimeVisibleAnnotationsAttribute.of(Annotation.of(ClassDesc.of("io.quarkus.test.junit.QuarkusTest"))))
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

        MavenExecutor(Path module, List<String> mavenArgs) {
            this(module, mavenArgs, Map.of());
        }

        MavenExecutor(Path module, List<String> mavenArgs, Map<String, String> environment) {
            this.module = module;
            this.environment = environment;
            this.command = new ArrayList<>(List.of("mvn", "-B", "surefire:test", "-Dcacheteria.enabled=false"));
            this.command.addAll(mavenArgs);
        }

        @Override
        public Result baseline() throws Exception {
            return run(null);
        }

        @Override
        public Result run(Target target) throws Exception {
            ProcessBuilder builder = new ProcessBuilder(command).directory(module.toFile()).redirectErrorStream(true);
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
