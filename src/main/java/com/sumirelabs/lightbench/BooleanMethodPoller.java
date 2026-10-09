package com.sumirelabs.lightbench;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Binds an optional engine's boolean getter once, without a varargs array per poll. */
final class BooleanMethodPoller {
    private final MethodHandle target;

    BooleanMethodPoller(Object receiver, Method method) {
        if (method.getReturnType() != boolean.class || method.getParameterCount() != 0) {
            throw new IllegalArgumentException("Expected a zero-argument primitive boolean getter");
        }
        try {
            this.target = MethodHandles.lookup().unreflect(method).bindTo(receiver);
        } catch (IllegalAccessException e) {
            throw new IllegalArgumentException("Cannot bind engine completion getter", e);
        }
    }

    boolean read() throws InvocationTargetException {
        try {
            return (boolean) this.target.invokeExact();
        } catch (Throwable failure) {
            // Preserve Method.invoke's failure contract used by the adapters.
            throw new InvocationTargetException(failure);
        }
    }
}
