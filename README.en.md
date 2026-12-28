# HoverZH for PyCharm

Read simplified Chinese explanations inside PyCharm's native Quick Documentation popup. Hover over a Python class or function, or press **Ctrl+Q**. HoverZH keeps the original signature, English text, code examples and links.

[Download the 1.1.1 preview](https://github.com/jsjensi/pycharm-hover-zh/releases/download/v1.1.1-beta.1/HoverZH-1.1.1.zip) · [中文](README.md) · [Validation](VALIDATION.md) · [Issues](https://github.com/jsjensi/pycharm-hover-zh/issues)

## Install

1. Download **HoverZH-1.1.1.zip** from GitHub Releases. Keep the ZIP intact. The automatic source archives are for development.
2. Open **Settings → Plugins → ⚙ → Install Plugin from Disk**. Select the ZIP and restart if prompted. Tested on Windows 11 with PyCharm 2026.1.2. The plugin targets platform 261 only.
3. Try [torch_demo.py](torch_demo.py) in a project with PyTorch installed. Hover over `torch.testing.assert_close` to see an explanation of the tolerance formula. There is no need to run the script.
4. For on-demand paragraph translation, start [Ollama](https://ollama.com/) locally and install the model with `ollama pull qwen3:4b`. Try [hover_demo.py](hover_demo.py) without PyTorch. To skip model requests, select the first checkbox under **Settings → Tools → Hover 中文文档**.

## What runs locally

- 147 built-in PyTorch summaries work without a model. They cover common uses, not entire API reference pages. Resolution depends on the PyTorch version and available source or stub information.
- The plugin sends uncached text to `http://127.0.0.1:11434/api/generate` for CPU inference. Concurrent popups requesting the same paragraph share a single translation. Cold model startup and new paragraphs can still take time.
- The plugin retains 512 recent translations in memory and, by default, up to 4,096 in a SQLite file under the IDE system directory. Translations are stored **in plain text** and may contain project identifiers. For sensitive projects, disable persistent caching, apply your settings and clear the existing cache.
- Version 1.1.1 also addresses incorrect PyTorch cards, short and mixed-language descriptions, manual recovery of corrupt caches, and missing feedback when a model returns English.

## Build and test

Use PowerShell, a JDK with Java 21 support and a local PyCharm 2026.1.x installation. The build verifies the bundled SQLite JDBC dependency before use.

```powershell
$env:PYCHARM_HOME = 'C:\Program Files\JetBrains\PyCharm 2026.1'
.\build.ps1 -Test
.\tests\ide-check.ps1
```

The build writes the installable ZIP to `dist/`. The headless IDE check uses two isolated PyCharm processes with a shared test database and a mock HTTP service. Pass `-Live` to either script to use a local model. Use `-TorchPython` with a Python executable containing PyTorch to verify the real API names and docstrings.

Contributions are welcome. Include the IDE build number and a minimal public example in bug reports. Please omit private project files and translation caches.

[MIT license](LICENSE) · [Third-party notices](THIRD_PARTY.md)
