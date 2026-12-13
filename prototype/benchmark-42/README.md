# Disposable comparison probe (#42)

Can we observe the same synchronous operations in three IDEA configurations and reject incomplete updates? **Yes, with two corrections on this fixture.** Open [the interactive review](review.html) locally to replay the PSI decision. The replay is a simulation. The [raw evidence](evidence.json) comes from actual isolated IDEA processes.

| Participant | File provider | Committed → edited revision with commit skipped | Decision |
| --- | --- | --- | --- |
| Spellixir 0.1.7 | Spellixir ElixirFileType | 51 → 56 | Reject |
| Plain Text | PlainTextFileType | 62 → 68 | Reject |
| Marketplace Elixir 24.0.1 | org.elixir_lang.ElixirFileType | 51 → 56 | Reject |

All three passed the corresponding positive checks. The rejected edits contribute no timing samples. A single measured insert/delete pair per metric cannot establish rankings, tail latency or budgets.

## What changed during the experiment

1. Requiring every token to consume characters rejected Elixir's zero-width call marker. Preserve ordered markers in fresh comparisons and require continuous coverage without gaps or backward movement. The final insertion has zero-width whitespace at offset 8 and a call marker at 38. The 1,000-iteration guard is specific to this tiny file.
2. Elixir gave the string fragment and defmodule identical default attributes. Compare a comment with defmodule instead. Both language providers distinguish them and Plain Text does not. This checks a small lexical signal only.
3. The first plain-text association triggered a write-access error. Move it inside a write action and reject runs that log plugin blame. The restricted plugin list also produces IDEA diagnostics for intentionally excluded bundled plugins.

## Reproduce

On Apple Silicon with the project's Gradle cache and IDEA 2026.1.4 DMG available, run from the repository root.

```sh
./gradlew buildPlugin && python3 prototype/benchmark-42/run.py
```

The runner downloads the pinned Marketplace ZIP if absent and checks its SHA-256. It uses the IDE's bundled Java compiler and runtime. Each run creates fresh directories under build/probe42. The evidence snapshot replaces local paths with $HOME and $RUN and the boot classpath with $BOOT_CLASSPATH, expanded in product-info.json order by run.py. The Spellixir ZIP matches the local preview built at 224132a. The probe branches from 0770ca2 and changes no product sources.

Each process opens the same standalone file, inserts ! after hello and removes it. No SDK or Mix project is configured. The probe checks the disabled automatic Mix setting at runtime. Setup includes association, file lookup and editor creation. Each timer starts before the write command and ends after either a complete token traversal with coverage checks or synchronous commit, revision verification and first root-child access. Token-path cleanup commits outside the timer. The probe replays edits after timing to compare fresh token boundaries, types, attributes, text and PSI structure. The final insertion deliberately skips the commit. Timeouts and failed processes cannot pass.

This is one feasibility run with one warmup pair per metric, one tiny source and fixed order. It does not test incomplete syntax at scale, daemon work, visible paint, indexing completion or the full campaign. The existing CI responsiveness gate stays unchanged.
