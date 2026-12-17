# Working in OmCache

Read PROGRESS.md first. Inspect git status and rerun the last smoke test. Use docs/master.md for the ordered scope.

- Protocol owns binary framing. Core owns the single-owner index, metadata and deadlines. Server owns NIO, authentication, transactions, durability and Studio API. Client, CLI and embedded packages expose developer tools. Studio holds Vite source.
- Run ./build.sh or build.cmd, then python tests/release.py. For Studio use python tests/browser.py and python tests/demo.py on disposable servers.
- Keep mutation, watch and journal ordering together. Bound allocation before accepting lengths. Retain absolute deadlines across recovery. Do not log values or enable remote binding.
- Add a regression test for every fixed defect. Review diffs and archive contents. Keep benchmark claims tied to raw data. Update PROGRESS.md with outcomes and the next unverified check.
