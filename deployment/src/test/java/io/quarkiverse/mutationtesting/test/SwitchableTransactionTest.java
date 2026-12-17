package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Status;
import jakarta.transaction.TransactionManager;
import jakarta.transaction.TransactionSynchronizationRegistry;
import jakarta.transaction.Transactional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.QuarkusExtensionTest;

public class SwitchableTransactionTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClass(Ledger.class));

    @Inject
    Ledger ledger;

    @Inject
    TransactionSynchronizationRegistry registry;

    @Inject
    TransactionManager transactionManager;

    @AfterEach
    public void switchOff() {
        System.clearProperty(ActiveMutant.PROPERTY);
    }

    @Test
    public void activeMutantRunsItsMethodWithoutATransactionOnlyWhileItIsActive() {
        assertThat(ledger.insideTransaction()).isTrue();

        switchOn("insideTransaction");
        assertThat(ledger.insideTransaction()).isFalse();
        assertThat(ledger.alsoInsideTransaction()).isTrue();

        System.clearProperty(ActiveMutant.PROPERTY);
        assertThat(ledger.insideTransaction()).isTrue();
    }

    @Test
    public void activeMutantLeavesTheMethodInTheTransactionOfItsCaller() {
        switchOn("insideTransaction");

        assertThat(QuarkusTransaction.requiringNew().call(() -> ledger.insideTransaction())).isTrue();
    }

    @Test
    public void activeMutantOfRequiresNewRunsTheMethodInTheTransactionOfItsCaller() {
        assertThat(QuarkusTransaction.requiringNew()
                .call(() -> ledger.transactionInNewOne().equals(registry.getTransactionKey()))).isFalse();

        switchOn("transactionInNewOne");
        assertThat(QuarkusTransaction.requiringNew()
                .call(() -> ledger.transactionInNewOne().equals(registry.getTransactionKey()))).isTrue();
    }

    @Test
    public void activeMutantDoesNotRollBackTheTransactionOfTheCallerWhenTheMethodFails() throws Exception {
        assertThat(statusOfTheCallerAfterFailure()).isEqualTo(Status.STATUS_MARKED_ROLLBACK);

        switchOn("fail");
        assertThat(statusOfTheCallerAfterFailure()).isEqualTo(Status.STATUS_ACTIVE);
    }

    private int statusOfTheCallerAfterFailure() throws Exception {
        transactionManager.begin();
        try {
            assertThatThrownBy(() -> ledger.fail()).isInstanceOf(IllegalStateException.class).hasMessage("failed");
            return registry.getTransactionStatus();
        } finally {
            transactionManager.rollback();
        }
    }

    private static void switchOn(String method) {
        System.setProperty(ActiveMutant.PROPERTY, Ledger.class.getName() + "#" + method + ":" + Transactional.class.getName());
    }

    @ApplicationScoped
    public static class Ledger {

        @Inject
        TransactionSynchronizationRegistry registry;

        @Transactional
        public boolean insideTransaction() {
            return registry.getTransactionStatus() == Status.STATUS_ACTIVE;
        }

        @Transactional
        public boolean alsoInsideTransaction() {
            return registry.getTransactionStatus() == Status.STATUS_ACTIVE;
        }

        @Transactional(Transactional.TxType.REQUIRES_NEW)
        public Object transactionInNewOne() {
            return registry.getTransactionKey();
        }

        @Transactional
        public void fail() {
            throw new IllegalStateException("failed");
        }
    }
}
