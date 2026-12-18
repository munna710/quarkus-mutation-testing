package io.quarkiverse.mutationtesting.runtime;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.enterprise.inject.spi.Bean;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.validation.executable.ExecutableValidator;
import jakarta.validation.metadata.BeanDescriptor;

import io.quarkus.arc.Arc;

/**
 * Replaces the validator of Quarkus in tests, so that the mutant that removes a constraint or
 * {@code @Valid} from a method or from one of its parameters can be tried without building and starting
 * the application again. Only the validation of method calls is affected.
 * <p>
 * The validator of Quarkus is looked up on first use and not injected, because this bean has the same
 * type and takes its place.
 */
@Alternative
@Priority(1)
@ApplicationScoped
public class SwitchableValidator implements Validator {

    private final Map<Method, List<Method>> declarations = new ConcurrentHashMap<>();
    private volatile Validator original;

    @Override
    public <T> Set<ConstraintViolation<T>> validate(T object, Class<?>... groups) {
        return original().validate(object, groups);
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateProperty(T object, String propertyName, Class<?>... groups) {
        return original().validateProperty(object, propertyName, groups);
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateValue(Class<T> beanType, String propertyName, Object value,
            Class<?>... groups) {
        return original().validateValue(beanType, propertyName, value, groups);
    }

    @Override
    public BeanDescriptor getConstraintsForClass(Class<?> clazz) {
        return original().getConstraintsForClass(clazz);
    }

    @Override
    public <T> T unwrap(Class<T> type) {
        return original().unwrap(type);
    }

    @Override
    public ExecutableValidator forExecutables() {
        return new SwitchableExecutableValidator(original().forExecutables(), declarations);
    }

    private Validator original() {
        Validator validator = original;
        if (validator == null) {
            BeanManager beanManager = Arc.container().beanManager();
            for (Bean<?> bean : beanManager.getBeans(Validator.class)) {
                if (!SwitchableValidator.class.equals(bean.getBeanClass())) {
                    validator = (Validator) beanManager.getReference(bean, Validator.class,
                            beanManager.createCreationalContext(bean));
                }
            }
            if (validator == null) {
                throw new IllegalStateException("The validator of Quarkus was not found");
            }
            original = validator;
        }
        return validator;
    }
}
