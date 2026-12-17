package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;
import io.quarkiverse.mutationtesting.runtime.PitXmlReport;

class PitXmlReportTest {

    private static final String SERVICE = "com.acme.OrderService";

    private static final String ROLLS_BACK = "com.acme.OrderTest#cancelRollsBack()";

    private static final String REFUNDS = "com.acme.OrderTest#refunds(int, java.lang.String)";

    @Test
    void everyMutantThatCanBeSwitchedIsWrittenAsPitWritesIt() {
        List<Entry> entries = List.of(
                new Entry(new Mutant(SERVICE, "cancel", "()V", "jakarta.transaction.Transactional",
                        ActiveMutant.ON_METHOD), Status.KILLED, ROLLS_BACK),
                new Entry(new Mutant(SERVICE, "refund", "(Ljava/lang/String;)V",
                        "jakarta.validation.constraints.NotBlank", 0), Status.SURVIVED, "com.acme.OrderTest"),
                new Entry(new Mutant(SERVICE, "refund", "(Ljava/lang/String;)V",
                        "jakarta.validation.constraints.Size", 0), Status.UNDECIDED, REFUNDS),
                new Entry(new Mutant(SERVICE, "find", "()V", "jakarta.annotation.security.RolesAllowed",
                        ActiveMutant.ON_METHOD), Status.NO_COVERAGE, ""),
                new Entry(new Mutant(SERVICE, "list", "()V", "io.quarkus.security.Authenticated",
                        ActiveMutant.ON_METHOD), Status.NOT_SWITCHED, "OVERLOADED_METHOD"),
                new Entry(new Mutant(SERVICE, "ping", "()V", "jakarta.transaction.Transactional",
                        ActiveMutant.ON_METHOD), Status.SUPPRESSED, "read-only"));
        List<String> sources = List.of(
                SERVICE + "\tcancel\t()V\tOrderService.java\t21",
                SERVICE + "\trefund\t(Ljava/lang/String;)V\tOrderService.java\t30",
                SERVICE + "\tfind\t()V\tOrderService.java\t35",
                SERVICE + "\tlist\t()V\tOrderService.java\t40");
        List<String> coverage = List.of(
                "com.acme.OrderTest\t" + SERVICE + "#cancel\t" + ROLLS_BACK,
                "com.acme.OrderTest\t" + SERVICE + "#cancel\tcom.acme.OrderTest#cancels()",
                "com.acme.OrderTest\t" + SERVICE + "#refund\t" + REFUNDS);

        assertThat(PitXmlReport.lines(entries, sources, coverage)).containsExactly(
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>",
                "<mutations>",
                "<mutation detected='true' status='KILLED' numberOfTestsRun='2'><sourceFile>OrderService.java</sourceFile>"
                        + "<mutatedClass>com.acme.OrderService</mutatedClass><mutatedMethod>cancel</mutatedMethod>"
                        + "<methodDescription>()V</methodDescription><lineNumber>21</lineNumber>"
                        + "<mutator>RemoveTransactionAnnotation</mutator><indexes><index>0</index></indexes>"
                        + "<blocks><block>0</block></blocks><killingTest>" + ROLLS_BACK + "</killingTest>"
                        + "<description>removed @Transactional from the method</description></mutation>",
                "<mutation detected='false' status='SURVIVED' numberOfTestsRun='1'><sourceFile>OrderService.java</sourceFile>"
                        + "<mutatedClass>com.acme.OrderService</mutatedClass><mutatedMethod>refund</mutatedMethod>"
                        + "<methodDescription>(Ljava/lang/String;)V</methodDescription><lineNumber>30</lineNumber>"
                        + "<mutator>RemoveValidationAnnotation</mutator><indexes><index>0</index></indexes>"
                        + "<blocks><block>0</block></blocks><killingTest/>"
                        + "<description>removed @NotBlank from parameter 0</description></mutation>",
                "<mutation detected='false' status='NOT_STARTED' numberOfTestsRun='1'><sourceFile>OrderService.java</sourceFile>"
                        + "<mutatedClass>com.acme.OrderService</mutatedClass><mutatedMethod>refund</mutatedMethod>"
                        + "<methodDescription>(Ljava/lang/String;)V</methodDescription><lineNumber>30</lineNumber>"
                        + "<mutator>RemoveValidationAnnotation</mutator><indexes><index>1</index></indexes>"
                        + "<blocks><block>0</block></blocks><killingTest/>"
                        + "<description>removed @Size from parameter 0</description></mutation>",
                "<mutation detected='false' status='NO_COVERAGE' numberOfTestsRun='0'><sourceFile>OrderService.java</sourceFile>"
                        + "<mutatedClass>com.acme.OrderService</mutatedClass><mutatedMethod>find</mutatedMethod>"
                        + "<methodDescription>()V</methodDescription><lineNumber>35</lineNumber>"
                        + "<mutator>RemoveSecurityAnnotation</mutator><indexes><index>0</index></indexes>"
                        + "<blocks><block>0</block></blocks><killingTest/>"
                        + "<description>removed @RolesAllowed from the method</description></mutation>",
                "</mutations>");
    }

    @Test
    void aMutantThatTheLimitOfTheRunLeftOutIsNotStartedAndRanNoTest() {
        List<Entry> entries = List.of(new Entry(new Mutant(SERVICE, "cancel", "()V",
                "jakarta.transaction.Transactional", ActiveMutant.ON_METHOD), Status.NOT_RUN, "com.acme.OrderTest"));
        List<String> coverage = List.of("com.acme.OrderTest\t" + SERVICE + "#cancel\t" + ROLLS_BACK);

        assertThat(PitXmlReport.lines(entries, List.of(), coverage).get(2))
                .startsWith("<mutation detected='false' status='NOT_STARTED' numberOfTestsRun='0'>");
    }

    @Test
    void theTestsOfAClassThatIsNotRepeatedDoNotCountAsRunForAMutant() {
        List<Entry> entries = List.of(new Entry(new Mutant(SERVICE, "cancel", "()V",
                "jakarta.transaction.Transactional", ActiveMutant.ON_METHOD), Status.KILLED, ROLLS_BACK));
        List<String> coverage = List.of(
                "com.acme.OrderTest\t" + SERVICE + "#cancel\t" + ROLLS_BACK,
                "com.acme.SlowOrderTest\t" + SERVICE + "#cancel");

        assertThat(PitXmlReport.lines(entries, List.of(), coverage).get(2))
                .startsWith("<mutation detected='true' status='KILLED' numberOfTestsRun='1'>");
    }

    @Test
    void whatIsNotPlainTextInXmlIsEscaped() {
        List<Entry> entries = List.of(new Entry(new Mutant("com.acme.Order", "<init>", "(Ljava/lang/String;)V",
                "jakarta.validation.constraints.NotBlank", 0), Status.KILLED, "com.acme.OrderTest#rejects('a' & <b>)"));

        assertThat(PitXmlReport.lines(entries, List.of(), List.of()).get(2))
                .contains("<sourceFile>Order.java</sourceFile>", "<lineNumber>1</lineNumber>",
                        "<mutatedMethod>&lt;init&gt;</mutatedMethod>",
                        "<killingTest>com.acme.OrderTest#rejects(&apos;a&apos; &amp; &lt;b&gt;)</killingTest>");
    }
}
