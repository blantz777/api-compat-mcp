<!-- SPDX-License-Identifier: Apache-2.0 -->
# api-compat-mcp

An MCP server that compares a Java library's public API with an earlier version and lists the call
sites each break would hit (cluster-build#81): the `api-compat` skill as tools, so git-agent can
check a library change before it opens a pull request. README.md is the user's guide (settings,
tools, what each class of difference means, what it cannot see); this file is for working on the
code.

## Build and test

```bash
./gradlew check      # Spotless, Error Prone + NullAway, tests, PMD, coverage (95% lines and branches)
./gradlew bootJar    # build/libs/api-compat-mcp-0.1.0.jar, with LICENSE and NOTICE inside
```

CI: a push to master runs `ci/check.sh` on the runner (`.forgejo/workflows/check.yml`): the check, the
jar, and the jar answering an MCP `initialize` with the licence inside. Run it before a push too.

A build of its own since 2026-12-23 (made by `cluster-build/ops/standalone/standalone.py`): no
`build-logic`, `mcpserver` and `mcp-api` as releases from Maven Central, Apache-2.0. Keep it that
way: nothing from outside this repo, and it is not an included build of cluster-build. `javaRelease`
in `build.gradle` is 24, the oldest Java that runs it: use no API newer than Java 24, whatever JDK
you build with (the compiler refuses one). A library built for a newer Java than 24 would raise it.


## Layout (`net.blantz.apicompat`)

| Class | What it is |
|---|---|
| `Settings` | `apicompat.*` (`APICOMPAT_WORKSPACE`, `APICOMPAT_ROOTS`, `APICOMPAT_SCRATCH`, `APICOMPAT_COMPOSITE`, `APICOMPAT_BUILD_TIMEOUT_SECONDS`, `APICOMPAT_MAVEN_*`); the Maven token is read when needed |
| `Places` | Names and paths from a caller become folders; anything outside the workspace, the roots and the scratch folder is refused (by real path). Also a library's dependents: the caller's list, or its line in `<workspace>/cluster-build/check-all.sh` |
| `ApiReader` | Class files (a jar or a folder) to `ApiType` / `ApiMember`, with `java.lang.classfile`: public and protected only, no bridges or synthetics; a method's code as a fingerprint that ignores constant-pool positions and lambda numbers |
| `ApiDiff` | The rules: two APIs to `Finding`s, each with a `Level` (binary break, source break, behaviour risk, safe) |
| `CallSites` | The text search of dependents' `.java` files for a type or member |
| `Sources` | Each side's classes: a path, a published version (`MavenJars`), a commit built in a scratch clone, or the live checkout built where it stands (or in the composite) |
| `Commands`, `Processes` | Running git and the builds; `Commands` is the seam the tests replace |
| `MavenJars` | Fetches `group:artifact:version`; a snapshot by its newest timestamp, every time |
| `Report` | The text, with the verdict on its last line |
| `CompatTools`, `Catalog` | The two tools and the `McpToolProvider`; one comparison at a time |
| `Wiring`, `ApiKeyFilter` | Beans; the `http` profile refuses to start without `MCP_API_KEY` |

## Rules

- **A new rule gets a test that compiles real source.** `ApiDiffTest` compiles two versions with
  the JDK's own compiler (`Compiled`) and compares what javac wrote; do not hand-build `ApiType`s
  for a rule, since what javac emits (a nested class's flags, a default constructor's access) is
  half of what can go wrong.
- **The verdict words are an interface**: git-agent and scripts read `SAME`, `COMPATIBLE`,
  `BREAKS_UNUSED`, `BREAKS_REACH_DEPENDENTS` from the last line. Change them only with their readers.
- **A path a caller gives goes through `Places`**, a published version through
  `MavenJars.COORDINATES`, a commit never starts with `-`. Addresses come from the settings only.
- A comparison that cannot be made is an `ApiCompatException` with words the caller can act on; the
  tool returns it as an error answer, not a server failure.
- The Maven token never goes into a log line, an exception message or a tool's answer.
- Keep the rules in step with the skill (`cluster-build/skills/api-compat`, `scripts/apicheck.py`).
  Where this server goes further (generic types, a member moved to a parent in the library, nested
  constructors in the search), the README's tables say so.
- `CompatToolsTest` needs `git` and a POSIX shell: its stand-in `gradlew` compiles with this JDK's
  `javac`.

The graphic at the top of README.md's "How it works" is drawn by `docs/images/overview.py` (light and
dark from one drawing); change the script and run it, not the SVG files.
