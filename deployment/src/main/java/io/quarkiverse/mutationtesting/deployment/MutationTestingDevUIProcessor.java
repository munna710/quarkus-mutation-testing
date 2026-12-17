package io.quarkiverse.mutationtesting.deployment;

import java.nio.file.Path;
import java.util.Map;

import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig;
import io.quarkiverse.mutationtesting.runtime.Switchability;
import io.quarkus.deployment.IsLocalDevelopment;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.deployment.builditem.ApplicationArchivesBuildItem;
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
        actions.produce(action);
    }
}
