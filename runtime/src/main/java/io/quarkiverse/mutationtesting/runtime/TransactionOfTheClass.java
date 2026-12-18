package io.quarkiverse.mutationtesting.runtime;

import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.enterprise.context.spi.CreationalContext;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.enterprise.inject.spi.InterceptionType;
import jakarta.enterprise.inject.spi.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.transaction.Transactional;

import io.quarkus.arc.Arc;
import io.quarkus.arc.ArcInvocationContext;

/**
 * A method call on its way through the interceptors that are bound to the {@code @Transactional} of the class,
 * which is the annotation that applies to a method once its own is gone.
 * <p>
 * Those interceptors read the annotation from the interceptor bindings of the call, so they find the one of
 * the class there in place of the one of the method.
 */
final class TransactionOfTheClass implements InvocationContext {

    private final InvocationContext call;
    private final List<Interceptor<?>> interceptors;
    private final int next;
    private final Set<Annotation> bindings;
    private final Map<String, Object> contextData;

    private TransactionOfTheClass(InvocationContext call, List<Interceptor<?>> interceptors, int next,
            Set<Annotation> bindings, Map<String, Object> contextData) {
        this.call = call;
        this.interceptors = interceptors;
        this.next = next;
        this.bindings = bindings;
        this.contextData = contextData;
    }

    /**
     * Lets the call go on as it would with only the annotation of the class.
     */
    static Object proceed(InvocationContext call, Transactional ofTheClass) throws Exception {
        Set<Annotation> bindings = new HashSet<>();
        Object ofTheCall = call.getContextData().get(ArcInvocationContext.KEY_INTERCEPTOR_BINDINGS);
        if (ofTheCall instanceof Set<?> all) {
            for (Object binding : all) {
                if (binding instanceof Annotation annotation && annotation.annotationType() != Transactional.class) {
                    bindings.add(annotation);
                }
            }
        }
        bindings.add(ofTheClass);
        Map<String, Object> contextData = new HashMap<>(call.getContextData());
        contextData.put(ArcInvocationContext.KEY_INTERCEPTOR_BINDINGS, bindings);
        List<Interceptor<?>> interceptors = Arc.container().beanManager()
                .resolveInterceptors(InterceptionType.AROUND_INVOKE, ofTheClass);
        return new TransactionOfTheClass(call, interceptors, 0, bindings, contextData).proceed();
    }

    @Override
    public Object proceed() throws Exception {
        if (next == interceptors.size()) {
            return call.proceed();
        }
        return intercept(interceptors.get(next),
                new TransactionOfTheClass(call, interceptors, next + 1, bindings, contextData));
    }

    private static <T> Object intercept(Interceptor<T> interceptor, InvocationContext context) throws Exception {
        BeanManager beanManager = Arc.container().beanManager();
        CreationalContext<T> creationalContext = beanManager.createCreationalContext(interceptor);
        return interceptor.intercept(InterceptionType.AROUND_INVOKE, interceptor.create(creationalContext), context);
    }

    @Override
    public Set<Annotation> getInterceptorBindings() {
        return bindings;
    }

    @Override
    public Map<String, Object> getContextData() {
        return contextData;
    }

    @Override
    public Object getTarget() {
        return call.getTarget();
    }

    @Override
    public Object getTimer() {
        return call.getTimer();
    }

    @Override
    public Method getMethod() {
        return call.getMethod();
    }

    @Override
    public Constructor<?> getConstructor() {
        return call.getConstructor();
    }

    @Override
    public Object[] getParameters() {
        return call.getParameters();
    }

    @Override
    public void setParameters(Object[] params) {
        call.setParameters(params);
    }
}
