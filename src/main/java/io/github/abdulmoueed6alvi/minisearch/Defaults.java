package io.github.abdulmoueed6alvi.minisearch;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** MiniSearch's default option functions. */
final class Defaults {
    private static final Map<Class<?>, Map<String, Object>> ACCESSORS = new ConcurrentHashMap<>();
    private static final Object NONE = new Object();

    private Defaults() {
    }

    /** document[fieldName]: a Map's key, a record component, a public field or a getter. */
    static Object extractField(Object document, String fieldName) {
        if (document == null) {
            throw new MiniSearchException("MiniSearch: cannot read field \"" + fieldName + "\" of null");
        }
        if (document instanceof Map) {
            return ((Map<?, ?>) document).get(fieldName);
        }
        Object accessor = ACCESSORS.computeIfAbsent(document.getClass(), c -> new ConcurrentHashMap<>())
            .computeIfAbsent(fieldName, name -> findAccessor(document.getClass(), name));
        try {
            if (accessor instanceof Method) {
                return ((Method) accessor).invoke(document);
            }
            if (accessor instanceof Field) {
                return ((Field) accessor).get(document);
            }
        } catch (ReflectiveOperationException e) {
            throw new MiniSearchException("MiniSearch: cannot read field \"" + fieldName + "\": " + e);
        }
        return null;
    }

    private static Object findAccessor(Class<?> type, String name) {
        if (name.isEmpty()) {
            return NONE;
        }
        String capital = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        for (String candidate : new String[] {name, "get" + capital, "is" + capital}) {
            try {
                Method m = type.getMethod(candidate);
                if (m.getReturnType() != void.class && !Modifier.isStatic(m.getModifiers())
                    && m.getDeclaringClass() != Object.class && (!candidate.equals(name) || isRecordAccessor(type, name))) {
                    m.setAccessible(true);
                    return m;
                }
            } catch (NoSuchMethodException | RuntimeException e) {
                // try the next form
            }
        }
        try {
            Field f = type.getField(name);
            if (!Modifier.isStatic(f.getModifiers())) {
                return f;
            }
        } catch (NoSuchFieldException e) {
            // no such field
        }
        return NONE;
    }

    // Records (Java 16+) without compiling against them: a component accessor is
    // a public no-argument method with the field's name.
    private static boolean isRecordAccessor(Class<?> type, String name) {
        Class<?> parent = type.getSuperclass();
        if (parent != null && parent.getName().equals("java.lang.Record")) {
            return true;
        }
        try {
            Field f = type.getDeclaredField(name);
            return !Modifier.isStatic(f.getModifiers());
        } catch (NoSuchFieldException e) {
            return false;
        }
    }

    static String stringifyField(Object value, String fieldName) {
        return Text.jsString(value);
    }

    static List<String> tokenize(String text, String fieldName) {
        return Text.tokenize(text);
    }

    static Object processTerm(String term, String fieldName) {
        return Text.toLowerCase(term);
    }

    static void log(String level, String message, String code) {
        if ("warn".equals(level) || "error".equals(level) || "info".equals(level) || "debug".equals(level)) {
            System.err.println(message);
        }
    }
}
