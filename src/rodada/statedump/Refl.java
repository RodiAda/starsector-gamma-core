package rodada.statedump;

import com.fs.starfarer.api.Global;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URL;
import java.net.URLClassLoader;

final class Refl {
    private static final String IMPL = "rodada.statedump.reflect.";
    private static MethodHandle field;
    private static MethodHandle call;
    private static MethodHandle text;
    private static MethodHandle call1;
    private static MethodHandle call2f;
    private static MethodHandle getters;
    private static MethodHandle describe;
    private static MethodHandle fieldValues;
    private static MethodHandle staticGet;
    private static MethodHandle namedFields;
    private static boolean failed;

    private Refl() {
    }

    private static final String[] SYSTEM = {"java.lang.reflect", "java.lang.ProcessBuilder", "java.lang.Process", "java.io.File"};
    private static Loader loader;

    private static final class Loader extends URLClassLoader {
        Loader(URL url, ClassLoader parent) {
            super(new URL[]{url}, parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            for (String p : SYSTEM) if (name.startsWith(p)) return ClassLoader.getSystemClassLoader().loadClass(name);
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c != null) return c;
                if (name.startsWith(IMPL)) return findClass(name);
            }
            return super.loadClass(name, resolve);
        }
    }

    private static synchronized boolean init() {
        if (call != null) return true;
        if (failed) return false;
        try {
            URL url = Refl.class.getProtectionDomain().getCodeSource().getLocation();
            loader = new Loader(url, Refl.class.getClassLoader());
            Class<?> impl = loader.loadClass(IMPL + "ReflImpl");
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            MethodType two = MethodType.methodType(Object.class, Object.class, String.class);
            field = lookup.findStatic(impl, "field", two);
            call = lookup.findStatic(impl, "call", two);
            text = lookup.findStatic(impl, "text", MethodType.methodType(String.class, Object.class));
            call1 = lookup.findStatic(impl, "call1", MethodType.methodType(Object.class, Object.class, String.class, Object.class));
            call2f = lookup.findStatic(impl, "call2f", MethodType.methodType(Object.class, Object.class, String.class, float.class, float.class));
            getters = lookup.findStatic(impl, "getters", MethodType.methodType(Object.class, Object.class));
            describe = lookup.findStatic(impl, "describe", MethodType.methodType(String.class, Object.class));
            fieldValues = lookup.findStatic(impl, "fieldValues", MethodType.methodType(java.util.List.class, Object.class));
            staticGet = lookup.findStatic(impl, "staticGet", two);
            namedFields = lookup.findStatic(impl, "namedFields", MethodType.methodType(java.util.Map.class, Object.class, String[].class));
            return true;
        } catch (Throwable t) {
            failed = true;
            Global.getLogger(Refl.class).warn("Reflection loader failed", t);
            return false;
        }
    }

    static Object field(Object o, String name) {
        if (o == null || !init()) return null;
        try {
            return field.invoke(o, name);
        } catch (Throwable t) {
            return null;
        }
    }

    static Object call(Object o, String name) {
        if (o == null || !init()) return null;
        try {
            return call.invoke(o, name);
        } catch (Throwable t) {
            return null;
        }
    }

    static Object call1(Object o, String name, Object arg) {
        if (o == null || !init()) return null;
        try {
            return call1.invoke(o, name, arg);
        } catch (Throwable t) {
            return null;
        }
    }

    static Object call2f(Object o, String name, float a, float b) {
        if (o == null || !init()) return null;
        try {
            return call2f.invoke(o, name, a, b);
        } catch (Throwable t) {
            return null;
        }
    }

    static String text(Object o) {
        if (o == null || !init()) return null;
        try {
            return (String) text.invoke(o);
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    static java.util.Map<String, Object> getters(Object o) {
        if (o == null || !init()) return java.util.Collections.emptyMap();
        try {
            return (java.util.Map<String, Object>) getters.invoke(o);
        } catch (Throwable t) {
            return java.util.Collections.emptyMap();
        }
    }

    static Object staticGet(String cls, String name) {
        if (!init()) return null;
        try {
            return staticGet.invoke((Object) cls, name);
        } catch (Throwable t) {
            return null;
        }
    }

    static String describe(Object o) {
        if (o == null || !init()) return "null";
        try {
            return (String) describe.invoke(o);
        } catch (Throwable t) {
            return "describe failed: " + t;
        }
    }

    @SuppressWarnings("unchecked")
    static java.util.List<Object> fieldValues(Object o) {
        if (o == null || !init()) return new java.util.ArrayList<Object>();
        try {
            return (java.util.List<Object>) fieldValues.invoke(o);
        } catch (Throwable t) {
            return new java.util.ArrayList<Object>();
        }
    }

    @SuppressWarnings("unchecked")
    static java.util.Map<String, Object> namedFields(Object o, String... stopAt) {
        if (o == null || !init()) return java.util.Collections.emptyMap();
        try {
            return (java.util.Map<String, Object>) namedFields.invoke(o, stopAt);
        } catch (Throwable t) {
            Diag.swallow(t);
            return java.util.Collections.emptyMap();
        }
    }

    static Class<?> implClass(String simpleName) throws Exception {
        if (!init()) throw new IllegalStateException("reflection loader failed");
        return loader.loadClass(IMPL + simpleName);
    }
}
