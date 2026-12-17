package io.quarkiverse.mutationtesting.runtime;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.ClassTemplate;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Makes JUnit repeat a test class for the annotation mutants that its tests reach.
 * <p>
 * It is not meant to be written in a test. The extension adds it to every {@code @QuarkusTest} class
 * while the application is built for the tests, when {@code quarkus.mutation-testing.enabled} is set.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Inherited
@ClassTemplate
@ExtendWith(MutantInvocations.class)
public @interface MutationRun {

    /**
     * The file that the report of the run is written to.
     */
    String report();

    /**
     * The most mutants that the run tries, or {@link RunLimit#NONE}.
     */
    int maxMutants() default RunLimit.NONE;

    /**
     * The milliseconds after which the run tries no further mutant, or {@link RunLimit#NONE}.
     */
    long timeBudgetMillis() default RunLimit.NONE;

    /**
     * The least share of killed mutants, in percent, or {@link Thresholds#NONE}.
     */
    int failUnder() default Thresholds.NONE;

    /**
     * Whether a mutant that no test reaches fails the run.
     */
    boolean failOnUncovered() default false;
}
