package io.quarkiverse.mutationtesting.deployment;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import io.quarkiverse.mutationtesting.deployment.DevModeMutationRunner.ContinuousTestingSettings;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig;
import io.quarkiverse.mutationtesting.runtime.Switchability;
import io.quarkus.deployment.IsLocalDevelopment;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.deployment.annotations.Produce;
import io.quarkus.deployment.builditem.ApplicationArchivesBuildItem;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.console.ConsoleCommand;
import io.quarkus.deployment.console.ConsoleInstalledBuildItem;
import io.quarkus.deployment.console.ConsoleStateManager;
import io.quarkus.deployment.dev.testing.TestListenerBuildItem;
import io.quarkus.deployment.dev.testing.TestSupport;
import io.quarkus.deployment.pkg.builditem.OutputTargetBuildItem;
import io.quarkus.devui.spi.buildtime.BuildTimeActionBuildItem;
import io.quarkus.devui.spi.page.CardPageBuildItem;
import io.quarkus.devui.spi.page.Page;

@BuildSteps(onlyIf = IsLocalDevelopment.class)
class MutationTestingDevUIProcessor {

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
        Map<Mutant, String> suppressed = MutantSuppressions.find(archives.getRootArchive().getIndex(), mutants.keySet(),
                config);
        Path reportDirectory = MutationTestingProcessor.reportDirectory(config, outputTarget);
        Path report = reportDirectory.resolve("mutations.tsv");
        Path projectDirectory = outputTarget.getOutputDirectory().toAbsolutePath().getParent();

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
                        + " NO_COVERAGE, NOT_SWITCHED, SUPPRESSED, or no result when no run tried it.")
                .function(ignored -> LastRun.read(mutants, suppressed, report))
                .enableMcpFunctionByDefault()
                .build();
        action.actionBuilder()
                .methodName("getMutantDetails")
                .description("Returns the source location, removed annotation, last result, and reaching test classes"
                        + " with their source locations for one annotation mutant.")
                .parameter("mutant", "The name of the mutant, as getMutants returns it.")
                .function(params -> MutantDetails.find(mutants, suppressed, reportDirectory, projectDirectory,
                        className -> MutationTestingProcessor.classFile(archives.getRootArchive(), className),
                        params.get("mutant")))
                .enableMcpFunctionByDefault()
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
                    return DevModeMutationRunner.runAllAsync(tests.get(), mutants, suppressed, report);
                })
                .enableMcpFunctionByDefault()
                .build();
        action.actionBuilder()
                .methodName("runMutant")
                .description("Runs the tests of the application with one annotation mutant and updates its result in"
                        + " the report of the last run, leaving the results of the other mutants as they were. It does"
                        + " not need continuous testing to be started.")
                .parameter("mutant", "The name of the mutant to try, as getMutants returns it.")
                .function(params -> {
                    Optional<TestSupport> tests = TestSupport.instance();
                    if (tests.isEmpty()) {
                        return CompletableFuture.completedFuture(null);
                    }
                    return DevModeMutationRunner.runOneMutantAsync(tests.get(), mutants, suppressed, report,
                            params.get("mutant"));
                })
                .enableMcpFunctionByDefault()
                .build();
        actions.produce(action);
    }

    @BuildStep
    @Produce(ServiceStartBuildItem.class)
    void registerConsoleCommand(Optional<ConsoleInstalledBuildItem> console) {
        if (console.isPresent()) {
            ConsoleStateManager.INSTANCE.createContext("Mutation Testing").reset(consoleCommand());
        }
    }

    @BuildStep
    TestListenerBuildItem continuousTestingListener(MutationTestingBuildTimeConfig config,
            ApplicationArchivesBuildItem archives) {
        Map<Mutant, Switchability> mutants = MutantDiscovery.mutants(archives.getRootArchive().getIndex(),
                MutantSelection.of(config));
        Map<Mutant, String> suppressed = MutantSuppressions.find(archives.getRootArchive().getIndex(), mutants.keySet(),
                config);
        Set<String> switchableClasses = new LinkedHashSet<>();
        for (Map.Entry<Mutant, Switchability> entry : mutants.entrySet()) {
            if (entry.getValue() == Switchability.SWITCHABLE && !suppressed.containsKey(entry.getKey())) {
                switchableClasses.add(entry.getKey().className());
            }
        }
        return new TestListenerBuildItem(DevModeMutationRunner.continuousTestingListener(
                new ContinuousTestingSettings(config.continuousTesting().enabled(),
                        config.continuousTesting().timeBudget(), switchableClasses)));
    }

    static ConsoleCommand consoleCommand() {
        return new ConsoleCommand('m', "Run the mutants", null,
                () -> TestSupport.instance().ifPresent(DevModeMutationRunner::triggerAllInBackground));
    }
}
