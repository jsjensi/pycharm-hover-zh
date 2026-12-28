package local.hoverzh;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Immutable, offline API cards. Never match a user-defined symbol by short name alone. */
record TorchBook(String api, String summary) {
    private static final Pattern CONTENT = Pattern.compile("<div\\b[^>]*\\bclass=['\"]content['\"][^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Map<String,String> CARDS = load("torch-zh.tsv");
    private static final Map<String,String> KEYS = load("torch-keys.tsv");
    private static final Set<String> NAMES = CARDS.keySet().stream()
            .map(key -> key.substring(key.lastIndexOf('.') + 1)).collect(java.util.stream.Collectors.toSet());
    private static final Set<String> METHODS = Set.of("reshape", "flatten", "squeeze", "unsqueeze",
            "transpose", "permute", "sum", "mean", "std", "var", "argmin", "topk", "sort", "argsort",
            "split", "chunk", "gather", "clamp", "matmul", "abs", "exp", "log", "sqrt", "relu", "sigmoid");

    private static Map<String, String> load(String resource) {
        var input = TorchBook.class.getResourceAsStream("/hoverzh/" + resource);
        if (input == null) return Map.of();
        var entries = new HashMap<String,String>();
        try (var lines = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            for (String s; (s = lines.readLine()) != null; ) {
                if (s.startsWith("#") || s.isBlank()) continue;
                int tab = s.indexOf('\t');
                if (tab > 0) entries.put(s.substring(0, tab), s.substring(tab + 1));
            }
        } catch (IOException e) { return Map.of(); }
        return Map.copyOf(entries);
    }

    static int size() { return CARDS.size(); }

    private static String canonical(String qualified) {
        if (qualified == null || !qualified.startsWith("torch.")) return "";
        if (CARDS.containsKey(qualified)) return qualified;
        String key = qualified.replace("torch._C._VariableFunctionsClass.", "torch.")
                .replace("torch._C._VariableFunctions.", "torch.")
                .replace("torch._C.TensorBase.", "torch.Tensor.")
                .replace("torch._tensor.Tensor.", "torch.Tensor.")
                .replace("torch.testing._comparison.", "torch.testing.")
                .replace("torch.autograd.grad_mode.", "torch.")
                .replace("torch.random.manual_seed", "torch.manual_seed")
                .replace("torch.serialization.", "torch.")
                .replaceFirst("^torch\\.nn\\.modules\\.\\w+\\.", "torch.nn.")
                .replaceFirst("^torch\\.optim\\.\\w+\\.", "torch.optim.")
                .replaceFirst("^torch\\.utils\\.data\\.(?:dataset|dataloader)\\.", "torch.utils.data.");
        String tensor = "torch.Tensor.";
        if (key.startsWith(tensor) && METHODS.contains(key.substring(tensor.length()))) {
            return "torch." + key.substring(tensor.length());
        }
        return key;
    }

    static TorchBook find(String qualified, String name, String raw) {
        String key = canonical(qualified);
        // A known foreign module takes precedence over even an identical first sentence.
        if (qualified != null && qualified.contains(".") && !qualified.startsWith("torch.")) return null;
        if (!CARDS.containsKey(key) && name != null && NAMES.contains(name) && raw != null && !raw.isBlank()) {
            // Skeletons and stubs may omit the public module. Require matching text as well.
            key = KEYS.getOrDefault(fingerprint(name, leadParagraph(raw)), "");
        }
        return CARDS.containsKey(key) ? new TorchBook(key, CARDS.get(key)) : null;
    }

    static String leadParagraph(String doc) {
        String bounded = doc.substring(0, Math.min(8192, doc.length())).strip().replace("\r\n", "\n");
        for (String paragraph : bounded.split("\n\\s*\n", 10)) {
            String s = paragraph.strip();
            if (s.length() >= 16 && s.length() <= 1500 && !s.contains(" -> ") && !s.contains(" → ")
                    && !s.startsWith("..") && !s.startsWith(":") && !s.startsWith(">>>")) return s;
        }
        return "";
    }

    private static String fingerprint(String name, String text) {
        String plain = text.replaceAll(":(?:\\w+:)?\\w+:`", "").replace("`", "")
                .replaceAll("(?U)\\s+", " ").strip();
        return name + ":" + SqliteCache.digest(plain);
    }

    boolean matches(String text) {
        return api.equals(KEYS.get(fingerprint(api.substring(api.lastIndexOf('.') + 1), text)));
    }

    String insert(String html) {
        // This tiny, trusted local resource can be rendered with the first native page.
        // No model, HTML parser, or disk cache has to be initialized on this path.
        String escaped = summary.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replaceAll("`([^`]+)`", "<code>$1</code>");
        String label = "<span class=\"hoverzh-summary\"><b>速览</b>　" + escaped + "</span>";
        var m = CONTENT.matcher(html);
        if (m.find()) return html.substring(0, m.end()) + label + "<br>" + html.substring(m.end());
        int at = html.indexOf("<table class=\"sections\"");
        if (at < 0) at = html.lastIndexOf("</body>");
        if (at < 0) at = html.length();
        return html.substring(0, at) + "<div class=\"content\">" + label + "</div>" + html.substring(at);
    }
}
