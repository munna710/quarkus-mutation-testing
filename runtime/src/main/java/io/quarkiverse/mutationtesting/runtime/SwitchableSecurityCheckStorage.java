package io.quarkiverse.mutationtesting.runtime;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.spi.Bean;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.inject.Inject;

import io.quarkus.arc.Arc;
import io.quarkus.security.spi.runtime.MethodDescription;
import io.quarkus.security.spi.runtime.SecurityCheck;
import io.quarkus.security.spi.runtime.SecurityCheckStorage;
import io.smallrye.common.annotation.Identifier;

/**
 * Replaces the security check storage of Quarkus in tests and hands out checks that can be switched off,
 * so that the mutant that removes a security annotation can be tried without building and starting
 * the application again.
 * <p>
 * The storage of Quarkus is looked up on first use and not injected, because this bean has the same
 * type and takes its place.
 */
@Alternative
@Priority(1)
@ApplicationScoped
public class SwitchableSecurityCheckStorage implements SecurityCheckStorage {

    private final Map<MethodDescription, SecurityCheck> switchableChecks = new ConcurrentHashMap<>();
    private volatile SecurityCheckStorage original;

    @Inject
    @Any
    Instance<SecurityCheck> checksOfClasses;

    @Override
    public SecurityCheck getSecurityCheck(MethodDescription methodDescription) {
        SecurityCheckStorage storage = original();
        SecurityCheck check = storage.getSecurityCheck(methodDescription);
        if (check == null) {
            return null;
        }
        return switchableChecks.computeIfAbsent(methodDescription,
                method -> new SwitchableSecurityCheck(check, checkWithoutTheAnnotationOf(method, storage), method));
    }

    private SecurityCheck checkWithoutTheAnnotationOf(MethodDescription method, SecurityCheckStorage storage) {
        Instance<SecurityCheck> ofTheClass = checksOfClasses.select(Identifier.Literal.of(method.getClassName()));
        return ofTheClass.isResolvable() ? ofTheClass.get() : storage.getDefaultSecurityCheck();
    }

    @Override
    public SecurityCheck getDefaultSecurityCheck() {
        return original().getDefaultSecurityCheck();
    }

    private SecurityCheckStorage original() {
        SecurityCheckStorage storage = original;
        if (storage == null) {
            BeanManager beanManager = Arc.container().beanManager();
            for (Bean<?> bean : beanManager.getBeans(SecurityCheckStorage.class)) {
                if (!SwitchableSecurityCheckStorage.class.equals(bean.getBeanClass())) {
                    storage = (SecurityCheckStorage) beanManager.getReference(bean, SecurityCheckStorage.class,
                            beanManager.createCreationalContext(bean));
                }
            }
            if (storage == null) {
                throw new IllegalStateException("The security check storage of Quarkus was not found");
            }
            original = storage;
        }
        return storage;
    }
}
