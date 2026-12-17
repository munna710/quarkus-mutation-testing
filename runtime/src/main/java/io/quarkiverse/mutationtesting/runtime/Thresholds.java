package io.quarkiverse.mutationtesting.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;

/**
 * What the result of a run has to be for the run of the tests not to fail:
 * {@code quarkus.mutation-testing.fail-under} and {@code quarkus.mutation-testing.fail-on-uncovered}.
 *
 * @param failUnder the least share of killed mutants, in percent, or {@link #NONE}
 * @param failOnUncovered whether a mutant that no test reaches fails the run
 */
public record Thresholds(int failUnder, boolean failOnUncovered) {

    public static final int NONE = -1;

    /**
     * Whether the result of a run has to be looked at when the tests are over.
     */
    public boolean areSet() {
        return failUnder != NONE || failOnUncovered;
    }

    /**
     * Why the result of the run fails it, if it does. The share of killed mutants is counted among the
     * mutants that the tests decided, the ones that were killed and the ones that survived.
     */
    public Optional<String> failure(List<Entry> entries) {
        int killed = 0;
        int survived = 0;
        int withoutCoverage = 0;
        for (Entry entry : entries) {
            switch (entry.status()) {
                case KILLED -> killed++;
                case SURVIVED -> survived++;
                case NO_COVERAGE -> withoutCoverage++;
                default -> {
                }
            }
        }
        int decided = killed + survived;
        List<String> reasons = new ArrayList<>();
        if (failUnder != NONE && killed * 100 < failUnder * decided) {
            reasons.add(killed + " of the " + decided + " mutants that the tests decided were killed ("
                    + killed * 100 / decided + "%), and quarkus.mutation-testing.fail-under is " + failUnder + ".");
        }
        if (failOnUncovered && withoutCoverage > 0) {
            reasons.add((reasons.isEmpty() ? "no" : "No") + " test reaches " + withoutCoverage
                    + " of the mutants, and quarkus.mutation-testing.fail-on-uncovered is set.");
        }
        return reasons.isEmpty() ? Optional.empty() : Optional.of("Mutation testing: " + String.join(" ", reasons));
    }
}
