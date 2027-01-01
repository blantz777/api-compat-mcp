<!-- SPDX-License-Identifier: Apache-2.0 -->
# api-compat-mcp

![api-compat-mcp: the four verdicts, SAME, COMPATIBLE, BREAKS_UNUSED and BREAKS_REACH_DEPENDENTS](docs/banner.svg)

An [MCP](https://modelcontextprotocol.io) server that compares a Java library's public API with
an earlier version and says what breaks, and whom: for a coding agent to run before it pushes a
change to a shared library or opens a pull request (cluster-build#81).

A library change can compile, pass its own tests, and still break an application built against the
version before. A built jar links by *name and descriptor*, not by what would compile, so widening
a parameter from `String` to `CharSequence` breaks every built caller although each would compile
again untouched.

- **Two tools:** `api_compare` and `api_callers`.
- **Any earlier version:** a commit (built in a scratch clone, never in your checkout), a published
  version (`group:artifact:version`, from the Maven repositories you name), or a jar or folder of
  classes that is already there.
- **Who it hits:** each break lists the lines in the dependent repositories that use the type or
  member.
- **A verdict on the last line**, for a gate: `SAME`, `COMPATIBLE`, `BREAKS_UNUSED` or
  `BREAKS_REACH_DEPENDENTS`.
- **Nothing added to your build:** class files are read with the JDK's own class-file API.
- **stdio and Streamable HTTP.**

Status: 0.1.0, new. The rules are those of the `api-compat` skill
(`cluster-build/skills/api-compat`), which Claude Code alone could use.

## How it works

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/overview-dark.svg">
    <img src="docs/images/overview-light.svg" width="960"
         alt="How api-compat-mcp works: api_compare takes an earlier version (a commit, a release or a jar) and your checkout as it is, reads the public API from the class files, compares every type and member, sorts each difference into binary break, source break, behaviour risk or safe, finds the lines in the dependents that use what breaks, and ends with a verdict.">
  </picture>
</p>

1. Your MCP client (Claude Code, git-agent or another) starts the jar and talks to it over stdin
   and stdout, or reaches it over HTTP on a loopback port.
2. `api_compare` gets the classes of both versions. The earlier one is a commit built in a scratch
   clone by the library's own build, a published version fetched from a Maven repository, or a jar
   or folder that is already there; the later one is the checkout as it is, unless you name
   another.
3. It reads the public and protected types and members out of the class files, with the JDK's own
   class-file API, and compares the two: each difference is a binary break, a source break, a
   behaviour risk or safe.
4. For each break it searches the Java sources of the dependent repositories for the lines that
   use the type or member.
5. The answer is plain text with the verdict on its last line, for a person to read or a gate to
   act on.

## Run it

It needs **Java 24 or later** (the first release with the class-file API it reads classes with),
`git`, and whatever the libraries' own builds need (Gradle or Maven).

```bash
APICOMPAT_WORKSPACE=~/git/ai java -jar api-compat-mcp-0.1.0.jar
```

In Claude Code:

```bash
claude mcp add api-compat -e APICOMPAT_WORKSPACE=$HOME/git/ai -- java -jar /path/to/api-compat-mcp-0.1.0.jar
```

| Setting | Meaning | Default |
|---|---|---|
| `APICOMPAT_WORKSPACE` | A folder of repositories. A library or dependent can then be named by its folder name, and `<workspace>/cluster-build/check-all.sh`, when there, names a library's dependents (its `library) echo ... ;;` line) | none |
| `APICOMPAT_ROOTS` | Further folders a path argument may point into, separated by commas | none |
| `APICOMPAT_SCRATCH` | Where earlier commits are cloned and built, and fetched jars kept | `~/.cache/api-compat-mcp` |
| `APICOMPAT_COMPOSITE` | A Gradle composite build beside the repositories: the live checkout is then compiled there (`:<name>:classes`), with its sibling libraries from source | none |
| `APICOMPAT_BUILD_TIMEOUT_SECONDS` | The longest one build may take | `600` |
| `APICOMPAT_MAVEN_REPOS` | Maven repositories asked without credentials, separated by commas | Maven Central |
| `APICOMPAT_MAVEN_PRIVATE_URL` | A Maven repository that needs credentials; asked first | none |
| `APICOMPAT_MAVEN_USER`, `APICOMPAT_MAVEN_TOKEN_FILE` | The user for it, and a file holding its password or token (read when needed, never logged, sent to that repository only) | none |

**What it may touch.** A path argument must lie inside the workspace, a further root or the scratch
folder, judged by where links really lead; anything else is refused. Comparing with a commit, or
with the checkout as it is, **runs that repository's own build**, which is code: point the server
only at repositories you would build yourself. `api_compare` is therefore reported to the client as
a writing tool (MCP tool annotations), `api_callers` as a reading one.

### Over HTTP

```bash
MCP_API_KEY=$(openssl rand -hex 24) APICOMPAT_WORKSPACE=... \
java -jar api-compat-mcp-0.1.0.jar --spring.profiles.active=http
```

serves `POST /mcp` on `127.0.0.1:8106` (`--server.port`, `--server.address`). Every request must
carry the key in `X-API-Key`: whoever reaches `/mcp` can have a build run, so the HTTP profile does
not start without a key.

## The tools

### `api_compare`

| Argument | Meaning |
|---|---|
| `library` | The library: its folder name in the workspace, or its absolute path. Needed unless both sides are jars, folders or published versions |
| `base` | The earlier version: a commit (branch, tag, hash), `group:artifact:version`, or the absolute path of a jar or a folder of classes. Default `origin/master`: what the dependents were last built against |
| `current` | The later version: a path or `group:artifact:version`. Default: the library's checkout as it is, uncommitted work included, compiled by its own build |
| `dependents` | The repositories to search for uses of what breaks, by name or path, separated by commas. Default: the library's dependents as the workspace lists them |

```
v1 (3f2a9c1) against the checkout /work/widgets; dependents searched: app, quiet
binary break (1)
  Widget.spin: signature changed: was `public int spin(java.lang.String)`, now `public int spin(java.lang.CharSequence)` (callers must be rebuilt, and may need editing)
      app/src/App.java:3: int a = w.spin("fast");
source break (1)
  Widget.stop: now throws java.io.IOException: callers must catch or declare it (if it is a checked exception)
      no use found in app, quiet
behaviour risk (2)
  Widget.MAX: constant changed from 1 to 2: its old value is compiled into every caller until that caller is rebuilt
      app/src/App.java:2: Widget w = new Widget(Widget.MAX);
  code changed in: Widget.same
safe (1)
  Widget.added
Verdict: BREAKS_REACH_DEPENDENTS (1 of 2 breaks)
```

| Verdict | Meaning |
|---|---|
| `SAME` | No difference in the public API, method bodies included |
| `COMPATIBLE` | Only additions and behaviour risks |
| `BREAKS_UNUSED` | Binary or source breaks, none with a use in the dependents searched (it says so when none were searched) |
| `BREAKS_REACH_DEPENDENTS` | At least one break has a call site |

A break is not forbidden. It needs a decision: change the callers in the same change, keep the old
member beside the new one for a while, or bump the library's version.

### `api_callers`

Lists the lines that use a type (`type`, full or simple name), or one member of it (`member`;
`<init>` for constructors), in `dependents` or in the dependents of `library`.

## What each class means

| Class | What happens to a dependent | Examples |
|---|---|---|
| binary break | built against the base, it fails at run time on first use, or cannot be rebuilt without edits | a public type or member removed or renamed; a parameter or return type changed, even to a wider one (`String` to `CharSequence`, `int` to `long`); a method made static or made instance; a class made final or abstract; a class that became an interface; an interface or superclass dropped; less access |
| source break | its built jar keeps working, but it no longer compiles as written | a new abstract method (implementers, subclasses); a declared exception added or dropped; generic types changed in a signature |
| behaviour risk | compiles and links, acts differently | a `static final` constant's value (javac copies it into every caller, so an application not rebuilt keeps the old one); a method whose code changed |
| safe | nothing | new types, new methods on classes, new default methods, new constructors beside the old |

Only public and protected types and members count. A member that moved to a parent class or
interface *of the same library* still links, and is compared with the parent's.

What it cannot see:

- The call sites are a **text search** of the dependents' Java sources: a same-named method of
  another type can appear, and a use through reflection, a Spring property or a subclass outside
  those repositories cannot. For any use of a type, a mention in a comment counts.
- A member inherited from a type *outside* the library (the JDK, another jar) is not followed: a
  method moved up to such a parent is reported as removed.
- Whether an exception is checked; a changed lambda body (the code of the method holding it is
  compared, not the lambda's); annotations; a changed meaning with the same code; the JSON field
  names of a serialized record (a renamed component shows as a removed accessor, which is the hint).
- Kotlin, Scala and Groovy sources of dependents are not searched.

## Build

```bash
./gradlew check      # Spotless, Error Prone + NullAway, tests, PMD, coverage (95% lines and branches)
./gradlew bootJar    # build/libs/api-compat-mcp-0.1.0.jar
```

`ci/check.sh` is what CI runs for every push: the check, the jar, and the jar answering on its own.

A clone builds on its own with JDK 24 or later: everything comes from Maven Central and the
Gradle plugin portal, including [`mcpserver`](https://github.com/blantz777/mcpserver) and
[`mcp-api`](https://github.com/blantz777/mcp-api) (`net.blantz`), which it is built on.

## Licence

Apache License, Version 2.0: see [LICENSE](LICENSE) and [NOTICE](NOTICE). The libraries inside the
runnable jar keep their own licences; `mcpserver` and `mcp-api` are LGPL-3.0-or-later.
