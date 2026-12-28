# Third-party components

HoverZH's MIT license covers the project's own code and original summaries.

- [Xerial SQLite JDBC 3.51.3.0](https://central.sonatype.com/artifact/org.xerial/sqlite-jdbc/3.51.3.0) is redistributed unchanged in `vendor/` and the plugin ZIP. Its Apache 2.0 license and the original Zentus notice are in `META-INF/maven/org.xerial/sqlite-jdbc/LICENSE` and `LICENSE.zentus` inside the JAR. The build checks its SHA-256 before packaging.
- The Chinese API overview was written for HoverZH. The matching table uses API names and digests derived from [PyTorch documentation](https://docs.pytorch.org/docs/2.10/torch.html). Small documentation excerpts are used in compatibility tests. See the [PyTorch license](https://github.com/pytorch/pytorch/blob/v2.10.0/LICENSE).
- PyCharm, PyTorch, Ollama and Qwen model weights are not included in the plugin. They are installed separately under their respective terms.
