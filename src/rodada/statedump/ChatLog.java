package rodada.statedump;

import com.fs.starfarer.api.Global;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class ChatLog {
    static final String FILE_NAME = "claude_chat.json";

    static final class Message {
        final long id;
        final String role;
        final String kind;
        final String date;
        final List<String> lines;
        final List<String> highlight = new ArrayList<String>();
        final List<String> fits = new ArrayList<String>();
        String route;
        String toggle;
        boolean mcp;

        Message(long id, String role, String kind, String date, List<String> lines) {
            this.id = id;
            this.role = role;
            this.kind = kind;
            this.date = date;
            this.lines = lines;
        }
    }

    private static List<Message> messages = new ArrayList<Message>();
    private static boolean pending;
    private static String raw = "";
    private static long version;
    private static long lastSeenId = -1;

    private ChatLog() {
    }

    static List<Message> messages() {
        return messages;
    }

    static boolean pending() {
        return pending;
    }

    static long version() {
        return version;
    }

    private static long lastPoll;

    private static final String REPLIES_FILE = "claude_replies.json";
    private static final int KEEP_REPLIES = 10;
    private static final java.util.LinkedHashMap<String, JSONObject> replies = new java.util.LinkedHashMap<String, JSONObject>();

    static void reply(Message m, boolean refused) {
        try {
            replies.put(String.valueOf(m.id), new JSONObject().put("refused", refused).put("lines", new JSONArray(m.lines)));
            while (replies.size() > KEEP_REPLIES) replies.remove(replies.keySet().iterator().next());
            JSONObject o = new JSONObject();
            for (java.util.Map.Entry<String, JSONObject> e : replies.entrySet()) o.put(e.getKey(), e.getValue());
            Global.getSettings().writeTextFileToCommon(REPLIES_FILE, o.toString());
        } catch (Throwable t) { Diag.swallow(t);
        }
    }

    static List<Message> poll() {
        List<Message> fresh = new ArrayList<Message>();
        long now = System.currentTimeMillis();
        if (now - lastPoll < 400) return fresh;
        lastPoll = now;
        try {
            if (!Global.getSettings().fileExistsInCommon(FILE_NAME)) {
                if (lastSeenId < 0) lastSeenId = 0;
                return fresh;
            }
            String text = Global.getSettings().readTextFileFromCommon(FILE_NAME);
            if (text.equals(raw)) return fresh;
            raw = text;
            JSONObject o = new JSONObject(text);
            pending = o.optBoolean("pending", false);
            JSONArray a = o.optJSONArray("messages");
            List<Message> list = new ArrayList<Message>();
            long maxId = 0;
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject m = a.getJSONObject(i);
                List<String> lines = new ArrayList<String>();
                JSONArray la = m.optJSONArray("lines");
                for (int j = 0; la != null && j < la.length(); j++) lines.add(la.getString(j));
                Message msg = new Message(m.optLong("id"), m.optString("role"), m.optString("kind"), m.optString("date"), lines);
                JSONArray ha = m.optJSONArray("highlight");
                for (int j = 0; ha != null && j < ha.length(); j++) msg.highlight.add(ha.getString(j));
                JSONArray fa = m.optJSONArray("fit");
                for (int j = 0; fa != null && j < fa.length(); j++) msg.fits.add(String.valueOf(fa.get(j)));
                msg.mcp = "mcp".equals(m.optString("source"));
                if (m.has("toggle")) msg.toggle = String.valueOf(m.get("toggle"));
                if (m.has("route")) msg.route = String.valueOf(m.get("route"));
                list.add(msg);
                maxId = Math.max(maxId, msg.id);
                if (lastSeenId >= 0 && msg.id > lastSeenId && "claude".equals(msg.role)) fresh.add(msg);
            }
            messages = list;
            version++;
            lastSeenId = Math.max(lastSeenId < 0 ? maxId : lastSeenId, maxId);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return fresh;
    }
}
