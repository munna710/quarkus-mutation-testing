package io.quarkiverse.mutationtesting.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Reads the reports that Surefire left behind when the tests of this module ran with
 * {@code quarkus.mutation-testing.fail-on-uncovered} and without trying a mutant. One method of the sample
 * application is reached by no test, so that run of the tests has to fail, which is why Surefire is told to
 * go on after it. It only runs in the Surefire execution that names those reports.
 */
@EnabledIfSystemProperty(named = MutationRunThresholdCheck.REPORTS_PROPERTY, matches = ".+")
class MutationRunThresholdCheck {

    static final String REPORTS_PROPERTY = "mutation.threshold-run-reports";

    @Test
    void theOnlyFailureOfTheRunIsTheMutantThatNoTestReaches() throws Exception {
        List<String> failures = new ArrayList<>();
        try (Stream<Path> reports = Files.list(Path.of(System.getProperty(REPORTS_PROPERTY)))) {
            for (Path report : reports.filter(file -> file.getFileName().toString().endsWith(".xml")).toList()) {
                Element suite = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(report.toFile())
                        .getDocumentElement();
                for (String kind : List.of("failure", "error")) {
                    NodeList found = suite.getElementsByTagName(kind);
                    for (int i = 0; i < found.getLength(); i++) {
                        failures.add(((Element) found.item(i)).getAttribute("message"));
                    }
                }
            }
        }

        assertThat(failures).containsExactly("Mutation testing: no test reaches 1 of the mutants, and"
                + " quarkus.mutation-testing.fail-on-uncovered is set.");
    }
}
