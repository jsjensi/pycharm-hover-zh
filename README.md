# HoverZH · Hover 中文文档

在 PyCharm 中把鼠标悬停在 Python 函数或类上，直接在原生快速文档里阅读中文说明。英文原文、参数、代码示例和链接仍然保留。

**[下载 HoverZH 1.1.1 测试版](https://github.com/jsjensi/pycharm-hover-zh/releases/download/v1.1.1-beta.1/HoverZH-1.1.1.zip)** · [验证结果](VALIDATION.md) · [English](README.en.md) · [反馈问题](https://github.com/jsjensi/pycharm-hover-zh/issues)

已测试 Windows 11 和 PyCharm 2026.1.2。插件声明兼容 2026.1.x（平台 261），暂未上架插件市场。

例如在 `torch.testing.assert_close(actual, expected)` 上悬停，无需启动模型即可看到下面的说明。

> **速览**　断言 `actual` 与 `expected` 在指定容差内数值接近。对有限实数，允许误差为 `atol + rtol * abs(expected)`。

## 安装或升级

1. 从 [GitHub Releases](https://github.com/jsjensi/pycharm-hover-zh/releases) 下载 `HoverZH-1.1.1.zip`，不要解压。请选插件安装包，避免误选 GitHub 自动生成的源码压缩包。
2. 在 PyCharm 按 **Ctrl+Alt+S**，选择 **插件 → 齿轮 → 从磁盘安装插件**，选中上面的 ZIP。新旧版本使用同一个插件 ID，按 IDE 提示更新或重启即可。
3. 在已配置 PyTorch 的项目中打开 [torch_demo.py](torch_demo.py)，悬停在 `torch.testing.assert_close`、`torch.flatten` 或 `nn.Conv2d` 上。无需运行示例。也可以把光标移到函数名上按 **Ctrl+Q**。
4. 需要翻译其他段落时，启动本机 [Ollama](https://ollama.com/)。可以从开始菜单启动，也可以运行 [start-ollama.cmd](start-ollama.cmd)。通过 `ollama list` 检查模型，缺少时执行 `ollama pull qwen3:4b`。仅需内置速览时，请在插件设置中勾选「只用内置速览和缓存」。

如果没有弹窗，在 **设置 → 编辑器 → 代码编辑 → 快速文档** 勾选 **悬停时显示快速文档**。同时安装其他文档翻译插件时，建议只启用一个自动翻译功能，以免多个插件同时处理弹窗。

## 速度和工作方式

| 悬停时看到的内容 | 来源 | 是否需要启动 Ollama |
| --- | --- | --- |
| 签名下的「速览」 | [147 条内置 PyTorch 简介](resources/hoverzh/torch-zh.tsv)，随首屏显示 | 不需要 |
| 段落前的「译」 | 进程内最近 512 条译文，或最多 4096 条本机 SQLite 缓存 | 命中时不需要 |
| 未缓存的英文段落 | 本机 `qwen3:4b` 逐段翻译，保留英文对照 | 需要 |

**速览覆盖常用 API 的核心用途。** 例如 `assert_close` 会说明容差与允许误差，完整参数说明和示例仍保留在原文中。长文档中未缓存的段落可能继续调用模型。若只想看速览和已有译文，可在设置中勾选第一项。

优先依据 PyCharm 解析出的限定名识别 API。缺少模块名时，需有 PyTorch 文件来源、函数名和文档摘要共同匹配。依据 PyTorch 2.10.0 CPU 版验证，其他版本的路径、重载和格式可能影响命中。参考 [PyTorch 函数](https://docs.pytorch.org/docs/2.10/torch.html)、[神经网络](https://docs.pytorch.org/docs/2.10/nn.html) 和 [测试工具](https://docs.pytorch.org/docs/2.10/testing.html)。

### 1.1.1 的改进

- 多个弹窗同时请求相同的英文段落时共享一次推理。关闭最后一个弹窗后才取消任务。该优化减少重复计算，首次翻译陌生段落仍需等待模型。
- 修复同名且首句相同的普通函数被误识别为 PyTorch 函数的问题。
- 支持 `Returns True.`、`Deprecated.` 等短句，提取中英文混合段落里的英文说明。
- 缓存损坏时可通过主动清空重建。数据库被占用时保留数据并提示稍后重试。
- 模型只返回英文时显示重试提示，继续翻译后续段落。

## 隐私、设置和回退

在 **设置 → 工具 → Hover 中文文档** 中可以调整以下选项。

- **只用内置速览和缓存**。开启后，新打开的文档不会请求 Ollama。未命中的内容显示原文。
- **使用本地 SQLite 跨重启缓存**。默认开启。关闭后只用内存，旧的数据库内容保留。
- **清空内存和磁盘译文**。立即清空两级缓存，内置速览保留。如果项目包含敏感文档，可关闭持久化、应用设置，再清空历史译文。

数据库位于 PyCharm 系统缓存目录的 `hoverzh/translations-v1.sqlite`，与学习项目分开。键为目标语言、模型、翻译提示和段落内容组成的 SHA-256 摘要。**译文以明文保存，可能包含项目中的标识符和技术信息。** 原始英文段落不单独存储。段落内容变化后重新翻译。相同模型标签下更换模型文件后，建议手动清空。若 SQLite 无法使用，插件退回内存缓存。IDE 清除系统缓存后可能需要重新翻译。

默认只向 `http://127.0.0.1:11434/api/generate` 发送提示词和待译段落，关闭代理与重定向。使用 CPU 推理，首次启动可能需要等待。保留函数签名、已有中文、代码块及原始链接。只处理最多 80 个可翻译片段，HTML 大于 512000 字符时跳过动态翻译。模型断开或超时时仍显示原文。技术细节以原文为准。

如需停用，可在插件管理中禁用或卸载。要同时删除磁盘译文，请先在插件设置里清空。

## 构建和测试

需要 JDK 21 的 `javac` 和 `jar`，以及 PyCharm 2026.1.x 的本机 SDK。其他机器可通过 `-IdeHome` 指定其安装目录。脚本会校验 [SQLite JDBC 3.51.3.0](https://central.sonatype.com/artifact/org.xerial/sqlite-jdbc/3.51.3.0) 的 SHA-256。该依赖的许可证随 JAR 内的 `META-INF/maven/org.xerial/sqlite-jdbc/` 一起分发。

```powershell
# 将路径改为本机含 build.txt 的 PyCharm 安装目录，也可以给脚本传入 -IdeHome。
$env:PYCHARM_HOME = 'C:\Program Files\JetBrains\PyCharm 2026.1'

# 在插件根目录中执行。离线单测不依赖 PyTorch 和 Ollama。
.\build.ps1 -Test

# 可选。用已安装 PyTorch 2.10.0 的解释器交叉验证真实文档。
.\build.ps1 -Test -TorchPython (Get-Command python).Source

# 两个独立的无界面 PyCharm 进程共享同一隔离缓存，用回环模拟服务统计请求。
.\tests\ide-check.ps1

# 可选。确认本机模型已启动后验证真实翻译。
.\build.ps1 -Live
.\tests\ide-check.ps1 -Live
```

测试使用 `build/` 下独立的配置、插件和缓存目录。真实文档样本、测试启动器和模拟服务均不进入发布 ZIP。若维护词条，先更新 `resources/hoverzh/torch-zh.tsv`，再在指定 PyTorch 解释器运行 `python tests/check_torch.py --write` 重建匹配表。

成功后在 `dist/` 中取得安装包。请参阅 [验证报告](VALIDATION.md) 和 [不依赖 PyTorch 的示例](hover_demo.py)。插件使用当前平台的文档实现类，升级到新的 PyCharm 平台版本需重新测试。

## 参与贡献

欢迎提交 Issue 或 Pull Request。请附上 PyCharm 构建号、插件版本、可公开的最小示例、预期和实际结果。请移除项目私有代码和本地缓存。修改翻译行为时请补充回归测试。

项目代码采用 [MIT 许可证](LICENSE)。随包分发的依赖见 [第三方说明](THIRD_PARTY.md)。
