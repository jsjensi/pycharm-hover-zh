package local.hoverzh;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.options.Configurable;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.concurrency.AppExecutorUtil;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;

public final class HoverSettings implements Configurable {
    private static final String PERSIST = "local.hoverzh.persist";
    private static final String OFFLINE = "local.hoverzh.offline";
    static final Translator TRANSLATOR = createTranslator();

    private static Translator createTranslator() {
        if (ApplicationManager.getApplication() == null) return new Translator(new Ollama());
        Path file = Path.of(PathManager.getSystemPath(), "hoverzh", "translations-v1.sqlite");
        Translator t = new Translator(new Ollama(), new SqliteCache(file, Ollama.cacheNamespace(), SqliteCache.LIMIT));
        var props = PropertiesComponent.getInstance();
        t.configure(props.getBoolean(PERSIST, true), props.getBoolean(OFFLINE, false));
        return t;
    }

    private JBCheckBox persist;
    private JBCheckBox offline;
    @Override public String getDisplayName() { return "Hover 中文文档"; }

    @Override public JComponent createComponent() {
        var panel = new JPanel(new GridLayout(0, 1, 0, 6));
        panel.add(new JBLabel("PyTorch 中文速览随插件提供，始终可用。"));
        offline = new JBCheckBox("只用内置速览和缓存，不请求本机 Ollama");
        persist = new JBCheckBox("使用本地 SQLite 跨重启缓存（最多 4096 条）");
        panel.add(offline);
        panel.add(persist);
        panel.add(new JBLabel("译文以明文保存，可能含项目标识符。关闭缓存不会删除旧记录。"));
        var status = new JBLabel(TRANSLATOR.disk.failed() ? "无法访问 SQLite，暂用内存缓存。" : " ");
        var clear = new JButton("清空内存和磁盘译文");
        clear.addActionListener(event -> {
            clear.setEnabled(false);
            AppExecutorUtil.getAppExecutorService().execute(() -> {
                boolean ok = TRANSLATOR.clear();
                String message = ok ? "已清空译文，内置速览保留。" : TRANSLATOR.disk.clearError();
                SwingUtilities.invokeLater(() -> {
                    status.setText(message);
                    clear.setEnabled(true);
                });
            });
        });
        var line = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        line.add(clear);
        panel.add(line);
        panel.add(status);
        var outer = new JPanel(new BorderLayout());
        outer.add(panel, BorderLayout.NORTH);
        reset();
        return outer;
    }

    @Override public boolean isModified() {
        var props = PropertiesComponent.getInstance();
        return persist.isSelected() != props.getBoolean(PERSIST, true)
                || offline.isSelected() != props.getBoolean(OFFLINE, false);
    }

    @Override public void reset() {
        var props = PropertiesComponent.getInstance();
        persist.setSelected(props.getBoolean(PERSIST, true));
        offline.setSelected(props.getBoolean(OFFLINE, false));
    }

    @Override public void apply() {
        var props = PropertiesComponent.getInstance();
        props.setValue(PERSIST, persist.isSelected(), true);
        props.setValue(OFFLINE, offline.isSelected(), false);
        TRANSLATOR.configure(persist.isSelected(), offline.isSelected());
    }

    @Override public void disposeUIResources() { persist = null; offline = null; }
}
