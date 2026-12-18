package io.quarkiverse.mutationtesting.runtime;

import java.lang.reflect.Method;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.transaction.Transaction;
import jakarta.transaction.TransactionManager;
import jakarta.transaction.Transactional;

/**
 * Runs right before the transactional interceptor. While the mutant that removes {@code @Transactional}
 * from the called method is active, it remembers the transaction of the caller and, once the
 * transactional interceptor is done, returns the result of the method or throws its exception again. The
 * transactional interceptor never sees that exception, so it does not mark the transaction of the caller
 * for rollback.
 * <p>
 * {@code MANDATORY} and {@code NEVER} reject a call instead of changing the transaction. So that the
 * transactional interceptor lets the call through, as it would without the annotation, it finds a transaction
 * that is only there for it, or none, and the transaction of the caller is put back afterwards.
 */
@SwitchableTransactional
@Interceptor
@Priority(Interceptor.Priority.PLATFORM_BEFORE + 199)
public class SwitchableTransactionOuterInterceptor {

    @Inject
    TransactionManager transactionManager;

    @AroundInvoke
    public Object intercept(InvocationContext context) throws Exception {
        Method method = context.getMethod();
        MutantCoverage.reached(method.getDeclaringClass().getName(), method.getName(),
                ActiveMutant.parameterTypesOf(method));

        if (!SwitchableTransaction.isRemovedFrom(context)) {
            return context.proceed();
        }
        Transaction ofCaller = transactionManager.getTransaction();
        context.getContextData().put(SwitchableTransaction.CALLER_TRANSACTION, ofCaller);
        Transactional.TxType type = SwitchableTransaction.typeOf(context);
        boolean mandatoryWithoutOne = type == Transactional.TxType.MANDATORY && ofCaller == null;
        boolean neverWithOne = type == Transactional.TxType.NEVER && ofCaller != null;
        if (mandatoryWithoutOne) {
            transactionManager.begin();
        } else if (neverWithOne) {
            transactionManager.suspend();
        }
        try {
            context.proceed();
        } finally {
            if (mandatoryWithoutOne) {
                transactionManager.rollback();
            } else if (neverWithOne) {
                transactionManager.resume(ofCaller);
            }
        }
        Object failure = context.getContextData().remove(SwitchableTransaction.FAILURE);
        if (failure instanceof Exception exception) {
            throw exception;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return context.getContextData().remove(SwitchableTransaction.RESULT);
    }
}
