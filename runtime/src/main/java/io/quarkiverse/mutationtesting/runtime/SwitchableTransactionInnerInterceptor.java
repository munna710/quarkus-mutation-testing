package io.quarkiverse.mutationtesting.runtime;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.transaction.Transaction;
import jakarta.transaction.TransactionManager;

/**
 * Runs right after the transactional interceptor. While the mutant that removes {@code @Transactional}
 * from the called method is active, the method runs in the transaction of its caller, or in none, as it
 * would without the annotation. What the transactional interceptor set up is put back afterwards, so
 * that it can end its own transaction.
 * <p>
 * This is only right for a method that returns its result directly. A transaction that Quarkus ends
 * when a {@code Uni} or a {@code CompletionStage} completes is not handled.
 */
@SwitchableTransactional
@Interceptor
@Priority(Interceptor.Priority.PLATFORM_BEFORE + 201)
public class SwitchableTransactionInnerInterceptor {

    @Inject
    TransactionManager transactionManager;

    @AroundInvoke
    public Object intercept(InvocationContext context) throws Exception {
        if (!SwitchableTransaction.isRemovedFrom(context)) {
            return context.proceed();
        }
        Transaction ofCaller = (Transaction) context.getContextData().get(SwitchableTransaction.CALLER_TRANSACTION);
        Transaction ofInterceptor = transactionManager.getTransaction();
        boolean changed = ofInterceptor != ofCaller;
        if (changed) {
            associate(ofCaller);
        }
        try {
            return context.proceed();
        } catch (Exception | Error failure) {
            context.getContextData().put(SwitchableTransaction.FAILURE, failure);
            return null;
        } finally {
            if (changed) {
                associate(ofInterceptor);
            }
        }
    }

    private void associate(Transaction transaction) throws Exception {
        transactionManager.suspend();
        if (transaction != null) {
            transactionManager.resume(transaction);
        }
    }
}
