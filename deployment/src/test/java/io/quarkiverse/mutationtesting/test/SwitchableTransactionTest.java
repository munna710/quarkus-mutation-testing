package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicInteger;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Status;
import jakarta.transaction.TransactionManager;
import jakarta.transaction.TransactionSynchronizationRegistry;
import jakarta.transaction.Transactional;
import jakarta.transaction.TransactionalException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.Uni;

public class SwitchableTransactionTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Ledger.class, Archive.class));

    @Inject
    Ledger ledger;

    @Inject
    Archive archive;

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

    @Test
    public void activeMutantOfMandatoryLetsTheMethodRunWithoutATransaction() throws Exception {
        assertThatThrownBy(() -> ledger.transactionThatIsMandatory()).isInstanceOf(TransactionalException.class);

        switchOn("transactionThatIsMandatory");
        assertThat(ledger.transactionThatIsMandatory()).isNull();
        assertThat(transactionManager.getStatus()).isEqualTo(Status.STATUS_NO_TRANSACTION);
        assertThat(QuarkusTransaction.requiringNew()
                .call(() -> ledger.transactionThatIsMandatory().equals(registry.getTransactionKey()))).isTrue();
    }

    @Test
    public void activeMutantOfNeverLetsTheMethodRunInTheTransactionOfItsCaller() {
        assertThatThrownBy(() -> QuarkusTransaction.requiringNew().call(() -> ledger.transactionThatIsNotAllowed()))
                .isInstanceOf(TransactionalException.class);

        switchOn("transactionThatIsNotAllowed");
        assertThat(QuarkusTransaction.requiringNew()
                .call(() -> ledger.transactionThatIsNotAllowed().equals(registry.getTransactionKey()))).isTrue();
        assertThat(ledger.transactionThatIsNotAllowed()).isNull();
    }

    @Test
    public void activeMutantLeavesALaterResultToTheCallerAndOutOfTheTransaction() {
        assertThat(ledger.laterInsideTransaction().await().indefinitely()).isTrue();
        assertThat(ledger.subscriptions()).isEqualTo(1);

        switchOn("laterInsideTransaction");
        Uni<Boolean> later = ledger.laterInsideTransaction();
        assertThat(ledger.subscriptions()).isEqualTo(1);
        assertThat(later.await().indefinitely()).isFalse();
        assertThat(ledger.subscriptions()).isEqualTo(2);
    }

    @Test
    public void activeMutantRunsTheMethodInTheTransactionThatTheClassAsksFor() {
        assertThat(QuarkusTransaction.requiringNew().call(() -> archive.transactionOutsideAnyOther())).isNull();

        switchOn(Archive.class, "transactionOutsideAnyOther");
        assertThat(QuarkusTransaction.requiringNew()
                .call(() -> archive.transactionOutsideAnyOther().equals(registry.getTransactionKey()))).isTrue();
    }

    @Test
    public void activeMutantRollsBackAsTheClassSaysWhenTheMethodFails() throws Exception {
        assertThat(statusOfTheCallerAfterFailure(archive::failWithoutRollback)).isEqualTo(Status.STATUS_ACTIVE);

        switchOn(Archive.class, "failWithoutRollback");
        assertThat(statusOfTheCallerAfterFailure(archive::failWithoutRollback)).isEqualTo(Status.STATUS_MARKED_ROLLBACK);
    }

    private int statusOfTheCallerAfterFailure() throws Exception {
        return statusOfTheCallerAfterFailure(ledger::fail);
    }

    private int statusOfTheCallerAfterFailure(Runnable failing) throws Exception {
        transactionManager.begin();
        try {
            assertThatThrownBy(failing::run).isInstanceOf(IllegalStateException.class).hasMessage("failed");
            return registry.getTransactionStatus();
        } finally {
            transactionManager.rollback();
        }
    }

    private static void switchOn(String method) {
        switchOn(Ledger.class, method);
    }

    private static void switchOn(Class<?> bean, String method) {
        System.setProperty(ActiveMutant.PROPERTY, bean.getName() + "#" + method + ":" + Transactional.class.getName());
    }

    @ApplicationScoped
    public static class Ledger {

        private final AtomicInteger subscriptions = new AtomicInteger();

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

        @Transactional(Transactional.TxType.MANDATORY)
        public Object transactionThatIsMandatory() {
            return registry.getTransactionKey();
        }

        @Transactional(Transactional.TxType.NEVER)
        public Object transactionThatIsNotAllowed() {
            return registry.getTransactionKey();
        }

        @Transactional
        public Uni<Boolean> laterInsideTransaction() {
            return Uni.createFrom().item(() -> {
                subscriptions.incrementAndGet();
                return registry.getTransactionStatus() == Status.STATUS_ACTIVE;
            });
        }

        public int subscriptions() {
            return subscriptions.get();
        }

        @Transactional
        public void fail() {
            throw new IllegalStateException("failed");
        }
    }

    @ApplicationScoped
    @Transactional(Transactional.TxType.SUPPORTS)
    public static class Archive {

        @Inject
        TransactionSynchronizationRegistry registry;

        @Transactional(Transactional.TxType.NOT_SUPPORTED)
        public Object transactionOutsideAnyOther() {
            return registry.getTransactionKey();
        }

        @Transactional(dontRollbackOn = IllegalStateException.class)
        public void failWithoutRollback() {
            throw new IllegalStateException("failed");
        }
    }
}
