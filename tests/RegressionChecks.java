package local.hoverzh;

import org.sqlite.jdbc4.JDBC4Connection;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Regressions from the 1.1.0 release review. Uses no network or real IDE cache. */
final class RegressionChecks {
    private static final String PAGE = html("Returns a new tensor for each sample.");
    private static final Runnable OK = () -> {};

    private static String html(String text) {
        return "<div class='content'><p>" + text + "</p></div>";
    }

    static void run(Path dir) throws Exception {
        shareRequests();
        cancelAndClear();
        assert TorchBook.find("myapp.Checker.eval", "eval", "Set the module in evaluation mode.") == null;
        String lead = "Asserts that #actual# and #expected# are close.".replace('#', (char)96);
        assert TorchBook.find("mytools.assert_close", "assert_close", lead) == null;
        assert TorchBook.find("torch.testing._comparison.assert_close", "assert_close", lead) != null;
        assert TorchBook.find(null, "assert_close", lead) != null;
        System.out.println("PASS: foreign modules cannot borrow a PyTorch card even with identical prose");

        var parts = DocHtml.paragraphs(html("Returns <code>True</code>.<br>Returns <code>None</code>.<br>"
                + "Deprecated.<br>说明：Returns a new tensor. 仅适用于浮点数。Use it carefully."
                + "<br>默认参数是 True 或者 False。<br><code>foo()</code><br>Returns <code>值</code>."));
        assert parts.stream().map(DocHtml.Part::text).toList().equals(List.of(
                "Returns #True#.".replace('#', (char)96), "Returns #None#.".replace('#', (char)96),
                "Deprecated.", "Returns a new tensor.", "Use it carefully.", "Returns #值#.".replace('#', (char)96))) : parts;
        assert DocHtml.paragraphs(html("仅中文。<br>Returns ≤ 2.<br><code>Return the tensor.</code>")).isEmpty();
        System.out.println("PASS: short descriptions, inline identifiers, mixed languages and excluded code");

        var attempts = new AtomicInteger();
        var engine = new Translator((input, check) -> attempts.incrementAndGet() == 1
                ? Ollama.decode("{\"response\":\"{\\\"zh\\\":\\\"English only\\\"}\"}") : "已翻译");
        String both = html("Returns <code>True</code>.<br>Returns a tensor.");
        var pages = new ArrayList<String>();
        engine.update(both, OK, pages::add);
        assert pages.getLast().contains("未获得中文译文") && pages.getLast().contains("已翻译")
                && pages.getLast().contains("Returns <code>True</code>.");
        engine.update(both, OK, pages::add);
        assert attempts.get() == 3 && !pages.getLast().contains("未获得中文译文");
        System.out.println("PASS: English-only result shows a retry hint, continues and is never cached");

        var path = dir.resolve("recover.sqlite");
        Files.writeString(path, "not a sqlite database with a valid header");
        var db = new SqliteCache(path, "test", 3);
        assert db.read(List.of("x")).isEmpty() && db.failed();
        assert Files.readString(path).startsWith("not a sqlite");
        assert db.clear() && !db.failed() : db.clearError();
        db.put("x", "可用");
        assert "可用".equals(new SqliteCache(path, "test", 3).read(List.of("x")).get("x"));
        try (var conn = new JDBC4Connection("jdbc:sqlite:" + path, path.toString(), new Properties());
             var sql = conn.createStatement()) {
            sql.execute("BEGIN EXCLUSIVE");
            assert !db.clear() && db.clearError().contains("正在使用") : db.clearError();
            sql.execute("ROLLBACK");
        }
        assert "可用".equals(db.read(List.of("x")).get("x"));
        assert !new SqliteCache(dir, "test", 1).clear() && Files.isDirectory(dir);
        System.out.println("PASS: explicit clear repairs corrupt cache, locked database and directories stay intact");
    }

    private static void shareRequests() throws Exception {
        var calls = new AtomicInteger();
        var started = new CountDownLatch(1);
        var joined = new CountDownLatch(3);
        var finish = new CountDownLatch(1);
        var closed = new AtomicBoolean();
        var translator = new Translator((input, check) -> {
            calls.incrementAndGet();
            started.countDown();
            if (!finish.await(5, TimeUnit.SECONDS)) throw new AssertionError("Worker timeout");
            return "共享译文";
        });
        try (var pool = Executors.newFixedThreadPool(4)) {
            try {
                Future<?> first = pool.submit(() -> translator.update(PAGE, () -> {
                    if (closed.get()) throw new CancellationException();
                }, page -> {}));
                assert started.await(3, TimeUnit.SECONDS);
                var others = new ArrayList<Future<String>>();
                for (int n = 0; n < 3; n++) {
                    others.add(pool.submit(() -> {
                        var status = new AtomicBoolean();
                        var page = new AtomicReference<String>();
                        translator.update(PAGE, () -> {
                            if (status.compareAndSet(true, false)) joined.countDown();
                        }, s -> {
                            status.set(s.contains("正在用本机"));
                            page.set(s);
                        });
                        return page.get();
                    }));
                }
                assert joined.await(3, TimeUnit.SECONDS);
                closed.set(true);
                try {
                    first.get(2, TimeUnit.SECONDS);
                    throw new AssertionError("First popup did not cancel");
                } catch (ExecutionException e) { assert e.getCause() instanceof CancellationException; }
                finish.countDown();
                for (var future : others) assert future.get(3, TimeUnit.SECONDS).contains("共享译文");
                translator.update(PAGE, OK, s -> { assert s.contains("共享译文"); });
                assert calls.get() == 1 : calls;
            } finally { finish.countDown(); }
        }
        System.out.println("PASS: 4 overlapping cold lookups, first cancelled, 3 results + warm hit, 1 model call");
    }

    private static void cancelAndClear() throws Exception {
        for (boolean clear : List.of(false, true)) {
            var calls = new AtomicInteger();
            var started = new CountDownLatch(1);
            var stopped = new CountDownLatch(1);
            var closed = new AtomicBoolean();
            var t = new Translator((input, check) -> {
                if (calls.incrementAndGet() > 1) return "新译文";
                started.countDown();
                try { Thread.sleep(4000); return "旧译文"; }
                finally { stopped.countDown(); }
            });
            try (var pool = Executors.newSingleThreadExecutor()) {
                var first = pool.submit(() -> t.update(PAGE, () -> {
                    if (closed.get()) throw new CancellationException();
                }, s -> {}));
                assert started.await(3, TimeUnit.SECONDS);
                if (clear) { assert t.clear(); } else { closed.set(true); }
                assert stopped.await(2, TimeUnit.SECONDS);
                try {
                    first.get(2, TimeUnit.SECONDS);
                    throw new AssertionError("Expected cancellation");
                } catch (ExecutionException e) { assert e.getCause() instanceof CancellationException; }
                var pages = new ArrayList<String>();
                t.update(PAGE, OK, pages::add);
                assert calls.get() == 2 && pages.getLast().contains("新译文");
            }
        }
        System.out.println("PASS: last viewer closing or clearing cache cancels work, later requests retry");
    }
}
