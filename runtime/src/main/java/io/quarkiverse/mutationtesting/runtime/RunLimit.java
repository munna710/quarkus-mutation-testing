package io.quarkiverse.mutationtesting.runtime;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * How far a run of the tests may go with the mutants: {@code quarkus.mutation-testing.max-mutants} and
 * {@code quarkus.mutation-testing.time-budget}.
 *
 * @param maxMutants the most mutants that the run tries, or {@link #NONE}
 * @param timeBudgetMillis the time after which the run tries no further mutant, or {@link #NONE}
 */
public record RunLimit(int maxMutants, long timeBudgetMillis) {

    public static final int NONE = -1;

    /**
     * The mutants that a test class may try, of the ones that its tests reach. A mutant that an earlier test
     * class tried is tried again, because the tests of this class may be the ones that kill it, and counts
     * once.
     *
     * @param tried the mutants that the test classes before this one tried
     */
    public List<Mutant> within(Collection<Mutant> reached, Set<Mutant> tried) {
        if (maxMutants == NONE) {
            return List.copyOf(reached);
        }
        List<Mutant> allowed = new ArrayList<>();
        int counted = tried.size();
        for (Mutant mutant : reached) {
            if (tried.contains(mutant)) {
                allowed.add(mutant);
            } else if (counted < maxMutants) {
                counted++;
                allowed.add(mutant);
            }
        }
        return allowed;
    }

    /**
     * @param elapsedMillis the time since the first test class of the run started
     */
    public boolean isOver(long elapsedMillis) {
        return timeBudgetMillis != NONE && elapsedMillis >= timeBudgetMillis;
    }
}
