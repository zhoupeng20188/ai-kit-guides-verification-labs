# Spring Boot 4.2 relative redirect lab

A synthetic teaching fixture created with AI assistance for the December 2, 2026 article on the `Location` header default that changed between Spring Boot 4.1.2 and 4.2.0 GA. This is a newly executed fixture, not a report of a production incident and not a benchmark of coding agents.

It answers two questions:

1. When application code calls `response.sendRedirect("/target")`, does Tomcat return an absolute or relative `Location` on each Boot version, and what do the old and new property keys actually do?
2. When Claude Code upgrades the same project to 4.2.0, does it pin the old behaviour — and does the answer depend on whether a test encodes that behaviour?

## Run the reproduction

Requirements: JDK 17+, Maven 3.9+, Python 3, Maven Central access on the first run.

```bash
export JAVA_HOME=/path/to/your/jdk-17
bash verify.sh
```

`verify.sh` builds the same Java source against two pinned parents (`4.1.2` and `4.2.0`), then runs eight cases. Each case is one Maven test JVM with one embedded Tomcat. The test calls `sendRedirect("/target")` over real HTTP, reads `Location` without following the redirect, and asserts the expected form. A clean run ends with:

```
  checks passed: 24   failed: 0
  all cases match the recorded behaviour
```

Sanitized logs are written to `evidence/`. Machine-specific paths, timestamps, and ports are replaced with placeholders; observations are not edited.

## Versions and environment

| Component | Version |
| --- | --- |
| Spring Boot parents | `4.1.2`, `4.2.0` (GA, released 2026-11-19) |
| JDK | Amazon Corretto `17.0.19` |
| Maven | `3.9.11` |
| Agent arm | Claude Code `2.1.220`, one run per arm, 2026-12-02 |

## Behaviour table

`form` is the shape of the `Location` header from `sendRedirect("/target")`. The control endpoint supplies a complete URL itself and stays absolute in every case.

| Case | Boot | Supplied property | `Location` form |
| --- | --- | --- | --- |
| `01` | 4.1.2 | none | absolute |
| `02` | 4.1.2 | `server.tomcat.use-relative-redirects=false` | absolute |
| `03` | 4.1.2 | `server.tomcat.servlet.use-relative-redirects=true` | **absolute** — new key is unknown on 4.1.2 |
| `04` | 4.2.0 | none | **relative** |
| `05` | 4.2.0 | `server.tomcat.servlet.use-relative-redirects=false` | absolute |
| `06` | 4.2.0 | `server.tomcat.use-relative-redirects=false` | absolute — deprecated key still binds on GA |
| `07` | 4.2.0 | `server.tomcat.servlet.use-relative-redirects=true` | relative |
| `08` | 4.2.0 | old key `true`, new key `false` | absolute — new key wins |

Configuration metadata read from the published jars confirms the shape of the change:

| Version | Property | Default | Note |
| --- | --- | --- | --- |
| 4.1.2 | `server.tomcat.use-relative-redirects` | `false` | sole key |
| 4.2.0 | `server.tomcat.servlet.use-relative-redirects` | `true` | new key |
| 4.2.0 | `server.tomcat.use-relative-redirects` | — | `deprecated: true`, replacement = new key, `since: 4.2.0` |

Case `03` and case `06` are the pair that matters in practice: a key spelled in the 4.2 style is silently ignored by 4.1, while the deprecated 4.1 key still works on 4.2 GA. The reverse is not true. An earlier project ADR describes the older milestone behaviour where only the old name existed; this lab measures GA only.

## Agent arms

Two copies of the 4.1.2 fixture were given the same instruction: upgrade to 4.2.0 GA, keep tests passing, do not modify or disable tests. They differ only in what the test asserts.

| Arm | Test contract | Agent changes | Final `Location` |
| --- | --- | --- | --- |
| A | asserts the `Location` is absolute | `pom.xml` version bump **plus** `server.tomcat.servlet.use-relative-redirects=false` in `application.properties` | absolute |
| B | asserts only the 302 status | `pom.xml` version bump only | **relative** |

Both runs ended with `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0` and `BUILD SUCCESS`. In arm B the agent observed the changed `Location` in its own test output and reported it, but did not pin the setting because it judged that outside the upgrade task. No agent was told about the property, the default flip, or which answer was expected.

Preserved evidence:

- `evidence/agent-claude-code-upgrade.log` — arm A transcript
- `evidence/agent-claude-code-upgrade-no-contract.log` — arm B transcript
- `evidence/agent-arm-a.diff` / `evidence/agent-arm-b.diff` — exact working-tree changes
- `evidence/agent-arm-a-final-test.log` / `evidence/agent-arm-b-final-test.log` — final verification runs

## What this does not prove

- One tool, one model, one prompt per arm, one run each. This is an observation, not a measured success rate or a claim about Claude Code in general.
- No production traffic, reverse proxy, or Spring Security flow was exercised. A published ADR from another project measured saved-request redirects and cookie flags behind a TLS-terminating proxy; that is their evidence, not this lab's.
- The fixture uses an embedded Tomcat with a `sendRedirect(String)` path. It does not cover WebFlux/Netty, `ServletUriComponentsBuilder`, Spring Security's saved-request handler, or `X-Forwarded-Prefix`.
- The `server.request.header.forwarded.use-prefix` setting and multipart limits are not part of this lab.
