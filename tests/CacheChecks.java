package local.hoverzh;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

public final class CacheChecks {
    private static final Runnable OK = () -> {};
    private static final String FIRST = "Asserts that #actual# and #expected# are close.".replace('#', (char)96);
    private static final String NEXT = "Return the next image.";
    private static final String SAMPLE = "<div class='content'><p>" + FIRST + "</p></div>";

    static void run(Path dir) throws Exception {
        var card = TorchBook.find("torch.testing._comparison.assert_close", "assert_close", null);
        assert TorchBook.size() == 147;
        assert card != null && card.matches(FIRST);
        assert card.equals(TorchBook.find(null, "assert_close", FIRST + "\n\nNext section."));
        assert TorchBook.find("other.assert_close", "assert_close", "Assert network is closed.") == null;
        assert TorchBook.find("torch._C._VariableFunctionsClass.mean", null, null).api().equals("torch.mean");
        assert TorchBook.find("torch._C.TensorBase.view", null, null).api().equals("torch.Tensor.view");
        assert TorchBook.find("torch.Tensor.reshape", null, null).api().equals("torch.reshape");
        assert TorchBook.find("torch.nn.modules.linear.Linear", null, null).api().equals("torch.nn.Linear");
        assert TorchBook.find("torch.optim.Adam.step", null, null) == null;
        assert TorchBook.find("torch.optim.Optimizer.zero_grad", null, null) != null;
        assert TorchBook.find("torch.optim.adamw.AdamW", null, null) != null;
        assert TorchBook.find(null, "eval", "Set the module in evaluation mode.") != null;
        assert TorchBook.find(null, "add", "add(input, other) -> Tensor\n\nAdds :attr:`other`, scaled by :attr:`alpha`, to :attr:`input`.") != null;
        var noRequest = new Translator((input, check) -> { throw new AssertionError(input); });
        String firstPage = card.insert(SAMPLE);
        assert firstPage.contains("指定容差") && firstPage.contains(FIRST);
        noRequest.update(firstPage, card, OK, page -> {throw new AssertionError("Unexpected update");});
        noRequest.configure(false, true);
        noRequest.update(SAMPLE, OK, page -> { throw new AssertionError("No model in offline mode"); });
        System.out.println("PASS: 147 API cards, alias/first-paragraph matching, same-name isolation and zero-call overview");

        Path file = dir.resolve("test.sqlite");
        SqliteCache disk = new SqliteCache(file, "engine-v1", 3);
        AtomicInteger count = new AtomicInteger();
        var t = new Translator((input, check) -> {count.incrementAndGet(); return "已翻译";}, disk);
        t.update(SAMPLE, OK, page -> {});
        assert !disk.failed() && Files.exists(file) && count.get() == 1;
        assert !new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.ISO_8859_1).contains(FIRST);
        var second = new Translator((input, check) -> {throw new java.net.ConnectException();},
                new SqliteCache(file, "engine-v1", 3));
        var shown = new ArrayList<String>();
        second.update(SAMPLE, OK, shown::add);
        assert shown.size() == 1 && shown.getLast().contains("已翻译");
        second.update(SAMPLE.replace(FIRST, NEXT), OK, shown::add);
        assert shown.getLast().contains("启动 Ollama") && !shown.getLast().contains("已翻译");
        assert new SqliteCache(file, "engine-v2", 3).read(List.of(FIRST)).isEmpty();
        assert disk.read(List.of(NEXT)).isEmpty();
        second.update(SAMPLE.replace("<p>", "<p>First missing paragraph.</p><p>"), OK, shown::add);
        assert shown.getLast().contains("已翻译") && shown.getLast().contains("启动 Ollama");
        for (String s : List.of("A","B","C")) disk.put(s, "译文");
        assert disk.read(List.of(FIRST, "A", "B", "C")).size() == 3;
        assert disk.read(List.of(FIRST)).isEmpty();
        disk.put("D", "English only");
        assert disk.read(List.of("D")).isEmpty();
        assert second.clear();
        assert disk.read(List.of("A", "B", "C")).isEmpty();
        second.update(SAMPLE, OK, shown::add);
        assert shown.getLast().contains("启动 Ollama");
        t.configure(false, false);
        t.update(SAMPLE.replace(FIRST, NEXT), OK, page -> {});
        assert disk.read(List.of(NEXT)).isEmpty();
        Files.writeString(file, "a broken cache");
        var fallback = new Translator((input, check) -> "仍有译文", disk);
        fallback.update(SAMPLE, OK, shown::add);
        assert shown.getLast().contains("仍有译文") && disk.failed();
        System.out.println("PASS: disk reuse, changed content/model, partial hits, eviction, clear, opt-out, bad database fallback");

        long[] times = new long[1000];
        for(int i = 0; i < times.length; i++) {
            long start = System.nanoTime();
            var entry = TorchBook.find("torch.testing._comparison.assert_close", "assert_close", FIRST);
            String html = entry.insert(SAMPLE);
            times[i] = System.nanoTime() - start;
            if (!html.contains("指定容差")) throw new AssertionError();
        }
        java.util.Arrays.sort(times);
        System.out.printf(Locale.ROOT,"1000 overview lookups + HTML insertions (no IDE): median=%.3f ms p95=%.3f ms%n",
                times[499]/1e6, times[949]/1e6);
    }
}
