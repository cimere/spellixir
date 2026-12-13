# Spellixir

Spellixir is a free, Apache-2.0-licensed Elixir plugin for JetBrains IDEs. Its runtime-independent Native Core provides `.ex` and `.exs` recognition, syntax highlighting, tolerant parsing, and Mix-project detection without requiring Elixir or Erlang/OTP.

The Supported Hosts are IntelliJ IDEA, GoLand, and PyCharm. See [release gates](docs/release-gates.md) for the tested build range, compatibility claims, packaged smoke tests, and release procedure.

## Try the Phase 1 preview

From a clean checkout, build and verify an unsigned local preview. Use a fresh
directory name for each build to preserve previously frozen ZIPs.

```sh
./gradlew check verifyPluginStructure freezeReleaseCandidate -PcandidateDir=preview/phase-1
python3 scripts/release_candidate.py verify --candidate build/preview/phase-1
```

In IntelliJ IDEA, open **Settings → Plugins**, choose **Install Plugin from Disk**
from the gear menu, and select `build/preview/phase-1/candidate.zip`. Leave the ZIP intact.
Restart if prompted. The separate smoke probe is only for automated tests.

Open a new `hello.exs` and type `IO.puts("Hello #{1 + 2}")`. Check that the editor
recognizes Elixir and highlights the expression inside the string. Remove the
closing quote and type it again to check recovery. You can try the same edit in
a standalone `.ex` file. Completion, formatting and running Mix tasks are outside
Phase 1.
