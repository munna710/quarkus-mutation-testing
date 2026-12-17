package io.quarkiverse.mutationtesting.runtime;

import jakarta.interceptor.InvocationContext;

/**
 * What the two interceptors around the transactional interceptor share for one method call.
 */
final class SwitchableTransaction {

    static final String TRANSACTIONAL = "jakarta.transaction.Transactional";
    static final String CALLER_TRANSACTION = SwitchableTransaction.class.getName() + ".callerTransaction";
    static final String FAILURE = SwitchableTransaction.class.getName() + ".failure";

    private SwitchableTransaction() {
    }

    static boolean isRemovedFrom(InvocationContext context) {
        return TRANSACTIONAL.equals(ActiveMutant.annotationRemovedFrom(
                context.getMethod().getDeclaringClass().getName(), context.getMethod().getName(),
                ActiveMutant.ON_METHOD));
    }
}
