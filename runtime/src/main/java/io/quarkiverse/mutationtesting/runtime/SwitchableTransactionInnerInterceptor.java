package io.quarkiverse.mutationtesting.runtime;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.transaction.Transaction;
import jakarta.transaction.TransactionManager;
import jakarta.transaction.Transactional;

/**
 * Runs right after the transactional interceptor. While the mutant that removes {@code @Transactional}
 * from the called method is active, the method runs in the transaction of its caller, or in none, as it
 * would without the annotation. When the class has {@code @Transactional} itself, that one applies to the
 * method from there. What the transactional interceptor set up is put back afterwards, so that it can end
 * its own transaction.
 * <p>
 * The result is kept from the transactional interceptor, like the exception. Given a {@code Uni} or a
 * {@code CompletionStage}, it would subscribe to it and keep its transaction until the result completes,
 * and without the annotation that result goes to the caller as the method returned it.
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
            Transactional ofTheClass = SwitchableTransaction.ofTheClass(context);
            context.getContextData().put(SwitchableTransaction.RESULT,
                    ofTheClass == null ? context.proceed() : TransactionOfTheClass.proceed(context, ofTheClass));
        } catch (Exception | Error failure) {
            context.getContextData().put(SwitchableTransaction.FAILURE, failure);
        } finally {
            if (changed) {
                associate(ofInterceptor);
            }
        }
        return null;
    }

    private void associate(Transaction transaction) throws Exception {
        transactionManager.suspend();
        if (transaction != null) {
            transactionManager.resume(transaction);
        }
    }
}
