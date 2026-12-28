package local.hoverzh;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Entities;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.parser.Parser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/** Parse for offsets only. The original markup is never serialized by the HTML parser. */
final class DocHtml {
    record Part(int offset, String text) { }
    private static final Pattern ENGLISH = Pattern.compile("[A-Za-z]{2,}");
    private static final Pattern CHINESE = Pattern.compile("\\p{IsHan}");
    private static final Pattern SEPARATOR = Pattern.compile("[\\p{IsHan}，。；！？：、【】（）]+");
    private static final Pattern SHORT_DOC = Pattern.compile("(?i)(?:returns?|yields?|raises?|deprecated|optional)[\\s.!:]*");
    private static final Pattern MATH = Pattern.compile("[≤≥∑∫]|\\\\(?:frac|text|lvert|rvert)\\b");
    private static final Pattern INLINE = Pattern.compile("`([^`\\r\\n]{1,160})`");
    private static final int MAX_PARTS = 80;
    private final List<Part> parts = new ArrayList<>();
    private final StringBuilder line = new StringBuilder();
    private int start = -1;

    static String addSummary(String html, String docString) {
        int end = html.lastIndexOf("</body>");
        if (docString == null || end < 0 || !html.contains("class=\"definition\"")) return html;
        String summary = docString.strip().split("\\R\\s*\\R", 2)[0].replaceAll("\\s+", " ");
        if (summary.contains(" -> ") || summary.contains(" → ") || summary.startsWith(".."))
            summary = TorchBook.leadParagraph(docString).replaceAll("\\s+", " ");
        if (summary.isBlank() || summary.length() > 1500 || summary.contains(">>>")) return html;
        return html.substring(0, end) + "<div class=\"content\">" + Entities.escape(summary)
                + "</div>" + html.substring(end);
    }

    static List<Part> paragraphs(String html) {
        if (html == null || html.length() > 512_000) return List.of();
        Document doc = Parser.htmlParser().setTrackPosition(true).parseInput(html, "");
        DocHtml collector = new DocHtml();
        for (Element root : doc.select(".content, .sections td:not(.section)")) {
            if (root.parents().is(".content, .sections td, .definition, pre")) continue;
            collector.visit(root);
            collector.flush();
        }
        collector.parts.sort(Comparator.comparingInt(Part::offset));
        return collector.parts;
    }

    private void visit(Node node) {
        if (parts.size() >= MAX_PARTS) return;
        if (node instanceof TextNode text) {
            append(node, text.getWholeText());
        } else if (node instanceof Element el) {
            String tag = el.normalName();
            if (el.is("pre, script, style, svg, math, .math, .formula, .definition, .highlight, .doctest-block, .literal-block, .hoverzh-summary")) {
                flush();
                return;
            }
            if (tag.equals("code") || tag.equals("tt")) {
                String code = el.text();
                if (code.length() <= 160 && !code.startsWith(">>>")) append(el, "`" + code + "`");
                else flush();
                return;
            }
            boolean boundary = el.isBlock() || tag.equals("br");
            if (boundary) flush();
            if (!boundary && start < 0 && !el.text().isBlank()) mark(el);
            for (Node child : el.childNodes()) visit(child);
            if (boundary) flush();
        }
    }

    private void mark(Node n) {
        if (n.sourceRange().isTracked()) start = n.sourceRange().start().pos();
    }

    private void append(Node n, String value) {
        if (start < 0 && !value.isBlank()) mark(n);
        line.append(value);
    }

    private void flush() {
        if (start >= 0 && parts.size() < MAX_PARTS) {
            String text = line.toString().replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
            if (!text.startsWith(">>>") && !text.startsWith("... ") && !text.startsWith("def ")
                    && !text.startsWith("class ") && !text.startsWith("import ")
                    && !text.matches("[\\w.]+\\(.*\\)\\s*(?:->|→).*")
                    && !MATH.matcher(text).find()) {
                // Mask identifiers without moving offsets, including identifiers containing Han.
                String prose = INLINE.matcher(text).replaceAll(m -> " ".repeat(m.end() - m.start()));
                int from = 0;
                if (CHINESE.matcher(prose).find()) {
                    var split = SEPARATOR.matcher(prose);
                    while (split.find() && parts.size() < MAX_PARTS) {
                        addEnglish(text.substring(from, split.start()), prose.substring(from, split.start()));
                        from = split.end();
                    }
                }
                addEnglish(text.substring(from), prose.substring(from));
            }
        }
        line.setLength(0);
        start = -1;
    }

    private void addEnglish(String text, String prose) {
        if (!SHORT_DOC.matcher(prose.strip()).matches() && ENGLISH.matcher(prose).results().limit(2).count() < 2)
            return;
        text = text.strip();
        // Keep exceptionally long paragraphs bounded without cutting identifiers in half.
        while (text.length() > 1500 && parts.size() < MAX_PARTS) {
            int cut = text.lastIndexOf(". ", 1498);
            if (cut < 500) cut = text.lastIndexOf(' ', 1498);
            if (cut < 1) break;
            parts.add(new Part(start, text.substring(0, cut + 1).strip()));
            text = text.substring(cut + 1).strip();
        }
        if (!text.isEmpty() && text.length() <= 1500 && parts.size() < MAX_PARTS)
            parts.add(new Part(start, text));
    }

    static String render(String html, List<Part> parts, List<String> translations, int statusAt, String status) {
        StringBuilder out = new StringBuilder(html.length() + 256);
        int pos = 0;
        for (int i = 0; i < translations.size(); i++) {
            String translated = translations.get(i);
            boolean message = i == statusAt && status != null;
            if (translated != null && translated.isBlank() && !message) continue;
            int offset = parts.get(i).offset();
            out.append(html, pos, offset);
            if (message) out.append("<i>").append(Entities.escape(status)).append("</i><br>");
            else if (translated == null) out.append("<i>未获得中文译文，已保留原文。重新悬停可重试。</i><br>");
            else out.append("<b>译</b>　").append(INLINE.matcher(Entities.escape(translated))
                        .replaceAll("<code>$1</code>")).append("<br>");
            pos = offset;
        }
        return out.append(html, pos, html.length()).toString();
    }
}
