package local.hoverzh;

import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.regex.Pattern;

final class Translator {
    @FunctionalInterface interface Engine {
        String translate(String prose, Runnable check) throws IOException, InterruptedException;
    }

    private static final Pattern HAN = Pattern.compile("\\p{IsHan}");
    private final Engine engine;
    final SqliteCache disk;
    private volatile boolean persistent;
    private volatile boolean offline;
    private volatile long generation;
    // Guarded by this. Each popup checks its own cancellation context, never another popup's.
    private final Map<String, Request> pending = new HashMap<>();

    private static final class Request {
        final FutureTask<String> task;
        int viewers;
        Request(FutureTask<String> task) { this.task = task; }
    }
    private final Map<String,String> memory = Collections.synchronizedMap(
            new LinkedHashMap<>(64, .75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, String> entry) {
                    return size() > 512;
                }
            });

    Translator(Engine engine) { this(engine, null); }

    Translator(Engine engine, SqliteCache disk) {
        this.engine = engine;
        this.disk = disk;
        persistent = disk != null;
    }

    void configure(boolean persist, boolean offline) {
        this.persistent = persist && disk != null;
        this.offline = offline;
    }

    static boolean usable(String text) {
        return text != null && text.length() <= 5000 && HAN.matcher(text).find() && !text.contains("<think>");
    }

    synchronized boolean clear() {
        generation++;
        pending.values().forEach(request -> request.task.cancel(true));
        pending.clear();
        memory.clear();
        return disk == null || disk.clear();
    }

    private synchronized boolean inProgress(String input) { return pending.containsKey(input); }

    private String translateOnce(long version, String input, Runnable check) throws IOException, InterruptedException {
        Request request;
        synchronized (this) {
            if (version != generation || offline) throw new CancellationException();
            String hit = memory.get(input);
            if (hit != null) return hit;
            request = pending.get(input);
            if (request == null) {
                request = new Request(new FutureTask<>(() -> engine.translate(input, () -> {
                    if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                })));
                Thread.ofVirtual().name("HoverZH translation").inheritInheritableThreadLocals(false).start(request.task);
                pending.put(input, request);
            }
            request.viewers++;
        }
        try {
            while (true) {
                check.run();
                try {
                    String result = request.task.get(40, TimeUnit.MILLISECONDS);
                    check.run();
                    synchronized (this) {
                        if (generation != version) throw new CancellationException();
                        if (usable(result) && !memory.containsKey(input)) {
                            memory.put(input, result);
                            if (persistent) disk.put(input, result);
                        }
                    }
                    return result;
                } catch (TimeoutException waiting) {
                    // The network timeout belongs to Ollama. Poll only for this viewer closing.
                }
            }
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) throw io;
            if (e.getCause() instanceof InterruptedException) throw new CancellationException();
            if (e.getCause() instanceof RuntimeException runtime) throw runtime;
            if (e.getCause() instanceof Error error) throw error;
            throw new IOException(e.getCause());
        } finally {
            synchronized (this) {
                if (--request.viewers == 0) {
                    pending.remove(input, request);
                    request.task.cancel(true);
                }
            }
        }
    }

    void update(String html, Runnable check, Consumer<String> show) {
        update(html, null, check, show);
    }

    void update(String html, TorchBook card, Runnable check, Consumer<String> show) {
        check.run();
        long version = generation;
        var parts = DocHtml.paragraphs(html);
        if (parts.isEmpty()) return;
        if (card != null && card.matches(parts.getFirst().text())) parts.removeFirst();
        if (parts.isEmpty()) return;

        var results = new ArrayList<>(Collections.nCopies(parts.size(), ""));
        var missing = new LinkedHashSet<String>();
        for (var part : parts) if (!memory.containsKey(part.text())) missing.add(part.text());
        if (persistent && !missing.isEmpty()) {
            var hits = disk.read(missing);
            synchronized (this) {
                if (version == generation && persistent) memory.putAll(hits);
            }
        }
        check.run();
        int firstMiss = -1;
        for (int i = 0; i < parts.size(); i++) {
            String hit = memory.get(parts.get(i).text());
            if (hit != null) results.set(i, hit);
            else if (firstMiss < 0) firstMiss = i;
        }
        if (firstMiss < 0 || offline) {
            if (results.stream().anyMatch(s -> !s.isEmpty()))
                show.accept(DocHtml.render(html, parts, results, -1, null));
            return;
        }

        int current = firstMiss;
        try {
            if (firstMiss > 0 || card != null || results.stream().anyMatch(s -> !s.isEmpty())) {
                show.accept(DocHtml.render(html, parts, results, -1, null));
            }
            // Joining an existing translation does not start any extra model work.
            if (!inProgress(parts.get(firstMiss).text())) Thread.sleep(120);
            boolean started = false;
            for (; current < parts.size(); current++) {
                check.run();
                if (offline || version != generation) break;
                if (!results.get(current).isEmpty()) continue;
                String text = parts.get(current).text();
                String zh = memory.get(text);
                if (zh == null) {
                    if (!started && card == null && firstMiss == 0)
                        show.accept(DocHtml.render(html, parts, results, current, "正在用本机 Ollama 翻译…"));
                    started = true;
                    zh = translateOnce(version, text, check);
                    check.run();
                }
                // A null result marks a failed paragraph. Other paragraphs can still succeed.
                results.set(current, usable(zh) ? zh : null);
                if (current + 1 < parts.size()) show.accept(DocHtml.render(html, parts, results, -1, null));
            }
            show.accept(DocHtml.render(html, parts, results, -1, null));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        } catch (IOException e) {
            check.run();
            String message = switch (e) {
                case ConnectException ignored -> "未连接到 Ollama。请启动 Ollama 后重新悬停。";
                case HttpTimeoutException ignored -> "本地翻译超时，重新悬停可重试。";
                case Ollama.ModelMissing ignored -> "未找到本地模型 qwen3:4b，请检查 ollama list。";
                default -> "本地翻译暂不可用，已保留原文。";
            };
            show.accept(DocHtml.render(html, parts, results, current, message));
        }
    }
}
