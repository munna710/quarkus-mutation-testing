package io.quarkiverse.mutationtesting.deployment;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;
import io.quarkiverse.mutationtesting.runtime.Switchability;

/**
 * The mutants of the application as dev mode shows them: each with what the last run of the tests found out
 * about it, when there was one.
 *
 * @param writtenAt when the report of the last run was written, or {@code null} when there is none
 */
public record LastRun(String writtenAt, List<MutantResult> mutants) {

    /**
     * @param name the name of the mutant, as {@link Mutant#name()} gives it
     * @param result the name of the {@link Status} of the mutant, or {@code null} when no run tried it yet
     * @param detail the test that killed the mutant, the tests or test classes that the result is about, or
     *        why the mutant cannot be switched
     */
    public record MutantResult(String name, String className, String methodName, String methodDescriptor, String annotation,
            int parameterIndex, String result, String detail) {
    }

    /**
     * @param mutants the mutants that the application has now
     * @param report the file that the last run wrote, which may not exist
     */
    static LastRun read(Map<Mutant, Switchability> mutants, Path report) {
        return read(mutants, Map.of(), report);
    }

    static LastRun read(Map<Mutant, Switchability> mutants, Map<Mutant, String> suppressed, Path report) {
        if (!Files.isRegularFile(report)) {
            return of(mutants, suppressed, List.of(), null);
        }
        try {
            return of(mutants, suppressed, MutationReport.read(report),
                    Files.getLastModifiedTime(report).toInstant().toString());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the mutation report " + report, e);
        }
    }

    /**
     * @param mutants the mutants that the application has now
     * @param report the entries of the report of the last run, which may be about an older state of the
     *        application
     */
    static LastRun of(Map<Mutant, Switchability> mutants, List<Entry> report, String writtenAt) {
        return of(mutants, Map.of(), report, writtenAt);
    }

    static LastRun of(Map<Mutant, Switchability> mutants, Map<Mutant, String> suppressed, List<Entry> report,
            String writtenAt) {
        Map<Mutant, Entry> known = new HashMap<>();
        for (Entry entry : report) {
            known.put(entry.mutant(), entry);
        }
        List<MutantResult> results = new ArrayList<>();
        for (Map.Entry<Mutant, Switchability> found : mutants.entrySet()) {
            Mutant mutant = found.getKey();
            Entry entry = known.get(mutant);
            String suppressedReason = suppressed.get(mutant);
            String result = null;
            String detail = "";
            if (suppressedReason != null) {
                result = Status.SUPPRESSED.name();
                detail = suppressedReason;
            } else if (found.getValue() != Switchability.SWITCHABLE) {
                result = Status.NOT_SWITCHED.name();
                detail = found.getValue().reason();
            } else if (entry != null && entry.status() != Status.NOT_SWITCHED && entry.status() != Status.SUPPRESSED) {
                result = entry.status().name();
                detail = entry.detail();
            }
            results.add(new MutantResult(mutant.name(), mutant.className(), mutant.methodName(), mutant.methodDescriptor(),
                    mutant.annotation(), mutant.parameterIndex(), result, detail));
        }
        return new LastRun(writtenAt, results);
    }
}
