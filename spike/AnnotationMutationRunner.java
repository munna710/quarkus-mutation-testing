import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.classfile.Annotation;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Spike runner for annotation mutants. For every method or parameter that carries one of the
 * target annotations, it removes that single annotation from the compiled class, runs the tests
 * of the module against the mutated classes, and restores the original class file afterwards.
 * Usage: java AnnotationMutationRunner.java MODULE_DIR [TEST_COMMAND_ARGS...]
 */
public class AnnotationMutationRunner {

    private static final List<String> TARGET_PREFIXES = List.of(
            "Ljakarta/annotation/security/RolesAllowed;",
            "Ljakarta/annotation/security/DenyAll;",
            "Lio/quarkus/security/Authenticated;",
            "Ljakarta/transaction/Transactional;",
            "Ljakarta/validation/Valid;",
            "Ljakarta/validation/constraints/");

    record Target(Path classFile, String methodName, String methodDescriptor, String annotation, int parameterIndex) {
        String label() {
            String where = parameterIndex < 0 ? "method" : "param " + parameterIndex;
            String simple = annotation.substring(annotation.lastIndexOf('/') + 1, annotation.length() - 1);
            String owner = classFile.getFileName().toString().replace(".class", "");
            return owner + "#" + methodName + " (" + where + ") @" + simple;
        }
    }

    record Outcome(Target target, boolean killed, long millis, List<String> failingTests) {
    }

    public static void main(String[] args) throws Exception {
        Path module = Path.of(args[0]).toAbsolutePath();
        List<String> command = new ArrayList<>(List.of("mvn", "-B", "surefire:test"));
        for (int i = 1; i < args.length; i++) {
            command.add(args[i]);
        }
        Path classes = module.resolve("target/classes");
        List<Target> targets = scan(classes);
        System.out.println("Annotation targets found: " + targets.size());

        long baselineStart = System.currentTimeMillis();
        Result baseline = runTests(module, command);
        System.out.println("Baseline: " + (baseline.exit == 0 ? "tests pass" : "TESTS FAIL, aborting") + " in "
                + (System.currentTimeMillis() - baselineStart) + " ms");
        if (baseline.exit != 0) {
            System.exit(2);
        }

        List<Outcome> outcomes = new ArrayList<>();
        long totalStart = System.currentTimeMillis();
        for (Target target : targets) {
            byte[] original = Files.readAllBytes(target.classFile);
            Thread restore = new Thread(() -> restore(target.classFile, original));
            Runtime.getRuntime().addShutdownHook(restore);
            long start = System.currentTimeMillis();
            try {
                Files.write(target.classFile, mutate(target, original));
                Result result = runTests(module, command);
                outcomes.add(new Outcome(target, result.exit != 0, System.currentTimeMillis() - start, result.failing));
            } finally {
                restore(target.classFile, original);
                Runtime.getRuntime().removeShutdownHook(restore);
            }
        }
        long total = System.currentTimeMillis() - totalStart;

        System.out.println();
        System.out.printf("%-8s %-60s %8s  %s%n", "STATUS", "MUTANT", "TIME", "KILLED BY");
        long killed = 0;
        for (Outcome o : outcomes) {
            if (o.killed) {
                killed++;
            }
            System.out.printf("%-8s %-60s %6d ms  %s%n", o.killed ? "KILLED" : "SURVIVED", o.target.label(), o.millis,
                    String.join(", ", o.failingTests));
        }
        System.out.printf("%nMutants: %d, killed: %d, survived: %d, total time: %d s%n", outcomes.size(), killed,
                outcomes.size() - killed, total / 1000);
    }

    record Result(int exit, List<String> failing) {
    }

    private static Result runTests(Path module, List<String> command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).directory(module.toFile()).redirectErrorStream(true).start();
        List<String> failing = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int marker = line.indexOf(" <<< FAILURE!");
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
        return new Result(process.waitFor(), failing);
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
