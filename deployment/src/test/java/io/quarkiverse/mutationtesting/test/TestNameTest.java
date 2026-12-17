package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.quarkiverse.mutationtesting.runtime.TestName;

class TestNameTest {

    private static final String TEMPLATE = "[engine:junit-jupiter]/[class-template:com.acme.OrderTest]";

    @Test
    void theSameTestHasTheSameNameInEveryRepetitionOfItsClass() {
        assertThat(TestName.of(TEMPLATE + "/[class-template-invocation:#1]/[method:cancel()]"))
                .isEqualTo(TestName.of(TEMPLATE + "/[class-template-invocation:#4]/[method:cancel()]"))
                .isEqualTo("com.acme.OrderTest#cancel()");
    }

    @Test
    void theRowsOfAParameterizedTestInANestedClassAreToldApart() {
        String refund = TEMPLATE + "/[class-template-invocation:#2]/[nested-class:Refunds]/[test-template:refund(int)]";

        assertThat(TestName.of(refund + "/[test-template-invocation:#1]"))
                .isEqualTo("com.acme.OrderTest$Refunds#refund(int)[#1]");
        assertThat(TestName.of(refund + "/[test-template-invocation:#2]"))
                .isEqualTo("com.acme.OrderTest$Refunds#refund(int)[#2]");
    }
}
