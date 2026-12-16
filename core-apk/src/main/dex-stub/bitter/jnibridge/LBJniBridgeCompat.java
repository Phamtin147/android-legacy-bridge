package bitter.jnibridge;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

/**
 * Runtime compatibility bridge injected into legacy Unity APKs (Unity 4.x/5.x/2017-2019)
 * by Android Legacy Bridge.
 *
 * Fixes Android 17 (API 37) crash:
 *   java.lang.NoSuchMethodError: public default void
 *   android.content.ServiceConnection.onServiceConnected(ComponentName, IBinder, IBinderSession)
 * and any future Android Java-8 interface default methods intercepted by Unity's AndroidJavaProxy.
 */
public final class LBJniBridgeCompat {
    private LBJniBridgeCompat() {}

    public static Object invokeDefault(
            Object proxy,
            Method method,
            Object[] args,
            NoSuchMethodError origError
    ) throws Throwable {
        if (method == null || !isDefaultMethod(method)) {
            throw origError;
        }
        Object[] safeArgs = (args != null) ? args : new Object[0];
        Class<?> declaringClass = method.getDeclaringClass();

        // Strategy 1: Android 13+ (API 33+) official public SDK MethodHandles.privateLookupIn
        MethodHandle bound = tryBindViaPrivateLookup(declaringClass, method, proxy);
        // Strategy 2: Android 8..12 (API 26..32) reflective MethodHandles.Lookup(Class, int)
        if (bound == null) {
            bound = tryBindViaReflectiveLookup(declaringClass, method, proxy);
        }
        if (bound != null) {
            try {
                return bound.invokeWithArguments(safeArgs);
            } catch (IllegalAccessError | IllegalAccessException ignoredLate) {
                // Hidden-API enforcement blocked direct execution of the default method;
                // fall through to prefix-overload delegation below.
            }
        }

        // Strategy 3: Fallback if hiddenapi=BLOCKED blocks unreflectSpecial on Android 17+
        // or on API < 26 where MethodHandles does not exist:
        // Delegate overloaded default method (e.g. onServiceConnected(ComponentName, IBinder, IBinderSession))
        // to the longest matching prefix overload on the same interface
        // (e.g. onServiceConnected(ComponentName, IBinder)).
        Method prefixTarget = findPrefixOverload(declaringClass, method);
        if (prefixTarget != null) {
            int n = prefixTarget.getParameterTypes().length;
            Object[] trimmed = (n == 0) ? new Object[0] : Arrays.copyOf(safeArgs, n);
            try {
                return prefixTarget.invoke(proxy, trimmed);
            } catch (InvocationTargetException ite) {
                Throwable cause = ite.getTargetException();
                throw (cause != null) ? cause : ite;
            }
        }

        // Strategy 4: Safe no-op for void default callbacks (e.g. onBindingDied / onNullBinding)
        if (method.getReturnType() == Void.TYPE) {
            return null;
        }

        throw origError;
    }

    private static boolean isDefaultMethod(Method method) {
        try {
            return method.isDefault();
        } catch (Throwable ignored) {
            int mods = method.getModifiers();
            return (mods & (Modifier.ABSTRACT | Modifier.PUBLIC | Modifier.STATIC)) == Modifier.PUBLIC
                    && method.getDeclaringClass().isInterface();
        }
    }

    private static MethodHandle tryBindViaPrivateLookup(Class<?> declaringClass, Method method, Object proxy) {
        try {
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(declaringClass, MethodHandles.lookup());
            return lookup.unreflectSpecial(method, declaringClass).bindTo(proxy);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static MethodHandle tryBindViaReflectiveLookup(Class<?> declaringClass, Method method, Object proxy) {
        try {
            Constructor<MethodHandles.Lookup> ctor =
                    MethodHandles.Lookup.class.getDeclaredConstructor(Class.class, int.class);
            ctor.setAccessible(true);
            MethodHandles.Lookup lookup = ctor.newInstance(declaringClass, 15);
            return lookup.in(declaringClass).unreflectSpecial(method, declaringClass).bindTo(proxy);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Method findPrefixOverload(Class<?> declaringClass, Method method) {
        Class<?>[] origParams = method.getParameterTypes();
        if (origParams.length == 0) {
            return null;
        }
        String name = method.getName();
        Class<?> returnType = method.getReturnType();
        Method best = null;
        int bestLen = -1;
        for (Method candidate : declaringClass.getMethods()) {
            if (candidate.equals(method)) continue;
            if (!name.equals(candidate.getName())) continue;
            if (candidate.getReturnType() != returnType) continue;
            Class<?>[] candParams = candidate.getParameterTypes();
            if (candParams.length >= origParams.length) continue;
            boolean matches = true;
            for (int i = 0; i < candParams.length; i++) {
                if (candParams[i] != origParams[i]) {
                    matches = false;
                    break;
                }
            }
            if (matches && candParams.length > bestLen) {
                best = candidate;
                bestLen = candParams.length;
            }
        }
        return best;
    }
}
