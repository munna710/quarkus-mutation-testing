package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Status;
import jakarta.transaction.TransactionSynchronizationRegistry;
import jakarta.transaction.Transactional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkus.test.QuarkusExtensionTest;

public class SwitchableOverloadTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClass(Ledger.class));

    @Inject
    Ledger ledger;

    @AfterEach
    public void switchOff() {
        System.clearProperty(ActiveMutant.PROPERTY);
    }

    @Test
    public void mutantOfOneOverloadLeavesTheOthersInTheirTransaction() {
        assertThat(allOverloadsInsideTransaction()).containsExactly(true, true, true);

        switchOn("insideTransaction(java.lang.String)");
        assertThat(allOverloadsInsideTransaction()).containsExactly(false, true, true);
    }

    @Test
    public void mutantOfAnotherOverloadSwitchesOnlyThatOne() {
        switchOn("insideTransaction(java.lang.String,int)");
        assertThat(allOverloadsInsideTransaction()).containsExactly(true, false, true);
    }

    @Test
    public void mutantOfAnOverloadWithAnArrayParameterSwitchesOnlyThatOne() {
        switchOn("insideTransaction([Ljava.lang.String;)");
        assertThat(allOverloadsInsideTransaction()).containsExactly(true, true, false);
    }

    @Test
    public void mutantWithoutParameterTypesSwitchesEveryOverload() {
        switchOn("insideTransaction");
        assertThat(allOverloadsInsideTransaction()).containsExactly(false, false, false);
    }

    @Test
    public void mutantWithParameterTypesOfNoOverloadSwitchesNothing() {
        switchOn("insideTransaction(java.lang.Long)");
        assertThat(allOverloadsInsideTransaction()).containsExactly(true, true, true);
    }

    private Boolean[] allOverloadsInsideTransaction() {
        return new Boolean[] {
                ledger.insideTransaction("a"),
                ledger.insideTransaction("a", 1),
                ledger.insideTransaction(new String[] { "a" }) };
    }

    private static void switchOn(String method) {
        System.setProperty(ActiveMutant.PROPERTY, Ledger.class.getName() + "#" + method + ":" + Transactional.class.getName());
    }

    @ApplicationScoped
    public static class Ledger {

        @Inject
        TransactionSynchronizationRegistry registry;

        @Transactional
        public boolean insideTransaction(String account) {
            return active();
        }

        @Transactional
        public boolean insideTransaction(String account, int amount) {
            return active();
        }

        @Transactional
        public boolean insideTransaction(String[] accounts) {
            return active();
        }

        private boolean active() {
            return registry.getTransactionStatus() == Status.STATUS_ACTIVE;
        }
    }
}