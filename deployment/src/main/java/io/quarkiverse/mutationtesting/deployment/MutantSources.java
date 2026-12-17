package io.quarkiverse.mutationtesting.deployment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.smallrye.classfile.Attributes;
import io.smallrye.classfile.ClassFile;
import io.smallrye.classfile.ClassModel;
import io.smallrye.classfile.CodeElement;
import io.smallrye.classfile.CodeModel;
import io.smallrye.classfile.MethodModel;
import io.smallrye.classfile.instruction.LineNumber;

/**
 * Where the mutants are in the sources of the application, read from the class files.
 */
final class MutantSources {

    private MutantSources() {
    }

    /**
     * One line for every method that has a mutant: class, method, descriptor, source file and the first line
     * of the body of the method, separated by tabs. The line is 1 when the class file does not have it.
     *
     * @param classFile gives the bytes of a class of the application, or {@code null}
     */
    static List<String> lines(Collection<Mutant> mutants, Function<String, byte[]> classFile) {
        Map<String, Set<String>> methodsOf = new LinkedHashMap<>();
        for (Mutant mutant : mutants) {
            methodsOf.computeIfAbsent(mutant.className(), className -> new LinkedHashSet<>())
                    .add(mutant.methodName() + '\t' + mutant.methodDescriptor());
        }
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, Set<String>> methods : methodsOf.entrySet()) {
            String className = methods.getKey();
            String sourceFile = sourceFileNamedAfter(className);
            Map<String, Integer> firstLineOf = new HashMap<>();
            byte[] bytes = classFile.apply(className);
            if (bytes != null) {
                ClassModel model = ClassFile.of().parse(bytes);
                sourceFile = model.findAttribute(Attributes.sourceFile())
                        .map(attribute -> attribute.sourceFile().stringValue()).orElse(sourceFile);
                for (MethodModel method : model.methods()) {
                    String key = method.methodName().stringValue() + '\t' + method.methodType().stringValue();
                    if (methods.getValue().contains(key)) {
                        method.code().ifPresent(code -> firstLineOf.put(key, firstLine(code)));
                    }
                }
            }
            for (String method : methods.getValue()) {
                lines.add(className + '\t' + method + '\t' + sourceFile + '\t' + firstLineOf.getOrDefault(method, 1));
            }
        }
        return lines;
    }

    private static int firstLine(CodeModel code) {
        int first = Integer.MAX_VALUE;
        for (CodeElement element : code) {
            if (element instanceof LineNumber lineNumber) {
                first = Math.min(first, lineNumber.line());
            }
        }
        return first == Integer.MAX_VALUE ? 1 : first;
    }

    private static String sourceFileNamedAfter(String className) {
        String simpleName = className.substring(className.lastIndexOf('.') + 1);
        int nested = simpleName.indexOf('$');
        return (nested < 0 ? simpleName : simpleName.substring(0, nested)) + ".java";
    }
}
