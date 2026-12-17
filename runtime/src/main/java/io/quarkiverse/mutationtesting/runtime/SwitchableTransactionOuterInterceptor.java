package io.quarkiverse.mutationtesting.runtime;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.transaction.TransactionManager;

/**
 * Runs right before the transactional interceptor. While the mutant that removes {@code @Transactional}
 * from the called method is active, it remembers the transaction of the caller and, once the
 * transactional interceptor is done, throws the exception of the method again. The transactional
 * interceptor never sees that exception, so it does not mark the transaction of the caller for rollback.
 */
@SwitchableTransactional
@Interceptor
@Priority(Interceptor.Priority.PLATFORM_BEFORE + 199)
public class SwitchableTransactionOuterInterceptor {

    @Inject
    TransactionManager transactionManager;

    @AroundInvoke
    public Object intercept(InvocationContext context) throws Exception {
        MutantCoverage.reached(context.getMethod().getDeclaringClass().getName(), context.getMethod().getName());
        if (!SwitchableTransaction.isRemovedFrom(context)) {
            return context.proceed();
        }
        context.getContextData().put(SwitchableTransaction.CALLER_TRANSACTION, transactionManager.getTransaction());
        Object result = context.proceed();
        Object failure = context.getContextData().remove(SwitchableTransaction.FAILURE);
        if (failure instanceof Exception exception) {
            throw exception;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return result;
    }
}
