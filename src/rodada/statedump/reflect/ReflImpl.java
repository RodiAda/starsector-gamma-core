package rodada.statedump.reflect;

import java.lang.reflect.Field;
import java.util.List;
import java.util.ArrayList;
import java.lang.reflect.Method;

public final class ReflImpl {
    private ReflImpl() {
    }

    public static Object field(Object o, String name) {
        if (o == null) return null;
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    public static Object call(Object o, String name) {
        if (o == null) return null;
        try {
            return o.getClass().getMethod(name).invoke(o);
        } catch (NoSuchMethodException ignored) {
        } catch (Throwable t) {
            return null;
        }
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name);
                m.setAccessible(true);
                return m.invoke(o);
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    public static Object call1(Object o, String name, Object arg) {
        if (o == null || arg == null) return null;
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != 1) continue;
                if (!m.getParameterTypes()[0].isInstance(arg)) continue;
                try {
                    m.setAccessible(true);
                    return m.invoke(o, arg);
                } catch (Throwable t) {
                    return null;
                }
            }
        }
        return null;
    }

    public static Object call2f(Object o, String name, float a, float b) {
        if (o == null) return null;
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, float.class, float.class);
                m.setAccessible(true);
                return m.invoke(o, a, b);
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    public static String text(Object o) {
        if (o == null) return null;
        try {
            Method m = o.getClass().getMethod("getText");
            Object r = m.invoke(o);
            return r == null ? null : String.valueOf(r);
        } catch (Throwable t) {
            return null;
        }
    }

    public static Object getters(Object o) {
        java.util.LinkedHashMap<String, Object> out = new java.util.LinkedHashMap<String, Object>();
        if (o == null) return out;
        for (Method m : o.getClass().getMethods()) {
            if (m.getParameterCount() != 0 || java.lang.reflect.Modifier.isStatic(m.getModifiers()) || m.getDeclaringClass() == Object.class) continue;
            String n = m.getName();
            String key;
            if (n.startsWith("get") && n.length() > 3) key = Character.toLowerCase(n.charAt(3)) + n.substring(4);
            else if (n.startsWith("is") && n.length() > 2 && (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class)) key = Character.toLowerCase(n.charAt(2)) + n.substring(3);
            else continue;
            String rt = m.getReturnType().getName();
            if (rt.startsWith("org.lwjgl") || rt.contains("Sprite") || rt.contains("Color") || rt.contains("Fader") || rt.contains("Tooltip")) continue;
            try {
                out.put(key, m.invoke(o));
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    public static Object staticGet(Object cls, String name) {
        try {
            Class<?> c = Class.forName((String) cls, true, ReflImpl.class.getClassLoader());
            try {
                return c.getField(name).get(null);
            } catch (NoSuchFieldException e) {
                if ("values".equals(name) && c.isEnum()) return java.util.Arrays.asList(c.getEnumConstants());
                Method m = c.getMethod(name);
                return m.invoke(null);
            }
        } catch (Throwable t) {
            return null;
        }
    }

    public static String describe(Object o) {
        if (o == null) return "null";
        StringBuilder sb = new StringBuilder(o.getClass().getName());
        for (Class<?> c = o.getClass().getSuperclass(); c != null && c != Object.class; c = c.getSuperclass()) sb.append(" < ").append(c.getName());
        sb.append(" fields{");
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                sb.append(f.getName()).append(':').append(f.getType().getSimpleName());
                try {
                    f.setAccessible(true);
                    Object v = f.get(o);
                    if (v != null && !f.getType().isPrimitive()) sb.append('=').append(v.getClass().getName());
                    else if (v != null) sb.append('=').append(v);
                } catch (Throwable ignored) {
                }
                sb.append(' ');
            }
        }
        sb.append("} methods{");
        for (Method m : o.getClass().getMethods()) {
            if (m.getParameterCount() != 0 || m.getDeclaringClass() == Object.class) continue;
            if (m.getReturnType() == void.class) continue;
            sb.append(m.getName()).append(':').append(m.getReturnType().getSimpleName()).append(' ');
        }
        sb.append('}');
        return sb.length() > 4000 ? sb.substring(0, 4000) : sb.toString();
    }

    private static final java.util.Map<Class<?>, Field[]> objFields = new java.util.HashMap<Class<?>, Field[]>();

    public static java.util.Map<String, Object> namedFields(Object o, String[] stopAt) {
        java.util.Map<String, Object> r = new java.util.LinkedHashMap<String, Object>();
        if (o == null) return r;
        java.util.Set<String> stop = new java.util.HashSet<String>(java.util.Arrays.asList(stopAt));
        for (Class<?> c = o.getClass(); c != null && !c.getName().startsWith("java.") && !stop.contains(c.getSimpleName()); c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || r.containsKey(f.getName())) continue;
                try {
                    f.setAccessible(true);
                    r.put(f.getName(), f.get(o));
                } catch (Throwable ignored) {
                }
            }
        }
        return r;
    }

    public static List<Object> fieldValues(Object o) {
        List<Object> r = new ArrayList<Object>();
        if (o == null) return r;
        Field[] fs = objFields.get(o.getClass());
        if (fs == null) {
            List<Field> l = new ArrayList<Field>();
            for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                    try {
                        f.setAccessible(true);
                        l.add(f);
                    } catch (Throwable ignored) {
                    }
                }
            }
            fs = l.toArray(new Field[0]);
            objFields.put(o.getClass(), fs);
        }
        for (Field f : fs) {
            try {
                r.add(f.get(o));
            } catch (Throwable t) {
                r.add(null);
            }
        }
        return r;
    }
}
