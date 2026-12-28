# Hover 中文文档 1.1.1 验证记录

2026-12-28 在 Windows 11、PyCharm 2026.1.2（PY-261.24374.152）、PyTorch 2.10.0+cpu 上完成验证。[下载本次测试使用的安装包](https://github.com/jsjensi/pycharm-hover-zh/releases/download/v1.1.1-beta.1/HoverZH-1.1.1.zip)。

SHA-256 为 `FA92148B6887C2DB43D883C2EDF2848DEC192532F78908548FFC8255EFDD9BA7`。

## 本次回归结果

原有 7 组测试和 [6 组新增检查](tests/RegressionChecks.java) 均通过。

| 场景 | 结果 |
| --- | --- |
| 同一段落同时打开两次 | 1.1.0 调用两次，1.1.1 调用一次，两边都能看到译文 |
| 同时打开四次并关闭第一个弹窗 | 模拟模型只收到一次请求，另外三个弹窗均得到结果。最后一个弹窗关闭或清空缓存会取消未完成任务 |
| 普通文件复制同名文档 | 无界面 PyCharm 中，`sample.py` 的 `assert_close`、`Linear`、`add` 均未显示 PyTorch 速览，同内容的 `torch.pyi` 正常显示 |
| 短句和混合语言 | 能提取带行内代码的返回值、弃用提示和中英混排中的英文，跳过纯代码、公式与已有中文 |
| 模拟数据库损坏 | 退回内存，主动清空后可重建并读回；独占锁期间清空失败，原有记录仍在 |
| 模型返回纯英文 | 显示重试提示。后续段落继续翻译，下次只重新请求失败段落 |

全部 147 个内置 API 在本机 PyTorch 可解析。141 份有可用首段文档的样本均通过匹配检查。其余 6 个仍依赖限定名。独立检查还通过本机 Ollama 翻译了三条短文档，含 `actual` 和 `expected` 的例句保留了参数名。

## 1.1.1 无界面 PyCharm 计时

使用 [IdeCheck.java](tests/IdeCheck.java) 调用真实文档接口。前两列为共享同一份缓存的两个独立进程，分别记录到 2 次与 0 次模拟 HTTP 请求。第三列使用单独的新缓存及已预热的本机 Ollama 0.40.25、`qwen3:4b` 和 CPU。

| 观测点（毫秒） | 模拟服务，首次 | 重启命中缓存 | 本机模型 |
| --- | ---: | ---: | ---: |
| 首次打开 assert_close 的首屏 | 155.5 | 148.6 | 205.7 |
| Linear 速览 | 2.8 | 4.4 | 3.3 |
| add 速览 | 6.8 | 6.0 | 7.7 |
| 再次打开 assert_close 的首屏 | 3.1 | 3.3 | 3.0 |
| BatchLoader 类的译文完成 | 282.0 | 71.7 | 2085.5 |
| load_batch 方法的译文完成 | 149.3 | 11.5 | 1657.7 |

每格是一次观测，从文档目标解析完成后计时，不含鼠标触发延迟与界面绘制。速览使用构造的存根样例。合并请求减少重复工作，以上结果不能推算所有文档的首次推理耗时。未在其他 IDE 平台版本、操作系统或多人环境中验证。JDK 报告了文档 API 弃用和 SQLite 原生加载警告，本次运行成功。

复测入口见 [构建和测试](README.md#构建和测试)。

---

# 历史记录 · 1.1.0

2026-12-23 在 Windows 11、PyCharm 2026.1.2（PY-261.24374.152）、JBR 25.0.2 和 PyTorch 2.10.0+cpu 上进行本地测试。安装包为 `HoverZH-1.1.0.zip`。

## 测到的时间

通过 [IdeCheck.java](tests/IdeCheck.java) 从 Python 调用位置求出文档目标，检查原始文档及后台更新。起点为已解析目标后开始执行 IDE 的 `computeDocumentationBlocking`。速览记录首次返回含中文的文档时间，动态译文记录收集完更新的时间。下表单位为毫秒，每格是一次观测。

| 场景 | 新缓存进程 | 重启后的进程 |
| --- | ---: | ---: |
| 第一次打开文档，assert_close 速览 | 245.6 | 170.7 |
| Linear 速览 | 4.4 | 4.8 |
| add 速览 | 6.8 | 10.4 |
| 自定义类 BatchLoader 的动态译文 | 318.5 | 90.3 |
| 自定义方法 load_batch 的动态译文 | 155.5 | 18.6 |
| 再次打开 assert_close 速览 | 6.2 | 4.8 |

两个进程各加载同一个安装包，使用同一套独立的系统缓存和项目样例。第一次启动，回环模拟服务只收到两次请求，分别对应自定义类和方法。重启时服务仍可用，收到 **0 次**请求，两条译文内容均与首次一致。进程内的内存缓存不会跨 JVM 保留。

- 这里使用真实 PyCharm 文档接口、构造的 Python 样例和本机 HTTP 模拟服务。三份速览样例采用 PyTorch 签名或说明片段。测试没有在日常 IDE 窗口内实际移动鼠标，不包含悬停延迟、定位符号和屏幕绘制，也没有测 1.1.0 实际模型的推理速度。
- 首次文档计算包含 IDE、插件及相关类的初始化，仍超过 100 毫秒。模型未命中时也不承诺 100 毫秒内完成。单独测试 1000 次已加载词表的匹配和 HTML 插入，中位数 0.020 毫秒，95 分位数 0.057 毫秒。这组数值只用于定位开销。
- 无界面启动日志中部分依赖 JetBrains Ultimate 的捆绑插件未加载。两次均确认 Hover 中文文档 1.1.0、测试启动器和 Python 核心解析可用，且测试进程正常退出。独立 JBR 单测报告 SQLite 原生加载提示，当前运行和写入验证均正常。

## 匹配范围和回归检查

- [check_torch.py](tests/check_torch.py) 在本机解析全部 147 个可调用 API，核对中文条目及行内标记。基于真实文档生成的 141 份测试输入，通过 [TorchChecks.java](tests/TorchChecks.java) 验证 Java 在不提供模块名时仍能全部匹配，包括含缩进提示的 `torch.nonzero`。不代表逐个手动悬停验证过 147 个符号，也不代表完成了逐字翻译质量评测。
- `torch.relu`、`torch.Tensor.numel`、`torch.Tensor.clone`、`torch.Tensor.max`、`torch.Tensor.min` 和 `torch.Tensor.norm` 在当前版本没有可用的独立匹配段落，依赖限定名。用户自定义的同名函数若文档不同，不会仅因短名称相同而触发速览。
- [CacheChecks.java](tests/CacheChecks.java) 覆盖了内容变化、模型配置隔离、混合命中、容量淘汰、关闭磁盘缓存、清空和损坏回退。[Checks.java](tests/Checks.java) 覆盖了 HTML 转义、原始标记保留、请求失败和文档取消。
- [torch_demo.py](torch_demo.py) 已在 CPU 上跑通，无数据下载或训练。包内只有插件 JAR 和 SQLite JDBC 依赖。1.0.0 安装包的 SHA-256 保持不变。

## 校验值

| 文件 | SHA-256 |
| --- | --- |
| HoverZH-1.1.0.zip | `8F2BBFD70BE4C02513979F04B258CF26EA3E8FEE6BFBCFEB6B3137401B71BB93` |
| HoverZH-1.0.0.zip | `9F53E6803782F6DEF8A3F24F714C60D669E15D5CB96F1DCE651E712E6826E615` |

后续需在实际安装环境中检查长文档滚动、其他翻译插件的互操作以及真实模型的连续使用表现。上架前应检查 `DocumentationData`、`AsyncDocumentation`、`DocumentationContentData` 的内部接口依赖，并补做不同平台和版本的插件验证。
