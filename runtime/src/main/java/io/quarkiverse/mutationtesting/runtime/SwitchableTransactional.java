package io.quarkiverse.mutationtesting.runtime;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.interceptor.InterceptorBinding;

/**
 * Added in tests to every method annotated with {@code @Transactional}, so that the interceptors that
 * switch the mutant removing that annotation run around the transactional interceptor.
 */
@InterceptorBinding
@Target({ ElementType.METHOD, ElementType.TYPE })
@Retention(RetentionPolicy.RUNTIME)
public @interface SwitchableTransactional {
}
