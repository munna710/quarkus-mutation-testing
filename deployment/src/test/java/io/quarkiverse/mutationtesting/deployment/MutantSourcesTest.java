package io.quarkiverse.mutationtesting.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

import org.jboss.jandex.Index;
import org.junit.jupiter.api.Test;

import io.quarkiverse.mutationtesting.test.discovery.Constraints;
import io.quarkiverse.mutationtesting.test.discovery.OrderService;

class MutantSourcesTest {

    private static final String PACKAGE = "io.quarkiverse.mutationtesting.test.discovery.";

    @Test
    void everyMethodWithAMutantGetsItsSourceFileAndTheFirstLineOfItsBody() throws IOException {
        Index index = Index.of(OrderService.class, Constraints.class, Constraints.Declared.class);

        assertThat(MutantSources.lines(MutantDiscovery.mutants(index, MutantSelection.everything()).keySet(),
                MutantSourcesTest::classFile))
                .contains(
                        PACKAGE + "OrderService\tcancel\t(Ljava/lang/String;)V\tOrderService.java\t14",
                        PACKAGE + "OrderService\tsave\t(Ljava/lang/String;Ljava/lang/Object;)V\tOrderService.java\t18",
                        PACKAGE + "OrderService\tfind\t(Ljava/lang/String;)Ljava/lang/String;\tOrderService.java\t22",
                        PACKAGE + "Constraints$Declared\taccept\t(Ljava/lang/String;)V\tConstraints.java\t1")
                .doesNotHaveDuplicates();
    }

    @Test
    void aClassWhoseFileIsNotFoundIsNamedAfterItsTopLevelClass() throws IOException {
        Index index = Index.of(Constraints.Declared.class);

        assertThat(
                MutantSources.lines(MutantDiscovery.mutants(index, MutantSelection.everything()).keySet(), className -> null))
                .containsExactly(PACKAGE + "Constraints$Declared\taccept\t(Ljava/lang/String;)V\tConstraints.java\t1");
    }

    private static byte[] classFile(String className) {
        try (InputStream in = MutantSourcesTest.class.getClassLoader()
                .getResourceAsStream(className.replace('.', '/') + ".class")) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
