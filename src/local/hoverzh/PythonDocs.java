package local.hoverzh;

import com.intellij.lang.documentation.psi.PsiElementDocumentationTarget;
import com.intellij.lang.documentation.psi.PsiDocumentationLinkHandler;
import com.intellij.model.Pointer;
import com.intellij.openapi.progress.CoroutinesKt;
import com.intellij.platform.backend.documentation.*;
import com.intellij.platform.backend.presentation.TargetPresentation;
import com.intellij.pom.Navigatable;
import com.intellij.psi.PsiElement;
import com.jetbrains.python.psi.PyClass;
import com.jetbrains.python.psi.PyDocStringOwner;
import com.jetbrains.python.psi.PyFunction;
import com.jetbrains.python.psi.PyQualifiedNameOwner;
import kotlin.Unit;
import kotlinx.coroutines.CoroutineScopeKt;
import kotlinx.coroutines.Dispatchers;
import kotlinx.coroutines.channels.ChannelsKt;
import kotlinx.coroutines.flow.Flow;
import kotlinx.coroutines.flow.FlowKt;

/** Platform-specific bridge. All translation and HTML handling is independent of PSI. */
public final class PythonDocs implements PsiDocumentationTargetProvider {

    @Override
    public DocumentationTarget documentationTarget(PsiElement element, PsiElement original) {
        if (!(element instanceof PyFunction || element instanceof PyClass)) return null;
        return new Target(new PsiElementDocumentationTarget(element.getProject(), element, original));
    }

    public static final class Links implements DocumentationLinkHandler {
        @Override public LinkResolveResult resolveLink(DocumentationTarget target, String url) {
            if (!(target instanceof Target wrapped)) return null;
            return new PsiDocumentationLinkHandler().resolveLink(wrapped.delegate(), url);
        }
    }

    private record Target(DocumentationTarget delegate) implements DocumentationTarget {
        @Override public Pointer<? extends DocumentationTarget> createPointer() {
            return Pointer.delegatingPointer(delegate.createPointer(), Target.class, Target::new);
        }

        @Override public TargetPresentation computePresentation() { return delegate.computePresentation(); }
        @Override public Navigatable getNavigatable() { return delegate.getNavigatable(); }
        @Override public String computeDocumentationHint() { return delegate.computeDocumentationHint(); }

        @Override public DocumentationResult computeDocumentation() {
            DocumentationResult result = delegate.computeDocumentation();
            String raw = null;
            TorchBook book = null;
            if (delegate instanceof PsiElementDocumentationTarget psi
                    && psi.getTargetElement() instanceof PyDocStringOwner owner) {
                raw = owner.getDocStringValue();
                if (owner instanceof PyQualifiedNameOwner named) {
                    String qualified = named.getQualifiedName();
                    // A scratch file can provide only a short name. A copied docstring
                    // is not proof of a PyTorch origin, even if its fingerprint matches.
                    if ((qualified != null && qualified.startsWith("torch.")) || torchFile(owner))
                        book = TorchBook.find(qualified, named.getName(), raw);
                }
            }
            final TorchBook card = book;
            if (result == null && card != null) {
                return DocumentationResult.documentation(card.insert(
                        "<div class=\"definition\"><pre>" + card.api() + "</pre></div>"));
            }
            if (result instanceof DocumentationResult.Documentation ready) {
                // A project without a configured formatter may get only a signature.
                // Read the summary now, while still inside the IDE's read action.
                if (ready instanceof DocumentationData data
                        && !html(data).contains("class=\"content\"")
                        && !html(data).contains("class='content'")) {
                    ready = data.html(DocHtml.addSummary(html(data), raw));
                }
                return bilingual(ready, card);
            }
            if (result instanceof AsyncDocumentation async) {
                // Some libraries supply a documentation URL. Wait for the original provider
                // outside the read action, respecting the IDE's cancellation context.
                return DocumentationResult.asyncDocumentation(() -> {
                    DocumentationResult.Documentation ready = CoroutinesKt.runBlockingCancellable(
                            (scope, continuation) -> async.getSupplier().invoke(continuation));
                    return bilingual(ready, card);
                });
            }
            return result;
        }
    }

    private static boolean torchFile(PsiElement owner) {
        var file = owner.getContainingFile();
        if (file == null) return false;
        var original = file.getOriginalFile();
        var virtual = original.getVirtualFile();
        String name = original.getName();
        return name.equals("torch.pyi") || name.equals("torch.py")
                || (virtual != null && virtual.getPath().replace('\\', '/').contains("/torch/"));
    }

    static DocumentationResult.Documentation bilingual(DocumentationResult.Documentation original) {
        return bilingual(original, null);
    }

    private static DocumentationResult.Documentation bilingual(DocumentationResult.Documentation original, TorchBook card) {
        if (!(original instanceof DocumentationData doc)
                || doc.getUpdates$intellij_platform_lang_impl() != FlowKt.<DocumentationContentData>emptyFlow())
            return original;
        var first = card == null ? doc : (DocumentationData) doc.html(card.insert(html(doc)));
        return first.updates(updates(first, HoverSettings.TRANSLATOR, card));
    }

    private static String html(DocumentationData doc) {
        return doc.getContent$intellij_platform_lang_impl().getHtml();
    }

    static Flow<DocumentationContent> updates(DocumentationData doc, Translator translator) {
        return updates(doc, translator, null);
    }

    private static Flow<DocumentationContent> updates(DocumentationData doc, Translator translator, TorchBook card) {
        // The coroutine belongs to this page. Check its job during the HTTP request
        // so dismissing the popup cancels work even when there is no progress indicator.
        Flow<DocumentationContent> pages = FlowKt.channelFlow((scope, continuation) -> {
            translator.update(html(doc), card, () -> CoroutineScopeKt.ensureActive(scope), updated -> {
                // Keep the image resolver, definition details and link target.
                var page = ((DocumentationData) doc.html(updated)).getContent$intellij_platform_lang_impl();
                ChannelsKt.trySendBlocking(scope, page);
            });
            return Unit.INSTANCE;
        });
        return FlowKt.flowOn(FlowKt.conflate(pages), Dispatchers.getIO());
    }
}
