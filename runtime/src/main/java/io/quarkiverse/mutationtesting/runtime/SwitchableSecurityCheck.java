package io.quarkiverse.mutationtesting.runtime;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.spi.runtime.MethodDescription;
import io.quarkus.security.spi.runtime.SecurityCheck;
import io.smallrye.mutiny.Uni;

/**
 * The security check of one method, skipped while the mutant that removes the security annotation of
 * that method is active. The check of the annotation of its class is applied instead, and when the class has
 * none, the check that the application configures for methods without a security annotation, if any.
 */
final class SwitchableSecurityCheck implements SecurityCheck {

    static final Set<String> SECURITY_ANNOTATIONS = Set.of(
            "jakarta.annotation.security.RolesAllowed",
            "jakarta.annotation.security.DenyAll",
            "io.quarkus.security.Authenticated",
            "io.quarkus.security.PermissionsAllowed");

    private final SecurityCheck original;
    private final SecurityCheck checkWithoutAnnotation;
    private final String className;
    private final String methodName;
    private final List<String> parameterTypes;

    SwitchableSecurityCheck(SecurityCheck original, SecurityCheck checkWithoutAnnotation, MethodDescription method) {
        this.original = original;
        this.checkWithoutAnnotation = checkWithoutAnnotation;
        this.className = method.getClassName();
        this.methodName = method.getMethodName();
        this.parameterTypes = method.getParameterTypes() == null ? null : Arrays.asList(method.getParameterTypes());
    }

    @Override
    public void apply(SecurityIdentity identity, Method method, Object[] parameters) {
        SecurityCheck check = current();
        if (check != null) {
            check.apply(identity, method, parameters);
        }
    }

    @Override
    public void apply(SecurityIdentity identity, MethodDescription method, Object[] parameters) {
        SecurityCheck check = current();
        if (check != null) {
            check.apply(identity, method, parameters);
        }
    }

    @Override
    public Uni<?> nonBlockingApply(SecurityIdentity identity, Method method, Object[] parameters) {
        SecurityCheck check = current();
        return check == null ? Uni.createFrom().nullItem() : check.nonBlockingApply(identity, method, parameters);
    }

    @Override
    public Uni<?> nonBlockingApply(SecurityIdentity identity, MethodDescription method, Object[] parameters) {
        SecurityCheck check = current();
        return check == null ? Uni.createFrom().nullItem() : check.nonBlockingApply(identity, method, parameters);
    }

    @Override
    public boolean isPermitAll() {
        return original.isPermitAll();
    }

    @Override
    public boolean requiresMethodArguments() {
        return original.requiresMethodArguments();
    }

    private SecurityCheck current() {
        MutantCoverage.reached(className, methodName, parameterTypes);
        return ActiveMutant.isAnyOf(className, methodName, parameterTypes, SECURITY_ANNOTATIONS)
                ? checkWithoutAnnotation
                : original;
    }
}