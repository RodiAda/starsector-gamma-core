package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.ModSpecAPI;
import org.apache.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class Advisor {
    private static final Logger LOG = Global.getLogger(Advisor.class);
    private static final String MOD_ID = "rodada_statedump";
    static final long GAME_STARTED_MS = System.currentTimeMillis();
    private static String lastError;
    private static String runningSig;

    private Advisor() {
    }

    static String lastError() {
        return lastError;
    }

    private static String parent(String path) {
        String p = path.replace('\\', '/');
        while (p.endsWith("/")) p = p.substring(0, p.length() - 1);
        int i = p.lastIndexOf('/');
        return i <= 0 ? p : p.substring(0, i);
    }

    static void writeLoadedMods() {
        try {
            JSONArray a = new JSONArray();
            for (ModSpecAPI m : Global.getSettings().getModManager().getEnabledModsCopy()) {
                JSONObject o = new JSONObject();
                o.put("id", m.getId());
                o.put("name", m.getName());
                o.put("version", m.getVersion());
                o.put("path", m.getPath());
                a.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("mods", a);
            root.put("gameStartedMillis", GAME_STARTED_MS);
            root.put("gameVersion", Global.getSettings().getVersionString());
            Store.write("claude_loaded_mods.json", root.toString(), true);
        } catch (Throwable t) {
            Diag.swallow(t);
        }
    }

    private static Object proc(String method, MethodType type, Object... args) throws Throwable {
        Class<?> c = Refl.implClass("Proc");
        return MethodHandles.publicLookup().findStatic(c, method, type).invokeWithArguments(args);
    }

    static void ensureRunning() {
        if (!Cfg.b("sd_adv_autostart", true)) return;
        try {
            ModSpecAPI spec = Global.getSettings().getModManager().getModSpec(MOD_ID);
            String modDir = spec.getPath().replace('\\', '/');
            String root = parent(parent(modDir));
            String tools = modDir + "/advisor/tools";
            String script = tools + "/ss-advisor";
            if (!(Boolean) proc("exists", MethodType.methodType(boolean.class, String.class), script)) {
                fail("advisor scripts not found in " + tools);
                return;
            }
            Map<String, String> env = new HashMap<String, String>();
            env.put("SS_GAME", root);
            env.put("SS_CORE", System.getProperty("user.dir"));
            env.put("SS_COMMON", root + "/saves/common");
            String lang = Cfg.s("sd_adv_lang", "English").trim();
            env.put("SS_ADVISOR_LANG", lang.isEmpty() ? "English" : lang);
            env.put("SS_ADVISOR_NAME", Cfg.advisorName());
            env.put("SS_GAME_STARTED_MS", String.valueOf(GAME_STARTED_MS));
            env.put("PYTHONUTF8", "1");
            env.put("PYTHONIOENCODING", "utf-8");
            String prov = Cfg.s("sd_adv_provider", "Claude Code").trim().toLowerCase();
            String provider = prov.startsWith("codex") ? "codex" : prov.startsWith("gemini") ? "gemini" : prov.startsWith("openrouter") ? "openrouter" : "claude";
            env.put("SS_ADVISOR_PROVIDER", provider);
            putIfSet(env, "SS_ADVISOR_MODEL", Cfg.s("sd_adv_model_advice", ""));
            putIfSet(env, "SS_ADVISOR_QA_MODEL", Cfg.s("sd_adv_model_answer", ""));
            putIfSet(env, "SS_" + provider.toUpperCase(), Cfg.s("sd_adv_cli", ""));
            putIfSet(env, "SS_ADVISOR_API_KEY", Cfg.s("sd_adv_api_key", ""));
            putIfSet(env, "SS_ADVISOR_API_BASE", Cfg.s("sd_adv_api_base", ""));
            env.put("SS_ADVISOR_MOD_BRIEFS", Cfg.b("sd_adv_modbriefs", true) ? "1" : "0");
            String sig = new java.util.TreeMap<String, String>(env).toString();
            if ((Boolean) proc("alive", MethodType.methodType(boolean.class))) {
                if (sig.equals(runningSig)) return;
                LOG.info("Advisor settings changed, restarting it");
                stop();
            }
            List<String> pythons = new ArrayList<String>();
            String custom = Cfg.s("sd_adv_python", "").trim();
            if (!custom.isEmpty()) pythons.add(custom);
            else if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
                pythons.add("pyw");
                pythons.add("pythonw");
                pythons.add("py");
                pythons.add("python");
            } else {
                pythons.add("python3");
                pythons.add("python");
            }
            String err = null;
            for (String py : pythons) {
                List<String> cmd = new ArrayList<String>();
                cmd.add(py);
                cmd.add("-u");
                cmd.add(script);
                cmd.add("--attached");
                err = (String) proc("start", MethodType.methodType(String.class, List.class, Map.class, String.class, String.class),
                        cmd, env, tools, modDir + "/advisor.log");
                if (err == null) {
                    lastError = null;
                    runningSig = sig;
                    LOG.info("Advisor started with " + py + ", log in " + modDir + "/advisor.log");
                    return;
                }
            }
            fail("could not start Python (" + err + "); set the Python path in LunaLib, Gamma Core, Advisor");
        } catch (Throwable t) {
            fail(String.valueOf(t));
        }
    }

    private static void putIfSet(Map<String, String> env, String key, String value) {
        if (value != null && !value.trim().isEmpty()) env.put(key, value.trim());
    }

    private static void fail(String why) {
        lastError = why;
        LOG.warn("Advisor not started: " + why);
        Diag.note("Advisor", why);
    }

    static void stop() {
        try {
            proc("stop", MethodType.methodType(void.class));
        } catch (Throwable t) {
            Diag.swallow(t);
        }
    }
}
