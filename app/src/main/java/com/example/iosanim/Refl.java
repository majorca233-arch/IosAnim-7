package com.example.iosanim;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Минимальная замена XposedHelpers: в современном API её нет. */
final class Refl {
    private Refl() { }

    static Class<?> cls(ClassLoader cl, String name) {
        try { return Class.forName(name, false, cl); } catch (Throwable t) { return null; }
    }

    static Field field(Class<?> c, String name) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try { Field f = k.getDeclaredField(name); f.setAccessible(true); return f; }
            catch (NoSuchFieldException ignored) { } catch (Throwable t) { return null; }
        }
        return null;
    }

    static Method method0(Class<?> c, String name) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                for (Method m : k.getDeclaredMethods()) {
                    if (m.getName().equals(name) && m.getParameterTypes().length == 0) { m.setAccessible(true); return m; }
                }
            } catch (Throwable t) { return null; }
        }
        return null;
    }

    static Object call(Object o, String name) {
        if (o == null) return null;
        try { Method m = method0(o.getClass(), name); return m == null ? null : m.invoke(o); }
        catch (Throwable t) { return null; }
    }

    static Object get(Object o, String name) {
        if (o == null) return null;
        try { Field f = field(o.getClass(), name); return f == null ? null : f.get(o); }
        catch (Throwable t) { return null; }
    }
}
