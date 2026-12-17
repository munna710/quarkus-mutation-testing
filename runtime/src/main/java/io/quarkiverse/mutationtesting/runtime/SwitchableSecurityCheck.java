package io.quarkiverse.mutationtesting.runtime;

import java.lang.reflect.Method;
import java.util.Set;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.spi.runtime.MethodDescription;
import io.quarkus.security.spi.runtime.SecurityCheck;
import io.smallrye.mutiny.Uni;

/**
 * The security check of one method, skipped while the mutant that removes the security annotation of
 * that method is active. It is meant for a method whose class has no security annotation of its own. The check that applies to
 * methods without a security annotation, when the
 * application configures one, is applied instead.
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

    SwitchableSecurityCheck(SecurityCheck original, SecurityCheck checkWithoutAnnotation, MethodDescription method) {
        this.original = original;
        this.checkWithoutAnnotation = checkWithoutAnnotation;
        this.className = method.getClassName();
        this.methodName = method.getMethodName();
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
        MutantCoverage.reached(className, methodName);
        return ActiveMutant.isAnyOf(className, methodName, SECURITY_ANNOTATIONS) ? checkWithoutAnnotation : original;
    }
}
