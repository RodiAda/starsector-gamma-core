package rodada.statedump;

import com.fs.starfarer.api.util.Misc;
import org.lazywizard.lazylib.ui.LazyFont;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Panel {
    private static final float PAD = 12f;
    private static final float INDENT = 14f;
    private static final float GAP = 7f;
    private static final String NUM = "\\d{1,3}(?:[ \\u00a0]\\d{3})+(?:[.,]\\d+)?|\\d+(?:[.,]\\d+)?";
    private static final Pattern TOKENS = Pattern.compile(
            "~?[+\\-]?(?:" + NUM + ")(?:\\s?[-\\u2013]\\s?(?:" + NUM + "))?\\+?(\\s?(?:¢|%|LY|DP|OP|FP|x|k)(?![A-Za-z\\u0400-\\u04FF]))?");
    private static LazyFont body;
    private static LazyFont head;

    private final float width;
    private String key = null;
    private LazyFont.DrawableString title;
    private boolean advisorTitle;
    private LazyFont.DrawableString status;
    private LazyFont.DrawableString footer;
    private final List<Item> items = new ArrayList<Item>();

    private static final float SIZE = 15f;

    private static final class Piece {
        final LazyFont.DrawableString d;
        final float x;
        final int row;
        final boolean hl;

        Piece(LazyFont.DrawableString d, float x, int row, boolean hl) {
            this.d = d;
            this.x = x;
            this.row = row;
            this.hl = hl;
        }
    }

    private static final class Item {
        final List<Piece> pieces = new ArrayList<Piece>();
        int rows = 1;

        float getHeight() {
            return rows * SIZE;
        }

        void dispose() {
            for (Piece p : pieces) p.d.dispose();
            pieces.clear();
        }
    }

    Panel(float width) {
        this.width = width;
    }

    static Color text() {
        return new Color(208, 218, 228);
    }

    static Color number() {
        return Misc.getHighlightColor();
    }

    private static void fonts() throws Exception {
        if (body == null) body = LazyFont.loadFont("graphics/fonts/insignia15LTaa.fnt");
        if (head == null) head = LazyFont.loadFont("graphics/fonts/orbitron12bold.fnt");
    }

    void set(String titleText, String statusText, List<String> lines, String footerText, float maxHeight) throws Exception {
        String k = titleText + "\u0001" + statusText + "\u0001" + footerText + "\u0001" + lines + "\u0001" + maxHeight;
        if (k.equals(key)) return;
        key = k;
        fonts();
        dispose();
        title = head.createText(titleText.toUpperCase(), Misc.getBrightPlayerColor(), 12f);
        advisorTitle = titleText.startsWith(Cfg.advisorName());
        status = statusText == null || statusText.isEmpty() ? null : body.createText(statusText, Misc.getGrayColor(), 15f);
        float inner = width - 2 * PAD - INDENT;
        float used = title.getHeight() + 14f;
        int shown = 0;
        for (String l : lines) {
            Item d = rich(l, inner);
            if (maxHeight > 0 && used + d.getHeight() + GAP > maxHeight - 40f) {
                d.dispose();
                break;
            }
            used += d.getHeight() + GAP;
            items.add(d);
            shown++;
        }
        String foot = footerText;
        if (shown < lines.size()) {
            String more = "+" + (lines.size() - shown) + " more in the chat (" + Cfg.askName() + ")";
            foot = foot == null || foot.isEmpty() ? more : more + "   " + foot;
        }
        footer = foot == null || foot.isEmpty() ? null : body.createText(foot, Misc.getGrayColor(), 13f, width - 2 * PAD);
    }

    private static Item rich(String line, float maxWidth) {
        line = clean(line);
        List<String> texts = new ArrayList<String>();
        List<Boolean> hls = new ArrayList<Boolean>();
        Matcher m = TOKENS.matcher(line);
        int at = 0;
        while (m.find()) {
            if (m.start() > 0 && Character.isLetter(line.charAt(m.start() - 1))) continue;
            if (m.end() < line.length() && Character.isLetter(line.charAt(m.end())) && m.group(1) == null) continue;
            if (m.start() > at) {
                texts.add(line.substring(at, m.start()));
                hls.add(false);
            }
            texts.add(m.group());
            hls.add(true);
            at = m.end();
        }
        if (at < line.length()) {
            texts.add(line.substring(at));
            hls.add(false);
        }
        Item item = new Item();
        float x = 0f;
        int row = 0;
        StringBuilder run = new StringBuilder();
        float runX = 0f;
        boolean runHl = false;
        for (int i = 0; i < texts.size(); i++) {
            boolean hl = hls.get(i);
            List<String> words = new ArrayList<String>();
            if (hl) words.add(texts.get(i));
            else {
                Matcher w = Pattern.compile("\\S+\\s*|\\s+").matcher(texts.get(i));
                while (w.find()) words.add(w.group());
            }
            for (String word : words) {
                float ww = body.calcWidth(word, SIZE);
                float wTrim = body.calcWidth(word.replaceAll("\\s+$", ""), SIZE);
                if (x > 0f && x + wTrim > maxWidth) {
                    flush(item, run, runX, row, runHl);
                    row++;
                    x = 0f;
                    if (word.trim().isEmpty()) continue;
                }
                if (hl != runHl && run.length() > 0) flush(item, run, runX, row, runHl);
                if (run.length() == 0) {
                    runX = x;
                    runHl = hl;
                }
                run.append(word);
                x += ww;
            }
        }
        flush(item, run, runX, row, runHl);
        item.rows = row + 1;
        return item;
    }

    private static void flush(Item item, StringBuilder run, float x, int row, boolean hl) {
        if (run.length() == 0) return;
        String t = run.toString();
        run.setLength(0);
        if (t.trim().isEmpty()) return;
        item.pieces.add(new Piece(body.createText(t, hl ? number() : text(), SIZE), x, row, hl));
    }

    static String clean(String line) {
        return line.replace("\u2192", "->").replace("\u2190", "<-").replace("\u2248", "~").replace("\u2265", ">=").replace("\u2264", "<=").replace("\u2212", "-");
    }

    static String[] numbers(String line) {
        List<String> out = new ArrayList<String>();
        Matcher m = TOKENS.matcher(line);
        while (m.find()) {
            if (m.start() > 0 && Character.isLetter(line.charAt(m.start() - 1))) continue;
            if (m.end() < line.length() && Character.isLetter(line.charAt(m.end())) && m.group(1) == null) continue;
            out.add(m.group());
        }
        return out.toArray(new String[0]);
    }

    float height() {
        if (title == null) return 0f;
        float h = PAD + title.getHeight() + 10f;
        for (Item d : items) h += d.getHeight() + GAP;
        if (footer != null) h += footer.getHeight() + 4f;
        return h + PAD - GAP + 4f;
    }

    void draw(float x, float top, float alpha) {
        if (title == null) return;
        float h = height();
        float bottom = top - h;
        Color dark = Misc.getDarkPlayerColor();
        Color base = Misc.getBasePlayerColor();
        Color bright = Misc.getBrightPlayerColor();
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glColor4f(0.04f, 0.07f, 0.11f, 0.94f * alpha);
        GL11.glVertex2f(x, top);
        GL11.glVertex2f(x + width, top);
        GL11.glColor4f(0.01f, 0.02f, 0.04f, 0.90f * alpha);
        GL11.glVertex2f(x + width, bottom);
        GL11.glVertex2f(x, bottom);
        GL11.glEnd();
        float headBottom = top - PAD - title.getHeight() - 5f;
        GL11.glBegin(GL11.GL_QUADS);
        color(dark, 0.55f * alpha);
        GL11.glVertex2f(x, top);
        GL11.glVertex2f(x + width, top);
        color(dark, 0.10f * alpha);
        GL11.glVertex2f(x + width, headBottom);
        GL11.glVertex2f(x, headBottom);
        GL11.glEnd();
        GL11.glLineWidth(1f);
        color(dark, alpha);
        GL11.glBegin(GL11.GL_LINE_LOOP);
        GL11.glVertex2f(x + 0.5f, top - 0.5f);
        GL11.glVertex2f(x + width - 0.5f, top - 0.5f);
        GL11.glVertex2f(x + width - 0.5f, bottom + 0.5f);
        GL11.glVertex2f(x + 0.5f, bottom + 0.5f);
        GL11.glEnd();
        GL11.glBegin(GL11.GL_LINES);
        color(base, 0.7f * alpha);
        GL11.glVertex2f(x + PAD, headBottom);
        GL11.glVertex2f(x + width - PAD, headBottom);
        GL11.glEnd();
        float c = 10f;
        color(bright, alpha);
        GL11.glLineWidth(2f);
        GL11.glBegin(GL11.GL_LINES);
        corner(x, top, c, -c);
        corner(x + width, top, -c, -c);
        corner(x, bottom, c, c);
        corner(x + width, bottom, -c, c);
        GL11.glEnd();
        GL11.glLineWidth(1f);
        float y = headBottom - 8f;
        Color hl = number();
        for (Item d : items) {
            float cy = y - 7.5f, cx = x + PAD + 4f;
            color(hl, 0.9f * alpha);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glVertex2f(cx, cy + 3f);
            GL11.glVertex2f(cx + 3f, cy);
            GL11.glVertex2f(cx, cy - 3f);
            GL11.glVertex2f(cx - 3f, cy);
            GL11.glEnd();
            y -= d.getHeight() + GAP;
        }
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        float titleX = x + PAD;
        if (advisorTitle) {
            com.fs.starfarer.api.graphics.SpriteAPI icon = Cfg.advisorIcon();
            if (icon != null) {
                float s = title.getHeight() + 8f;
                icon.setSize(s, s);
                icon.setAlphaMult(alpha);
                icon.setNormalBlend();
                icon.render(x + PAD - 3f, top - PAD + 5f - s);
                titleX += s + 2f;
            }
        }
        title.setBaseColor(fade(bright, alpha));
        title.draw(titleX, top - PAD + 1f);
        if (status != null) {
            status.setBaseColor(fade(Misc.getGrayColor(), alpha));
            status.draw(x + width - PAD - status.getWidth(), top - PAD + 2f);
        }
        y = headBottom - 8f;
        Color tc = fade(text(), alpha), nc = fade(number(), alpha);
        for (Item d : items) {
            for (Piece pc : d.pieces) {
                pc.d.setBaseColor(pc.hl ? nc : tc);
                pc.d.draw(x + PAD + INDENT + pc.x, y - pc.row * SIZE);
            }
            y -= d.getHeight() + GAP;
        }
        if (footer != null) {
            footer.setBaseColor(fade(Misc.getGrayColor(), alpha));
            footer.draw(x + PAD, y + GAP - 4f);
        }
        GL11.glPopAttrib();
    }

    private static void corner(float x, float y, float dx, float dy) {
        GL11.glVertex2f(x, y);
        GL11.glVertex2f(x + dx, y);
        GL11.glVertex2f(x, y);
        GL11.glVertex2f(x, y + dy);
    }

    private static void color(Color c, float a) {
        GL11.glColor4f(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, a);
    }

    private static Color fade(Color c, float a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, Math.round(255 * a))));
    }

    void dispose() {
        if (title != null) title.dispose();
        if (status != null) status.dispose();
        if (footer != null) footer.dispose();
        for (Item d : items) d.dispose();
        items.clear();
        title = status = footer = null;
    }
}
