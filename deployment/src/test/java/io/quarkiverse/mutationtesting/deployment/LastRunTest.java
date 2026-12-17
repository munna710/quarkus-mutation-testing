package io.quarkiverse.mutationtesting.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkiverse.mutationtesting.deployment.LastRun.MutantResult;
import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;
import io.quarkiverse.mutationtesting.runtime.Switchability;

class LastRunTest {

    private static final String SERVICE = "com.acme.OrderService";

    private static final String TRANSACTIONAL = "jakarta.transaction.Transactional";

    private static final Mutant CANCEL = new Mutant(SERVICE, "cancel", "()V", TRANSACTIONAL, ActiveMutant.ON_METHOD);

    private static final Mutant SAVE = new Mutant(SERVICE, "save", "(Ljava/lang/String;)V",
            "jakarta.validation.constraints.NotBlank", 0);

    private static final Mutant FIND = new Mutant(SERVICE, "find", "()V", TRANSACTIONAL, ActiveMutant.ON_METHOD);

    private static final String ROLLS_BACK = "com.acme.OrderTest#cancelRollsBack()";

    @Test
    void beforeAnyRunEveryMutantThatCanBeSwitchedIsListedWithoutAResult() {
        LastRun lastRun = LastRun.of(mutants(), List.of(), null);

        assertThat(lastRun.writtenAt()).isNull();
        assertThat(lastRun.mutants()).containsExactly(
                new MutantResult(CANCEL.name(), SERVICE, "cancel", "()V", TRANSACTIONAL, ActiveMutant.ON_METHOD, null, ""),
                new MutantResult(SAVE.name(), SERVICE, "save", "(Ljava/lang/String;)V",
                        "jakarta.validation.constraints.NotBlank", 0, null, ""),
                new MutantResult(FIND.name(), SERVICE, "find", "()V", TRANSACTIONAL, ActiveMutant.ON_METHOD,
                        "NOT_SWITCHED", Switchability.OVERLOADED_METHOD.reason()));
    }

    @Test
    void theLastRunOnlySpeaksForTheMutantsThatItTriedAndThatTheApplicationStillHas() {
        Mutant removedSince = new Mutant(SERVICE, "archive", "()V", TRANSACTIONAL, ActiveMutant.ON_METHOD);
        List<Entry> report = List.of(
                new Entry(CANCEL, Status.KILLED, ROLLS_BACK),
                new Entry(removedSince, Status.SURVIVED, "com.acme.OrderTest"),
                new Entry(FIND, Status.NOT_SWITCHED, "OVERLOADED_METHOD"));

        LastRun lastRun = LastRun.of(mutants(), report, "2026-12-17T17:00:00Z");

        assertThat(lastRun.writtenAt()).isEqualTo("2026-12-17T17:00:00Z");
        assertThat(lastRun.mutants()).extracting(MutantResult::methodName, MutantResult::result, MutantResult::detail)
                .containsExactly(
                        tuple("cancel", "KILLED", ROLLS_BACK),
                        tuple("save", null, ""),
                        tuple("find", "NOT_SWITCHED",
                                Switchability.OVERLOADED_METHOD.reason()));
    }

    private static Map<Mutant, Switchability> mutants() {
        Map<Mutant, Switchability> mutants = new LinkedHashMap<>();
        mutants.put(CANCEL, Switchability.SWITCHABLE);
        mutants.put(SAVE, Switchability.SWITCHABLE);
        mutants.put(FIND, Switchability.OVERLOADED_METHOD);
        return mutants;
    }
}
