package io.quarkiverse.mutationtesting.deployment;

import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutantInvocations;
import io.quarkiverse.mutationtesting.runtime.Switchability;
import io.quarkus.deployment.dev.ClassScanResult;
import io.quarkus.deployment.dev.RuntimeUpdatesProcessor;
import io.quarkus.deployment.dev.testing.TestListener;
import io.quarkus.deployment.dev.testing.TestRunListener;
import io.quarkus.deployment.dev.testing.TestRunResults;
import io.quarkus.deployment.dev.testing.TestSupport;

/**
 * Runs the tests with the mutants in dev mode from the Dev UI, the dev console, and after continuous
 * testing passes.
 */
final class DevModeMutationRunner {

    private static final String ENABLED = "quarkus.mutation-testing.enabled";
    private static final String TIME_BUDGET = "quarkus.mutation-testing.time-budget";

    /**
     * One run at a time, and not in the common pool, which Quarkus needs while it starts the application
     * of the tests. The thread ends when it is idle, so that it does not keep the class loader of an
     * application that was reloaded since.
     */
    private static final ExecutorService RUNS = oneThreadThatEndsWhenIdle();

    private static final AtomicBoolean RUNNING_MUTATION_RUN = new AtomicBoolean();
    private static final AtomicReference<ContinuousTestingSettings> SETTINGS = new AtomicReference<>();

    record ContinuousTestingSettings(boolean enabled, Duration timeBudget, Set<String> switchableClasses) {
    }

    private DevModeMutationRunner() {
    }

    static CompletableFuture<LastRun> runAllAsync(TestSupport tests, Map<Mutant, Switchability> mutants,
            Map<Mutant, String> suppressed, Path report) {
        return CompletableFuture.supplyAsync(() -> {
            runTheTestsWithTheMutants(tests, null, null, null);
            return LastRun.read(mutants, suppressed, report);
        }, RUNS);
    }

    static CompletableFuture<LastRun> runOneMutantAsync(TestSupport tests, Map<Mutant, Switchability> mutants,
            Map<Mutant, String> suppressed, Path report, String mutant) {
        if (mutant == null || mutant.isBlank() || !isRunnable(mutants, suppressed, mutant)) {
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.supplyAsync(() -> {
            runTheTestsWithTheMutants(tests, mutant, null, null);
            return LastRun.read(mutants, suppressed, report);
        }, RUNS);
    }

    static void triggerAllInBackground(TestSupport tests) {
        RUNS.execute(() -> runTheTestsWithTheMutants(tests, null, null, null));
    }

    static TestListener continuousTestingListener(ContinuousTestingSettings settings) {
        SETTINGS.set(settings);
        return new ContinuousTestingListener();
    }

    private static void runTheTestsWithTheMutants(TestSupport tests, String onlyMutant, Set<String> onlyClasses,
            Duration timeBudget) {
        if (RuntimeUpdatesProcessor.INSTANCE != null) {
            RuntimeUpdatesProcessor.INSTANCE.checkForChangedClassesForTests();
        }
        Map<String, String> overrides = new LinkedHashMap<>();
        overrides.put(ENABLED, "true");
        overrides.put(MutantInvocations.ONLY_MUTANT_PROPERTY, onlyMutant);
        overrides.put(MutantInvocations.ONLY_CLASSES_PROPERTY,
                onlyClasses == null || onlyClasses.isEmpty() ? null : String.join(",", onlyClasses));
        if (timeBudget != null) {
            overrides.put(TIME_BUDGET, timeBudget.toString());
        }
        RUNNING_MUTATION_RUN.set(true);
        try (ScopedProperties ignored = ScopedProperties.override(overrides)) {
            tests.runAllTestsSynchronously();
        } finally {
            RUNNING_MUTATION_RUN.set(false);
        }
    }

    static Set<String> classesToMutate(TestRunResults results, ContinuousTestingSettings settings,
            boolean mutationRunInProgress, boolean mutationPropertyEnabled) {
        if (mutationRunInProgress || mutationPropertyEnabled || settings == null || !settings.enabled()) {
            return Set.of();
        }
        if (results == null || results.getFailedCount() > 0 || results.getCurrentFailedCount() > 0
                || results.getTrigger() == null) {
            return Set.of();
        }
        ClassScanResult trigger = results.getTrigger();
        Set<String> matched = new LinkedHashSet<>();
        for (String changed : trigger.getChangedClassNames()) {
            if (settings.switchableClasses().contains(changed)) {
                matched.add(changed);
            }
        }
        for (String added : trigger.getAddedClassNames()) {
            if (settings.switchableClasses().contains(added)) {
                matched.add(added);
            }
        }
        return matched;
    }

    private static boolean isRunnable(Map<Mutant, Switchability> mutants, Map<Mutant, String> suppressed, String name) {
        for (Map.Entry<Mutant, Switchability> entry : mutants.entrySet()) {
            if (entry.getValue() == Switchability.SWITCHABLE && !suppressed.containsKey(entry.getKey())
                    && name.equals(entry.getKey().name())) {
                return true;
            }
        }
        return false;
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

    private static final class ScopedProperties implements AutoCloseable {

        private final Map<String, String> previous;

        private ScopedProperties(Map<String, String> previous) {
            this.previous = previous;
        }

        static ScopedProperties override(Map<String, String> overrides) {
            Map<String, String> previous = new LinkedHashMap<>();
            for (Map.Entry<String, String> entry : overrides.entrySet()) {
                String key = entry.getKey();
                previous.put(key, System.getProperty(key));
                setOrClear(key, entry.getValue());
            }
            return new ScopedProperties(previous);
        }

        @Override
        public void close() {
            for (Map.Entry<String, String> entry : previous.entrySet()) {
                setOrClear(entry.getKey(), entry.getValue());
            }
        }

        private static void setOrClear(String key, String value) {
            if (value == null) {
                System.clearProperty(key);
            } else {
                System.setProperty(key, value);
            }
        }
    }

    private static final class ContinuousTestingListener implements TestListener {

        @Override
        public void testRunStarted(Consumer<TestRunListener> listenerConsumer) {
            boolean ownRun = RUNNING_MUTATION_RUN.get() || Boolean.parseBoolean(System.getProperty(ENABLED));
            listenerConsumer.accept(new TestRunListener() {
                @Override
                public void runComplete(TestRunResults results) {
                    ContinuousTestingSettings settings = SETTINGS.get();
                    Set<String> toMutate = classesToMutate(results, settings, ownRun,
                            Boolean.parseBoolean(System.getProperty(ENABLED)));
                    if (!toMutate.isEmpty()) {
                        TestSupport.instance().ifPresent(tests -> RUNS
                                .execute(() -> runTheTestsWithTheMutants(tests, null, toMutate, settings.timeBudget())));
                    }
                }
            });
        }
    }
}
