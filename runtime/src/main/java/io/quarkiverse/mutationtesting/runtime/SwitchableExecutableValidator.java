package io.quarkiverse.mutationtesting.runtime;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.validation.executable.ExecutableValidator;

/**
 * Validates a method call and leaves out the violations that the active mutant would not produce.
 * <p>
 * Without a constraint, the violations of that constraint on that element are gone and the others stay.
 * Without {@code @Valid}, the violations found inside the value are gone and the violations of the
 * constraints on the element itself stay.
 */
final class SwitchableExecutableValidator implements ExecutableValidator {

    private static final String VALID = "jakarta.validation.Valid";

    private final ExecutableValidator original;

    SwitchableExecutableValidator(ExecutableValidator original) {
        this.original = original;
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateParameters(T object, Method method, Object[] parameterValues,
            Class<?>... groups) {
        MutantCoverage.reached(method.getDeclaringClass().getName(), method.getName());
        return withoutActiveMutant(original.validateParameters(object, method, parameterValues, groups), method);
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateReturnValue(T object, Method method, Object returnValue,
            Class<?>... groups) {
        MutantCoverage.reached(method.getDeclaringClass().getName(), method.getName());
        return withoutActiveMutant(original.validateReturnValue(object, method, returnValue, groups), method);
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateConstructorParameters(Constructor<? extends T> constructor,
            Object[] parameterValues, Class<?>... groups) {
        return original.validateConstructorParameters(constructor, parameterValues, groups);
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateConstructorReturnValue(Constructor<? extends T> constructor,
            T createdObject, Class<?>... groups) {
        return original.validateConstructorReturnValue(constructor, createdObject, groups);
    }

    private static <T> Set<ConstraintViolation<T>> withoutActiveMutant(Set<ConstraintViolation<T>> violations,
            Method method) {
        if (violations.isEmpty() || System.getProperty(ActiveMutant.PROPERTY) == null) {
            return violations;
        }
        String className = method.getDeclaringClass().getName();
        Set<ConstraintViolation<T>> remaining = new LinkedHashSet<>();
        for (ConstraintViolation<T> violation : violations) {
            if (!removedByActiveMutant(violation, className, method.getName())) {
                remaining.add(violation);
            }
        }
        return remaining;
    }

    private static boolean removedByActiveMutant(ConstraintViolation<?> violation, String className, String methodName) {
        Iterator<Path.Node> path = violation.getPropertyPath().iterator();
        if (!path.hasNext()) {
            return false;
        }
        path.next();
        if (!path.hasNext()) {
            return false;
        }
        Path.Node element = path.next();
        int parameterIndex;
        if (element.getKind() == ElementKind.PARAMETER) {
            parameterIndex = element.as(Path.ParameterNode.class).getParameterIndex();
        } else if (element.getKind() == ElementKind.RETURN_VALUE) {
            parameterIndex = ActiveMutant.ON_METHOD;
        } else {
            return false;
        }
        String removed = ActiveMutant.annotationRemovedFrom(className, methodName, parameterIndex);
        if (removed == null) {
            return false;
        }
        boolean insideTheValue = false;
        while (path.hasNext()) {
            ElementKind kind = path.next().getKind();
            if (kind == ElementKind.PROPERTY || kind == ElementKind.BEAN) {
                insideTheValue = true;
            }
        }
        if (removed.equals(VALID)) {
            return insideTheValue;
        }
        return !insideTheValue
                && violation.getConstraintDescriptor().getAnnotation().annotationType().getName().equals(removed);
    }
}
