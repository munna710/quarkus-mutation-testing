package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.RunLimit;

class RunLimitTest {

    private static final Mutant CANCEL = new Mutant("com.acme.OrderService", "cancel", "()V",
            "jakarta.transaction.Transactional", ActiveMutant.ON_METHOD);

    private static final Mutant REFUND = new Mutant("com.acme.OrderService", "refund", "(Ljava/lang/String;)V",
            "jakarta.validation.constraints.NotBlank", 0);

    private static final Mutant FIND = new Mutant("com.acme.OrderService", "find", "()V",
            "jakarta.annotation.security.RolesAllowed", ActiveMutant.ON_METHOD);

    @Test
    void onlyTheFirstMutantsThatAreReachedAreTriedUpToTheLimit() {
        RunLimit limit = new RunLimit(2, RunLimit.NONE);

        assertThat(limit.within(List.of(CANCEL, REFUND, FIND), Set.of())).containsExactly(CANCEL, REFUND);
    }

    @Test
    void aMutantThatAnEarlierTestClassTriedIsTriedAgainAndCountsOnce() {
        RunLimit limit = new RunLimit(2, RunLimit.NONE);

        assertThat(limit.within(List.of(CANCEL, REFUND, FIND), Set.of(FIND))).containsExactly(CANCEL, FIND);
    }

    @Test
    void aLimitOfZeroTriesNoMutant() {
        RunLimit limit = new RunLimit(0, RunLimit.NONE);

        assertThat(limit.within(List.of(CANCEL, REFUND), Set.of())).isEmpty();
    }

    @Test
    void withoutALimitEveryMutantThatIsReachedIsTried() {
        RunLimit limit = new RunLimit(RunLimit.NONE, RunLimit.NONE);

        assertThat(limit.within(List.of(CANCEL, REFUND, FIND), Set.of(CANCEL))).containsExactly(CANCEL, REFUND, FIND);
    }

    @Test
    void theRunIsOverOnlyWhenATimeBudgetIsSetAndSpent() {
        assertThat(new RunLimit(RunLimit.NONE, 60_000).isOver(59_999)).isFalse();
        assertThat(new RunLimit(RunLimit.NONE, 60_000).isOver(60_000)).isTrue();
        assertThat(new RunLimit(RunLimit.NONE, RunLimit.NONE).isOver(Long.MAX_VALUE)).isFalse();
    }
}
