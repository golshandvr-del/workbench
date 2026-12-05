# ADR-010: Autonomous, Local-First, Multi-Agent Android Development Platform (Mobile v4.0.0)

- **Status:** Accepted
- **Date:** 2026-12-05
- **Scope:** `apps/mobile/android` (Mobile `4.0.0`, `versionCode=19`)
- **Preservation:** 100% backward-compatible with existing V2 project state (`state.json`), Desktop bundles (`aiwb-bundle.v1`), `Tokens5`/`Shell5` shared design contracts, and `CompanionActivity`.

## 1. Context

AI Workbench Mobile `3.1.0` provided a manual copy/paste guided loop (`StandaloneActivity`) and a LAN desktop companion (`CompanionActivity`). While functional, it required the user to manually copy prompts into external AI chat apps and paste responses back, or depend on a desktop computer.

Mobile `4.0.0` evolves Workbench into an **autonomous, phone-first, local-first, multi-agent software development platform** where the Android device is the primary host:
- Project state, specifications, memory, agent templates, skills, tasks, workspaces, logs, and local version control live locally on the phone.
- External AI APIs are used **only for model inference** via a multi-provider `LlmGateway`.
- Neither a Windows desktop, OpenHands server, nor Cloudflare account is required.

## 2. Architecture & Module Boundaries

New autonomous modules live under `io.github.golshandvr.aiworkbench.autonomy`:

| Module | Responsibility |
|---|---|
| `Models.kt` | Typed domain models, strict JSON codecs, and versioned schema migrations (`SCHEMA_VERSION = 1`). |
| `SecretVault.kt` | `SecretStore` abstraction + `LogRedactor` (redacts `sk-*`, `ghp_*`, `github_pat_*`, `AIza*`, `Bearer`, and registered secrets). |
| `AndroidSecretVault.kt` | Android Keystore AES-256-GCM implementation storing only ciphertext in private `SharedPreferences`. |
| `LlmGateway.kt` | Provider-agnostic LLM client with `OpenAiCompatibleAdapter`, `AnthropicAdapter`, `GeminiAdapter`, SSE streaming, retries, error classification, connection test, and usage tracking. |
| `PermissionEngine.kt` | Deterministic policy engine enforcing `AutonomyPolicy` (`MANUAL`, `SUPERVISED`, `AUTONOMOUS`), tool/path boundaries, budget caps, and untrusted skill sandboxing. |
| `ExecutionBackend.kt` | Clean `ExecutionBackend` interface (`ANDROID_LOCAL`, future `REMOTE_SANDBOX_CLOUDFLARE`, `DESKTOP_LINUX`) + real `AndroidLocalExecutionBackend` with sandboxed file ops, search, unified diff, patching, built-in validators, and allowlisted process execution with cancellation. |
| `LocalGitManager.kt` | Per-task isolated workspaces (`workspaces/<taskId>/`), conflict detection via SHA-256 base hashes, atomic backup/restore, rollback, and local commit/branch history (native `git` CLI when present, plus deterministic pure-Kotlin `LocalSnapshotVcs` fallback so every Android device works without root or Termux). |
| `WorkspaceRegistry.kt` | Atomic transactional persistence (`GlobalConfigStore` + `AutonomousProjectStore`) with `fd.sync()`, backup recovery, project artifact generation (`PROJECT_SPEC.md`, `ARCHITECTURE.md`, `DECISIONS.md`, `TASKS.md`, `CONVENTIONS.md`, `CHANGELOG.md`), and crash/restart recovery (`recoverInterruptedTasks`). |
| `TaskScheduler.kt` | Dependency-aware DAG scheduler with cycle detection, priority ordering, bounded parallelism (default 2 for mobile), pause/resume/cancel, retry limits, circuit breaker, and stale-attempt revision guards. |
| `QualityGate.kt` | Evidence-based task evaluator checking required deliverables, scope compliance, real diff presence, validation command exit codes, and failure categorization. |
| `WorkerRuntime.kt` | Compact `TaskBrief` builder + multi-turn tool-calling worker loop with real `AtomicBoolean` cancellation, process termination, structured `ExecutionEvent` emission, and isolated workspace execution. |
| `ProjectManagerEngine.kt` | Autonomous AI Project Manager: intelligent requirement clarification, structured `ProjectSpec` building & explicit user approval gate, task DAG generation, bounded parallel execution, quality review, automatic retry/recovery, and V2 `Project` state synchronization. |
| `AutonomyForegroundService.kt` | Android Foreground Service (`dataSync`) with persistent notification and stop action for durable execution under Android Doze and background limits. |

## 3. Security Model & Explicit Limitations

1. **BYOK API Credentials on Android:** Keys are encrypted with a non-exportable AES-256-GCM key in Android Keystore and routed exclusively through `LlmGateway`. Workers never receive API keys, and `LogRedactor` strips secrets from logs and prompts. **Limitation:** Because requests originate directly from the Android client, a compromised or rooted device with runtime memory instrumentation could still inspect plaintext keys in process memory during an HTTPS call. Client-side storage reduces at-rest exposure; it cannot make extraction mathematically impossible on a rooted device.
2. **Untrusted AI Output & Skills:** Every model tool call and imported `skill.md` is treated as untrusted input and evaluated deterministically by `PermissionEngine`. Path traversal (`..`, symlinks, Windows-invalid names, `.git`/`.workbench`) is blocked via `Files.safePath` and canonical root containment.
3. **Local Execution Boundary:** `AndroidLocalExecutionBackend` runs inside the app's Android UID sandbox without root. Built-in validators run in-process; allowlisted local commands run via `ProcessBuilder` with hard timeouts and `destroyForcibly()` on cancellation. Neither local shell execution nor optional PRoot/Termux provides a hardened kernel isolation boundary; unsupported binaries report `UNSUPPORTED_ON_DEVICE` honestly rather than faking success.
4. **Future Remote Sandboxes:** `ExecutionBackend` cleanly separates orchestration from execution so a future `CloudflareSandboxBackend` or `DesktopLinuxBackend` can be plugged in without rewriting `ProjectManagerEngine`, `TaskScheduler`, or `WorkerRuntime`.

## 4. Compatibility & Migration

- Existing V2 projects under `<filesDir>/projects/<id>/state.json` continue to open and export identically.
- Autonomous metadata is stored in `<filesDir>/projects/<id>/autonomy_state.json` (versioned with `schema_version`), leaving `state.json` compatible with Desktop `5.20.0`.
- When the Project Manager creates or updates tasks, it optionally mirrors key task metadata into `state.json` so `MissionMapView` and `TimelineView` reflect live autonomous progress.
