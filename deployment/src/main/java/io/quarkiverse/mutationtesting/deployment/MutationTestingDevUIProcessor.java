package io.quarkiverse.mutationtesting.deployment;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutantInvocations;
import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig;
import io.quarkiverse.mutationtesting.runtime.Switchability;
import io.quarkus.deployment.IsLocalDevelopment;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.deployment.builditem.ApplicationArchivesBuildItem;
import io.quarkus.deployment.dev.RuntimeUpdatesProcessor;
import io.quarkus.deployment.dev.testing.TestSupport;
import io.quarkus.deployment.pkg.builditem.OutputTargetBuildItem;
import io.quarkus.devui.spi.buildtime.BuildTimeActionBuildItem;
import io.quarkus.devui.spi.page.CardPageBuildItem;
import io.quarkus.devui.spi.page.Page;

@BuildSteps(onlyIf = IsLocalDevelopment.class)
class MutationTestingDevUIProcessor {

    private static final String ENABLED = "quarkus.mutation-testing.enabled";

    /**
     * One run at a time, and not in the common pool, which Quarkus needs while it starts the application
     * of the tests. The thread ends when it is idle, so that it does not keep the class loader of an
     * application that was reloaded since.
     */
    private static final ExecutorService RUNS = oneThreadThatEndsWhenIdle();

    /**
     * Shows the mutants of the application in the Dev UI. The report is read again for every request, because a
     * run of the tests writes it while dev mode stays up.
     */
    @BuildStep
    void showTheMutants(MutationTestingBuildTimeConfig config, ApplicationArchivesBuildItem archives,
            OutputTargetBuildItem outputTarget, BuildProducer<CardPageBuildItem> cards,
            BuildProducer<BuildTimeActionBuildItem> actions) {
        Map<Mutant, Switchability> mutants = MutantDiscovery.mutants(archives.getRootArchive().getIndex(),
                MutantSelection.of(config));
        Path report = MutationTestingProcessor.reportDirectory(config, outputTarget).resolve("mutations.tsv");

        CardPageBuildItem card = new CardPageBuildItem();
        card.addPage(Page.webComponentPageBuilder()
                .title("Mutants")
                .icon("font-awesome-solid:bug")
                .componentLink("qwc-mutation-testing-mutants.js")
                .staticLabel(Integer.toString(mutants.size())));
        cards.produce(card);

        BuildTimeActionBuildItem action = new BuildTimeActionBuildItem();
        action.actionBuilder()
                .methodName("getMutants")
                .description("Lists the annotation mutants of the application, each with the result of the last run of"
                        + " the tests with quarkus.mutation-testing.enabled=true: KILLED, SURVIVED, UNDECIDED, NOT_RUN,"
                        + " NO_COVERAGE, NOT_SWITCHED, or no result when no run tried it.")
                .function(ignored -> LastRun.read(mutants, report))
                .build();
        action.actionBuilder()
                .methodName("runMutants")
                .description("Runs all the tests of the application with the annotation mutants, as a run of the tests"
                        + " with quarkus.mutation-testing.enabled=true does, and lists the mutants with their results"
                        + " when the run is over. It does not need continuous testing to be started.")
                .function(ignored -> {
                    Optional<TestSupport> tests = TestSupport.instance();
                    if (tests.isEmpty()) {
                        return CompletableFuture.completedFuture(null);
                    }
                    return CompletableFuture.supplyAsync(() -> {
                        runTheTestsWithTheMutants(tests.get(), null);
                        return LastRun.read(mutants, report);
                    }, RUNS);
                })
                .build();
        action.actionBuilder()
                .methodName("runMutant")
                .description("Runs the tests of the application with one annotation mutant and updates its result in"
                        + " the report of the last run, leaving the results of the other mutants as they were. It does"
                        + " not need continuous testing to be started.")
                .parameter("mutant", "The name of the mutant to try, as getMutants returns it.")
                .function(params -> {
                    String mutant = params.get("mutant");
                    if (mutant == null || mutant.isBlank() || !isSwitchable(mutants, mutant)) {
                        return CompletableFuture.completedFuture(null);
                    }
                    Optional<TestSupport> tests = TestSupport.instance();
                    if (tests.isEmpty()) {
                        return CompletableFuture.completedFuture(null);
                    }
                    return CompletableFuture.supplyAsync(() -> {
                        runTheTestsWithTheMutants(tests.get(), mutant);
                        return LastRun.read(mutants, report);
                    }, RUNS);
                })
                .build();
        actions.produce(action);
    }

    private static boolean isSwitchable(Map<Mutant, Switchability> mutants, String name) {
        for (Map.Entry<Mutant, Switchability> entry : mutants.entrySet()) {
            if (entry.getValue() == Switchability.SWITCHABLE && name.equals(entry.getKey().name())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The application of the tests is built again for every run, in this JVM, so a system property is what
     * switches the mutants on for this run and for no other.
     */
    private static void runTheTestsWithTheMutants(TestSupport tests, String onlyMutant) {
        if (RuntimeUpdatesProcessor.INSTANCE != null) {
            RuntimeUpdatesProcessor.INSTANCE.checkForChangedClassesForTests();
        }
        String beforeEnabled = System.getProperty(ENABLED);
        String beforeOnlyMutant = System.getProperty(MutantInvocations.ONLY_MUTANT_PROPERTY);
        System.setProperty(ENABLED, "true");
        if (onlyMutant == null) {
            System.clearProperty(MutantInvocations.ONLY_MUTANT_PROPERTY);
        } else {
            System.setProperty(MutantInvocations.ONLY_MUTANT_PROPERTY, onlyMutant);
        }
        try {
            tests.runAllTestsSynchronously();
        } finally {
            restoreProperty(ENABLED, beforeEnabled);
            restoreProperty(MutantInvocations.ONLY_MUTANT_PROPERTY, beforeOnlyMutant);
        }
    }

    private static void restoreProperty(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    private static ExecutorService oneThreadThatEndsWhenIdle() {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                runnable -> {
                    Thread thread = new Thread(runnable, "mutation-run");
                    thread.setDaemon(true);
                    return thread;
                });
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }
}
