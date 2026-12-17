package io.quarkiverse.mutationtesting;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Suppresses mutation testing for one or all annotations on a method or class, recording the reason in
 * the report instead of running those mutants.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ ElementType.TYPE, ElementType.METHOD })
@Repeatable(SuppressMutant.List.class)
public @interface SuppressMutant {

    /**
     * Why this mutant is suppressed.
     */
    String reason();

    /**
     * Simple or fully qualified annotation names to suppress. When empty, every mutant on the method or class
     * is suppressed.
     */
    String[] annotations() default {};

    /**
     * Container annotation for repeatable {@link SuppressMutant} annotations.
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ ElementType.TYPE, ElementType.METHOD })
    @interface List {

        SuppressMutant[] value();
    }
}
