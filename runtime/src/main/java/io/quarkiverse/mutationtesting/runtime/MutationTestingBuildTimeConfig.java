package io.quarkiverse.mutationtesting.runtime;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Build time configuration of the mutation testing extension.
 */
@ConfigMapping(prefix = "quarkus.mutation-testing")
@ConfigRoot(phase = ConfigPhase.BUILD_TIME)
public interface MutationTestingBuildTimeConfig {

    /**
     * Whether the tests are repeated with every annotation mutant of the application.
     * <p>
     * When it is set, every {@code @QuarkusTest} class runs once more for each mutant that its tests reach,
     * in the same run of the tests and without starting the application again. A test that fails with a
     * mutant kills it and does not fail the build. The result is summed up at the end of the run and written
     * to the directory of {@code report.directory}, as {@code mutations.tsv} and, in the format of PIT, as
     * {@code mutations.xml}.
     * <p>
     * It only has an effect on the tests, so it can be set for a profile, on the command line or by an
     * environment variable.
     */
    @WithDefault("false")
    boolean enabled();

    /**
     * The kinds of annotation that are mutated.
     */
    Mutators mutators();

    /**
     * The classes whose annotations are mutated. Every class of the application is, when this is not set.
     * <p>
     * An element value can be:
     * <ul>
     * <li>a fully qualified class name, i.e. {@code org.acme.OrderService}</li>
     * <li>a simple class name, i.e. {@code OrderService}</li>
     * <li>a package name with suffix {@code .*}, i.e. {@code org.acme.*}, for the classes of that package</li>
     * <li>a package name with suffix {@code .**}, i.e. {@code org.acme.**}, for the classes of that package and
     * of the packages below it</li>
     * </ul>
     * A class that is named brings the classes nested in it.
     */
    Optional<List<String>> includeClasses();

    /**
     * The classes whose annotations are not mutated, written as for {@code include-classes}. A class that
     * matches both is not mutated.
     */
    Optional<List<String>> excludeClasses();

    /**
     * The test classes that are repeated for the mutants, written as for {@code include-classes}. Every
     * {@code @QuarkusTest} class is, when this is not set.
     * <p>
     * A test class that is left out runs once, as it does without the extension, and what its tests reach
     * does not count: a method that only such tests reach is reported as without coverage.
     */
    Optional<List<String>> includeTests();

    /**
     * The test classes that are not repeated for the mutants, written as for {@code include-classes}. A
     * test class that matches both is not repeated.
     */
    Optional<List<String>> excludeTests();

    /**
     * The most mutants that a run of the tests tries. There is no limit when this is not set.
     * <p>
     * The first mutants that the tests reach are tried, and the other ones that the tests reach are reported
     * as not run. With {@code 0} no mutant is tried and every test runs once, which is enough to list the
     * annotated methods that no test reaches.
     */
    OptionalInt maxMutants();

    /**
     * The time, counted from the first test class, after which a run of the tests tries no further mutant.
     * There is no limit when this is not set.
     * <p>
     * A mutant that is being tried is finished, and the ones that the tests reach and were not tried are
     * reported as not run.
     */
    Optional<Duration> timeBudget();

    /**
     * The least share of killed mutants, in percent from {@code 0} to {@code 100}, below which the run of the
     * tests fails. The result does not fail it when this is not set.
     * <p>
     * The share is counted among the mutants that the tests decided, the ones that were killed and the ones
     * that survived. A mutant that no test reaches does not count, see {@code fail-on-uncovered}. The failure
     * is reported when all the tests are over, as a failed test of its own.
     */
    OptionalInt failUnder();

    /**
     * Whether the run of the tests fails when no test reaches a mutant.
     * <p>
     * Together with {@code max-mutants=0} it makes sure that a test reaches every annotated method, without
     * trying a mutant.
     */
    @WithDefault("false")
    boolean failOnUncovered();

    /**
     * Where the result of a run is written.
     */
    Report report();

    interface Report {

        /**
         * The directory that the result of a run is written to. A path that is not absolute is taken from the
         * build directory, which is {@code target} with Maven.
         */
        @WithDefault("mutation-testing")
        String directory();
    }

    interface Mutators {

        /**
         * Whether {@code @RolesAllowed}, {@code @DenyAll}, {@code @Authenticated} and
         * {@code @PermissionsAllowed} are mutated.
         */
        @WithDefault("true")
        boolean security();

        /**
         * Whether {@code @Transactional} is mutated.
         */
        @WithDefault("true")
        boolean transaction();

        /**
         * Whether {@code @Valid} and the constraints of Jakarta Validation are mutated.
         */
        @WithDefault("true")
        boolean validation();
    }

    /**
     * Running the mutants in the background after continuous testing passes.
     */
    ContinuousTesting continuousTesting();

    interface ContinuousTesting {

        /**
         * Whether the mutants of the classes that changed run in the background after continuous testing
         * passes.
         */
        @WithDefault("false")
        boolean enabled();

        /**
         * The time, counted from the first test class, after which a background run from continuous testing
         * tries no further mutant.
         */
        @WithDefault("30s")
        Duration timeBudget();
    }

    enum Scope {
        /**
         * Every selected class of the application is mutated.
         */
        ALL,

        /**
         * Only classes whose source file changed since {@code changed.base} are mutated.
         */
        CHANGED
    }

    /**
     * Whether every selected class is mutated ({@code all}) or only the classes whose source file changed
     * since {@code changed.base} ({@code changed}).
     */
    @WithDefault("all")
    Scope scope();

    /**
     * Settings for {@code scope=changed}.
     */
    Changed changed();

    interface Changed {

        /**
         * Git ref to compare against when {@code scope=changed}. When omitted, the extension uses the merge
         * base with the default branch ({@code origin/HEAD}, {@code origin/main}, {@code origin/master},
         * {@code main}, {@code master}, or {@code HEAD~1}).
         */
        Optional<String> base();
    }

    /**
     * Mutants suppressed by configuration, each with a target pattern and a reason.
     */
    Map<String, Suppression> suppress();

    interface Suppression {

        /**
         * Which mutants are suppressed: a class pattern ({@code org.acme.OrderService}, {@code OrderService},
         * {@code org.acme.*}, {@code org.acme.**}), {@code <class>#<method>},
         * {@code <class>#<method>:<annotation>}, or an exact mutant name.
         */
        String target();

        /**
         * Why the matching mutants are suppressed.
         */
        String reason();
    }

    /**
     * The annotation mutant to apply during augmentation, written as
     * {@code <fully qualified class>#<method>:<fully qualified annotation>}.
     * The annotation is removed from that method before the CDI container and the other
     * extensions process the application classes.
     */
    Optional<String> annotationMutant();
}
