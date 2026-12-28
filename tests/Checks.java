package local.hoverzh;

import com.intellij.platform.backend.documentation.DocumentationData;
import com.intellij.platform.backend.documentation.DocumentationResult;
import com.intellij.platform.backend.documentation.DocumentationContent;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.BuildersKt;
import kotlinx.coroutines.flow.FlowKt;
import java.io.IOException;
import java.net.ConnectException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

public final class Checks {
    private static final String SIGNATURE = "<div class='definition'><pre>def assert_close(actual, expected)</pre></div>";
    private static final String FIRST = "<p>Asserts that <code>actual</code> and <code>expected</code> are close.</p>";
    private static final String BODY = "<div class='content'>" + FIRST + "<p>See <a href='psi_element://Foo'>this class</a>.</p>"
            + "<pre>&gt;&gt;&gt; print('do not translate')</pre>"
            + "<div class='math'>variables are real</div><p>默认参数是 True 或者 False。</p>"
            + "<p>|actual − expected| ≤ atol + rtol·|expected|</p></div>"
            + "<table class='sections'><tr><td class='section'>Return type</td><td>Return a tensor.</td></tr></table>";
    private static final String HTML = SIGNATURE + BODY;
    private static final Runnable OK = () -> {};

    public static void main(String[] args) throws Exception {
        var parts = DocHtml.paragraphs(HTML);
        assert parts.size() == 3 : parts;
        assert parts.get(0).text().equals("Asserts that `actual` and `expected` are close.") : parts;
        assert parts.get(1).text().equals("See this class.") : parts;
        assert parts.get(2).text().equals("Return a tensor.") : parts;
        assert DocHtml.paragraphs(SIGNATURE).isEmpty();
        assert DocHtml.paragraphs("<div class=content><code>foo_bar</code></div>").isEmpty();
        assert DocHtml.paragraphs("<div class=content>Return the input.<br>Use the result.</div>").size() == 2;
        assert DocHtml.paragraphs("<div class=content>Return " + "this tensor. ".repeat(220) + "</div>").size() == 2;
        System.out.println("PASS: Python markup, inline code, long docs, formulas, examples, Chinese");

        var calls = new AtomicInteger();
        Translator translator = new Translator((text, check) -> {
            calls.incrementAndGet();
            return "中文 <img src=x> & `actual`";
        });
        var updates = new ArrayList<String>();
        translator.update(HTML, OK, updates::add);
        assert calls.get() == 3 && updates.size() == 4;
        String last = updates.getLast();
        assert !last.contains("<img") && last.contains("&lt;img src=x&gt;") && last.contains("&amp;");
        assert last.contains("<code>actual</code><br>") && last.startsWith(SIGNATURE);
        assert last.replace("<b>译</b>　中文 &lt;img src=x&gt; &amp; <code>actual</code><br>", "").equals(HTML) : last;
        updates.clear();
        translator.update(HTML, OK, updates::add);
        assert calls.get() == 3 && updates.equals(List.of(last));
        System.out.println("PASS: progressive updates, HTML escaping, exact source preservation, memory cache");

        updates.clear();
        new Translator((text, check) -> { throw new ConnectException(); }).update(HTML, OK, updates::add);
        assert updates.getLast().contains("启动 Ollama") && updates.getLast().contains("are close.");
        try {
            translator.update(HTML, () -> {throw new CancellationException();}, updates::add);
            throw new AssertionError("Cancellation was swallowed");
        } catch (CancellationException expected) { }
        for (String bad : List.of("not json", "{}", "{\"response\":[]}", "{\"response\":null}",
                "{\"response\":\"中文\",\"done_reason\":\"length\"}")) {
            try { Ollama.decode(bad); throw new AssertionError("Accepted " + bad); }
            catch (IOException expected) { }
        }
        assert Ollama.decode("{\"response\":\"{\\\"zh\\\":\\\"  张量  \\\"}\"}").equals("张量");
        System.out.println("PASS: unavailable service, cancellation, malformed or incomplete responses");

        var original = DocumentationResult.documentation(HTML);
        var wrapped = (DocumentationData) PythonDocs.bilingual(original);
        assert wrapped != original && wrapped.getContent$intellij_platform_lang_impl().getHtml().equals(HTML);
        assert PythonDocs.bilingual(wrapped) == wrapped;
        assert PythonDocs.bilingual(null) == null;
        System.out.println("PASS: PyCharm documentation API and update flow");

        // Stop collecting immediately after the initial status, as on mouse-out.
        var canceled = new AtomicInteger();
        var slow = new Translator((text, check) -> {
            for (int i = 0; i < 50; i++) {
                Thread.sleep(20);
                check.run();
            }
            canceled.incrementAndGet();
            return "不应显示此句";
        });
        var flow = PythonDocs.updates((DocumentationData) original, slow);
        BuildersKt.<DocumentationContent>runBlocking(EmptyCoroutineContext.INSTANCE,
                (scope, cont) -> FlowKt.first(flow, cont));
        assert canceled.get() == 0;
        System.out.println("PASS: closing the documentation flow cancels translation work");
        CacheChecks.run(java.nio.file.Path.of(System.getProperty("hoverzh.testDir")));
        RegressionChecks.run(java.nio.file.Path.of(System.getProperty("hoverzh.testDir")));

        if (args.length > 0) {
            var engine = new Ollama();
            for (var text : List.of(parts.getFirst().text(), "A class for loading batches of training images.",
                    "Returns the sum of all elements in the input tensor.")) {
                String zh = engine.translate(text, OK);
                System.out.println(text + " -> " + zh);
                assert zh.matches("(?s).*\\p{IsHan}.*") : zh;
                if (text.startsWith("Asserts")) assert zh.contains("actual") && zh.contains("expected") : zh;
            }
            System.out.println("PASS: live loopback model, function and class descriptions");
        }
    }
}
