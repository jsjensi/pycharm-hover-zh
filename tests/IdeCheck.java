package local.hoverzh.test;

import com.intellij.lang.documentation.ide.IdeDocumentationTargetProvider;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ApplicationStarter;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.platform.backend.documentation.DocumentationData;
import com.intellij.platform.backend.documentation.DocumentationTarget;
import com.intellij.platform.backend.documentation.impl.ImplKt;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFileFactory;
import com.jetbrains.python.PythonLanguage;
import kotlin.Unit;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.BuildersKt;
import com.sun.net.httpserver.HttpServer;
import local.hoverzh.HoverSettings;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Loaded ONLY by the sandbox runner. Not packed into the distributed plugin. */
public final class IdeCheck implements ApplicationStarter {
    @Override public int getRequiredModality() { return NOT_IN_EDT; }

    @Override public void main(List<String> args) {
        int code = 1;
        String phase = System.getProperty("hoverzh.phase");
        HttpServer stub = null;
        try {
            AtomicInteger requests = new AtomicInteger();
            if (!"live".equals(phase)) {
                stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                System.setProperty("hoverzh.ollama.port", String.valueOf(stub.getAddress().getPort()));
                stub.createContext("/api/generate", exchange -> {
                    requests.incrementAndGet();
                    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    String zh = body.contains("next batch") ? "返回下一批图像" : "按批次加载图像";
                    byte[] data = ("{\"response\":\"{\\\"zh\\\":\\\"" + zh + "\\\"}\"}").getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, data.length);
                    exchange.getResponseBody().write(data);
                    exchange.close();
                });
                stub.start();
            }
            test();
            if (stub != null && requests.get() != ("write".equals(phase) ? 2 : 0))
                throw new AssertionError("Unexpected request count " + requests);
            System.out.println("PHASE " + phase + " stub calls=" + requests);
            System.out.println("PASS: real Python PSI, documentation targets, pointers and background updates");
            code = 0;
        } catch (Throwable t) {
            t.printStackTrace();
        }
        if (stub != null) stub.stop(0);
        System.exit(code);
    }

    private static void test() {
        var app = ApplicationManager.getApplication();
        app.invokeAndWait(() -> {
            var page = new HoverSettings();
            if (page.createComponent() == null || page.isModified()) throw new AssertionError("Preferences");
            page.disposeUIResources();
        });
        var project = ProjectManager.getInstance().createProject("HoverCheck",
                System.getProperty("idea.system.path") + "/sample");
        if (project == null) throw new AssertionError("Can't create sample project");
        String source = """
                def assert_close(actual, expected):
                    '''Asserts that `actual` and `expected` are close.'''
                    pass

                class BatchLoader:
                    '''Loads batches of images.'''
                    def load_batch(self):
                        '''Return the next batch of images.'''
                        pass

                class Linear:
                    '''Applies an affine linear transformation to the incoming data: :math:`y = xA^T + b`.'''
                    pass

                def add(input, other):
                    '''add(input, other, *, alpha=1, out=None) -> Tensor

                    Adds :attr:`other`, scaled by :attr:`alpha`, to :attr:`input`.
                    '''
                    pass

                assert_close(1, 1)
                Linear()
                add(1, 1)
                BatchLoader().load_batch()
                """;
        checkFile(project, source, "torch.pyi", true);
        checkFile(project, source, "sample.py", false);
    }

    private static void checkFile(com.intellij.openapi.project.Project project, String source,
                                  String fileName, boolean torch) {
        var app = ApplicationManager.getApplication();
        var file = ReadAction.compute(() -> PsiFileFactory.getInstance(project).createFileFromText(
                fileName, PythonLanguage.getInstance(), source));
        var document = ReadAction.compute(() -> PsiDocumentManager.getInstance(project).getDocument(file));
        var factory = EditorFactory.getInstance();
        var ref = new AtomicReference<Editor>();
        app.invokeAndWait(() -> ref.set(factory.createEditor(document, project)));
        try {
            var symbols = torch ? List.of("assert_close", "Linear", "add", "assert_close")
                                : List.of("BatchLoader", "load_batch", "assert_close", "Linear", "add");
            for (var symbol : symbols) {
                int offset = source.lastIndexOf(symbol) + 1;
                var pointer = ReadAction.compute(() -> {
                    List<? extends DocumentationTarget> targets = IdeDocumentationTargetProvider.getInstance(project)
                            .documentationTargets(ref.get(), file, offset);
                    System.out.println("HOVER " + symbol + ": " + targets);
                    System.out.println("DOCSTRING: " + ((com.jetbrains.python.psi.PyDocStringOwner)
                            file.findElementAt(source.indexOf(symbol)).getParent()).getDocStringValue());
                    if (targets.isEmpty() || !targets.getFirst().getClass().getName().startsWith("local.hoverzh."))
                        throw new AssertionError("Missing plugin target for " + symbol);
                    targets.getFirst().computePresentation();
                    return targets.getFirst().createPointer();
                });
                long begin = System.nanoTime();
                DocumentationData result = ImplKt.computeDocumentationBlocking(pointer);
                if (result == null) throw new AssertionError("No original documentation");
                String html = result.getContent$intellij_platform_lang_impl().getHtml();
                System.out.println("FIRST_PAGE " + symbol + " ms=" + (System.nanoTime()-begin)/1e6);
                String intro = switch (symbol) {
                    case "assert_close" -> "指定容差";
                    case "Linear" -> "线性变换";
                    case "add" -> "逐元素计算";
                    default -> null;
                };
                boolean card = intro != null;
                if (!torch && card) {
                    if (html.contains("hoverzh-summary")) throw new AssertionError("False PyTorch card: " + symbol);
                    System.out.println("PASS: no card for copied docstring in " + fileName + " (" + symbol + ")");
                    continue;
                }
                if (card ? !html.contains(intro) : html.contains("hoverzh-summary"))
                    throw new AssertionError("Wrong first page: " + symbol);
                System.out.println("ORIGINAL: " + html);
                var last = new AtomicReference<String>(html);
                BuildersKt.<Unit>runBlocking(EmptyCoroutineContext.INSTANCE, (scope, finish) ->
                        result.getUpdates$intellij_platform_lang_impl().collect((page, next) -> {
                            last.set(page.getHtml());
                            return Unit.INSTANCE;
                        }, finish));
                System.out.println("UPDATED: " + last.get());
                String expected = card ? intro : Boolean.getBoolean("hoverzh.live") ? "<b>译</b>"
                        : symbol.equals("BatchLoader") ? "按批次加载图像" : "返回下一批图像";
                System.out.println("COMPLETE " + symbol + " ms=" + (System.nanoTime()-begin)/1e6);
                if (last.get() == null || !last.get().contains(expected) || !last.get().contains(symbol))
                    throw new AssertionError("Missing " + expected + " or " + symbol);
            }
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        } finally {
            app.invokeAndWait(() -> factory.releaseEditor(ref.get()));
        }
    }
}
