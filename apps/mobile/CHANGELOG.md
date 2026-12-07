# AI Workbench Mobile — Changelog

## 6.0.0 — Full Autonomous Engineering Suite (All 20 Evolution Capabilities + Live CI Log Stream & Vision Evaluation)

- **Live CI Log Streaming, CI Auto-Heal Loop & Visual Diff Timeline (`CiLogAndAutoHealEngine.kt`)**: Streams GitHub Actions job logs via REST API, extracts compiler/test errors and suspect files into targeted Debugger auto-heal tasks (#0A, #1), evaluates Emulator screenshots with multimodal Vision models (#0B), and tracks per-commit Midnight/Daylight visual diffs (#2).
- **Dual-Model Adversarial Review, Screenshot-to-Fix, Dynamic Cost Router & Model A/B Arena (`AdvancedReviewAndRoutingEngine.kt`)**: Enforces independent-model code review (#3), maps UI bug screenshots to layout/Activity files (#4), dynamically routes LOW/MEDIUM/HIGH complexity tasks by cost/budget/reliability (#6), and compares two models side-by-side on the same task (#7).
- **On-Device Symbol Graph, Mission Replay & Time-Travel, Hybrid Companion Offload & Agent/Skill Packs (`CodeGraphAndReplayEngine.kt`)**: Indexes classes/functions and cross-file usages on-device for token-saving focused context (#5), provides step-by-step Mission Replay with 1-tap Time-Travel commit rollback (#8), bridges local Companion validation offload (#9), and exports/imports shareable Agent & Skill Packs (#10).
- **Overnight Sprint, Cross-Project Memory, Chaos QA, Legacy Modernization & Deep STRIDE Security (`AutonomousEvolutionEngines.kt`)**: Adds Wi-Fi/charging/budget-gated Overnight Sprint Mode (#11), persistent Cross-Project Engineering Memory (#12), Chaos & Resilience test generator (#13), 3-phase Legacy Modernization analyzer (#14), and STRIDE static security threat auditor (#15).
- **Release Kit Studio, Parallel Architecture Explorer, Bilingual Voice Commands, Crash-to-PR & Plugin Marketplace (`ReleaseVoiceCrashPluginEngines.kt`)**: Generates bilingual Release/Store Kits with Android permission audits (#16), compares parallel architecture branches (#17), routes Persian & English voice commands with spoken briefings (#18), maps Logcat/Python stacktraces directly to reproducing regression tasks and PR templates (#19), and expands `OptionalModuleManager` into a 5-pack SHA-256-verified Declarative Plugin Marketplace (#20).
- **Verification**: Added `V6EvolutionSuiteTest` with 20 dedicated proof tests covering every single capability.

## 5.6.0 — Autonomous Product Evolution Engine: Global Mission Control, Project Cloning & Filters, and 6-Gate Release Readiness Auditor

- **Global Mission Control & Cross-Project Activity Hub (`WorkspaceAnalytics.kt`, `MainActivity.kt`)**: Upgraded the `History` tab into a unified cross-project analytics hub displaying portfolio token usage, estimated USD cost, Supervisor auto-heals, local commits, and a filterable (`All` / `Errors` / `Supervisor` / `Commits`) chronological activity feed that jumps directly into any project.
- **Projects Hub Filtering & 1-Tap Project Cloning (`ProjectArchiveAndLogs.kt`, `MainActivity.kt`)**: Added segmented status filtering (`All` / `Attention` / `Active` / `Done`) to Projects Hub and added `ProjectArchiveManager.duplicateProject()` with a 1-tap **Clone / Duplicate Project** action in Project Details.
- **6-Gate Pre-Push Release Readiness Auditor (`ReleaseReadinessAudit.kt`, `ProjectWorkspaceActivity.kt`)**: Added an on-device pre-push audit gate scoring projects 0–100 (`A+` to `F`) across task completion, syntax validation, hardcoded secret/credential leak detection (hard security blocker), CI workflow YAML validity, documentation presence, and GitHub binding.

## 5.5.0 — Autonomous Product Evolution: DAG Deadlock Recovery, 1-Tap CI Workflow Generator, Live Escalation Card & Model Telemetry

- **DAG Dependency Deadlock Detection & Auto-Unblock (`TaskScheduler.kt`, `ProjectManagerEngine.kt`)**: Added `TaskScheduler.findBlockedByDependencies()` to detect tasks blocked by failed, cancelled, paused, missing, or cyclic prerequisites (including transitive chains). `runAutonomousCycle()` now marks blocked downstream tasks with exact blocker reasons and events instead of silently stalling in `QUEUED`, and 1-tap Retry unblocks the entire chain.
- **1-Tap Project-Aware GitHub Actions CI Generator (`CiWorkflowGenerator.kt`, `ProjectWorkspaceActivity.kt`)**: Added `CiWorkflowGenerator` to auto-detect Android Gradle, Python, Node/Web, or generic projects from workspace files and generate a valid, least-privilege `.github/workflows/ci.yml` (with JDK 17 + `assembleDebug` + `upload-artifact` for Android APKs), validated via built-in `validate-yaml`, directly inside the GitHub & Remote Execution sheet.
- **Actionable Human Assistance Card in AI Team (`ProjectWorkspaceActivity.kt`)**: Surfaced pending `HumanAssistanceQueue` escalations from the Execution Supervisor directly at the top of the **AI Team** tab with a 1-tap **Resolve & Resume** workflow.
- **Live Model Performance & Reliability Leaderboard (`ModelTelemetry.kt`, `ProvidersSettingsActivity.kt`)**: Added `ModelTelemetryAggregator` to aggregate real per-model success rates, average latency, total tokens, estimated cost, and latest probe status across projects and display a ranked performance card in API Settings.

## 5.4.0 — Comprehensive Full-Codebase Reliability, Concurrency & Security Audit

- **Global Cross-Instance Store Locking (All 12 `autonomy/` Stores)**: Replaced per-instance `private val lock = Any()` with canonical path-keyed `fileLockFor(file)` (`ConcurrentHashMap`) across all 16 JSON stores (`GlobalConfigStore`, `AutonomousProjectStore`, `GitHubBindingStore`, `RemoteExecutionStore`, `AgentObservabilityStore`, `AdrStore`, `MissionStore`, `ProjectIntelligenceStore`, `CapabilityRegistryStore`, `HumanAssistanceQueueStore`, `VerificationStore`, `BenchmarkStore`, `ModelCatalogStore`, `ModelTestStore`, `SkillRegistryStore`, `OptionalModuleManager`), eliminating concurrent read-modify-write lost updates.
- **Live Run Protection on Rotation / Reopen (`ProjectWorkspaceActivity.kt`, `WorkspaceRegistry.kt`)**: Guarded `recoverInterruptedTasks()` with `!AutonomyRuntimeHolder.isRunning(projectId)` so rotating the screen or tapping a notification during a live build never flips active `RUNNING` tasks to `PAUSED`, and made `recoverInterruptedTasks()` a zero-write no-op when no tasks are interrupted.
- **Thread-Safe Keystore Master Key Initialization (`AndroidSecretVault.kt`, `TokenVault.kt`)**: Synchronized `masterKey()` / `key()` generation so concurrent first-run threads never race to regenerate AES-256-GCM Keystore keys.
- **Camera2 QR Scanner Stability (`ScanActivity.kt`)**: Fixed an infinite permission-request loop in `onResume()` when Camera permission is denied, and closed `CameraDevice` immediately in `onOpened()` if the user navigated away while the camera was opening.
- **Security & Quota Hardening (`PermissionEngine.kt`, `QuotaManager.kt`, `CompanionActivity.kt`)**: Enforced strict agent `allowedPaths` intersection (denying disjoint writes instead of bypassing agent boundaries), added ISO-8601 UTC timestamp parsing for Anthropic `anthropic-ratelimit-requests-reset` headers, and bounded `CompanionActivity.httpPost` stream reads to 4 MB.
- **UI Deletion & Lifecycle Safety (`ProvidersSettingsActivity.kt`, `StandaloneActivity.kt`)**: Added dependency-aware confirmation dialogs before deleting Providers or Model Profiles, cleanly reassigned `defaultManagerProfileId` on deletion, and guarded `StandaloneActivity` background UI callbacks against destroyed activities.

## 5.3.2 — Deep Runtime & Security Audit: Race-Free Foreground Service, Watchdog Reset, Pipe Deadlock & Zip-Bomb Protection

- **Race-Free Foreground Service (`AutonomyForegroundService.kt`, `AutonomyRuntimeHolder.kt`)**: Added atomic `tryBeginRun(projectId)` so rapid double-taps cannot enqueue duplicate runs of the same project, and guarded `ACTION_STOP` so stopping one project never terminates the foreground service while another project is still active.
- **Worker Watchdog False-Positive Fix (`WorkerRuntime.kt`)**: Cleared read-only tool counters alongside `readOnlyCache` whenever a worker mutates files (`write_file`, `apply_patch`, `delete_file`), preventing legitimate post-edit re-reads from tripping the Watchdog loop abort.
- **ExecutionBackend Hardening (`ExecutionBackend.kt`)**: Fixed OS stdout/stderr pipe deadlock in `runLocalProcess` by draining both streams concurrently with bounded buffers; closed XML validation streams and hardened `DocumentBuilderFactory` against XXE; rejected empty `findText` in `applyPatch`; bounded `readFile` stream reads to `maxBytes`.
- **Zip-Bomb / OOM Protection (`ProjectArchiveAndLogs.kt`)**: Replaced unbounded `readBytes()` in `importProject` with bounded chunked readers enforcing the 25 MB limit during streaming and ZIP decompression.
- **Clean Snapshot Rollback & HTTP Hygiene (`LocalGitManager.kt`, `LlmGateway.kt`, `GitHubApi.kt`, `README.md`)**: `checkoutCommit` now validates SHA format and deletes newer orphan files not present in the target snapshot; `UrlConnectionHttpTransport` no longer falls back to `conn.inputStream` on HTTP 4xx/5xx empty error bodies; `GitHubApi.http` always disconnects in `finally`; synced root `README.md` mobile version.

## 5.3.1 — Full-Repository Stability Audit: Merge State Safety, OOM-Safe Image Attachments, Multimodal JSON Guard & Activity State Persistence

- **Autonomous Merge Failure Persistence (`ProjectManagerEngine.kt`)**: Fixed a state bug where a failed Git workspace merge after Supervisor healing left the task permanently stuck in `RUNNING`; it now cleanly persists `FAILED` with `FailureCategory.CONFLICT` and increments `consecutiveFailures`. Raised autonomous cycle `guardRounds` cap from `25` to `40` for large multi-phase projects.
- **OOM-Safe Multimodal Attachments (`ProjectWorkspaceActivity.kt`)**: Capped attachment reads to `15 MB`, added two-pass `BitmapFactory` `inJustDecodeBounds` + power-of-2 `inSampleSize` decoding targeting `1280px`, and recycled intermediate bitmaps so large phone photos/files never trigger `OutOfMemoryError`.
- **OpenAI-Compatible Vision Guard (`LlmGateway.kt`)**: Omitted `response_format: json_object` on multimodal image turns so vision endpoints (OpenRouter, Groq, Ollama) no longer reject screenshot turns with HTTP 400.
- **State Persistence & File Explorer Delete (`MainActivity.kt`, `ProjectWorkspaceActivity.kt`)**: Persisted SAF export targets (`pendingExportProjectId`, `pendingExportLogProjectId`, `pendingExportLogFilter`), current File Explorer directory (`currentBrowseDir`), and chat draft across rotation/process recreation; added a confirmed **Delete File** button inside the file preview sheet.

## 5.3.0 — Live Execution Supervisor (PM ↔ Workers Bridge), Auto-Healing & Built-In YAML Validator

- **Execution Supervisor (`ExecutionSupervisor.kt`, `ProjectManagerEngine.kt`)**: Introduced a dedicated autonomous **Execution Supervisor** sitting between the Project Manager and Workers that monitors every worker failure in real time and autonomously:
  - Self-heals environment-impossible task contracts (e.g., strips impossible local `.apk`/`.aab` deliverables on Android, accepts valid source/CI workflow updates, and coordinates with the Project Manager for remote GitHub Actions builds).
  - Automatically reassigns tasks to an enabled Developer worker when a read-only agent hits `PERMISSION_DENIED`.
  - Normalizes unsupported shell commands (`./gradlew`, `which`, `git`, `act`) to built-in validators (`check-syntax` / `validate-yaml`) and expands overly narrow path scopes.
  - Escalates to the human via `HumanAssistanceQueueStore` ONLY after automated recovery is genuinely exhausted.
- **Built-In `validate-yaml` Validator (`ExecutionBackend.kt`)**: Added native on-device YAML syntax validation so workers validating `.github/workflows/*.yml` succeed cleanly.
- **Planner Environment Hardening (`ProjectManagerEngine.kt`)**: Updated `generateDevelopmentPlan` and `planNextPhase` prompts so the Project Manager never creates impossible local Gradle/APK tasks.
- **Live Supervisor Card (`ProjectWorkspaceActivity.kt`)**: Added an **Execution Supervisor** status card in the **AI Team** tab showing active auto-healing status and latest autonomous decisions, plus full `Project Manager ↔ Execution Supervisor ↔ Workers` links in the Agent Communication Graph.

## 5.2.0 — Hierarchical File Explorer, Multimodal Chat Attachments, Live PM Telemetry & Direct GitHub Links

- **Interactive Folder & File Explorer (`ProjectWorkspaceActivity.kt`)**: Replaced the flat 40-file list in the `Files` tab with a hierarchical folder/file explorer featuring a fixed top toolbar (breadcrumb, **← Up**, **+ New File**, **+ Folder**, **Validate Syntax**), sorted subfolders with file counts, and file rows with icons and sizes.
- **Live Grounded Project Manager & Anti-Hallucination (`ProjectManagerEngine.kt`, `AutonomyRuntimeHolder.kt`)**: Injected an authoritative live project snapshot (exact `done/total` task counts, every task's real status, workspace files, absence of local APK builds, real GitHub repository URL, and real GitHub Actions runs) into every PM Chat turn with strict honesty rules so the PM never reports stale task counts or fabricates local APK builds.
- **Multimodal Image / Screenshot & File Attachments in PM Chat (`LlmGateway.kt`, `ProjectManagerEngine.kt`, `ProjectWorkspaceActivity.kt`)**: Added **Attach Image / File** right in the PM Chat composer with automatic image downscaling/JPEG compression and full multimodal encoding across OpenAI-compatible, Anthropic, and Gemini adapters, plus UTF-8 text/code/log file attachment.
- **Clickable GitHub Repo, Actions & Releases Links (`ProjectWorkspaceActivity.kt`)**: Added **Open on GitHub**, **Copy URL**, **Releases / APKs**, clickable Actions run links, and automatic PM Chat notification with the exact `https://github.com/owner/repo` URL upon binding.

## 5.1.2 — Full-Repo Audit: Failover Hardening, Global GitHub Hub & Push/Poll Actions, Concurrency & UI Safety

- **LLM Failover (`LlmGateway.kt`)**: Extended `completeWithFailover` to also fail over on `AUTH_FAILED` (HTTP 401/403) and `INVALID_RESPONSE` (e.g. HTTP 404 model mismatch) when another healthy backup provider is configured.
- **GitHub Discoverability, Push & Workflow Polling (`MainActivity.kt`, `ProjectWorkspaceActivity.kt`)**:
  - Added a dedicated **GitHub Account & Integrations** card in **Settings** (connect, verify live `@login`, disconnect) and a direct **GitHub** button on every Project card.
  - Masked GitHub token inputs as password fields, fixed local-vs-remote SHA mismatch when dispatching GitHub Actions, added **Push Files to GitHub** (`pushBranchFiles`) and **Refresh Active Workflow Status** (`poll`) directly inside the GitHub & Remote Execution sheet.
- **Service & UI Crash Safety (`AutonomyForegroundService.kt`, `AutonomyRuntimeHolder.kt`, `ProvidersSettingsActivity.kt`, `LibraryActivity.kt`)**:
  - Prevented duplicate concurrent runs of the same project and premature `stopSelf()` while another project is active.
  - Guarded all `Spinner.selectedItemPosition` / `selectedItem` reads against `INVALID_POSITION` / `null`.
  - Added **Auto / Default (Smart Router)** reset option to Agent model assignment and upgraded `LibraryActivity` dialogs and buttons to `Ui5.sheetDialog` + `Ui5.buttonRow`.

## 5.1.1 — Fix Code Reviewer Deadlock, Glob Deliverables, Gemini thought_signature & Log Filter Export

- **QualityGate & Read-Only Code Reviewer (`QualityGate.kt`, `WorkerRuntime.kt`)**: Added glob pattern matching (`**/*.kt`, `*.xml`) for `requiredFiles`, exempted read-only reviewer agents (without `write_file`/`apply_patch`) from the file-change requirement, and added explicit read-only reviewer system guidance so final review tasks complete cleanly instead of deadlocking on permission denials.
- **Gemini 2.5 / 3 Tool Calling (`LlmGateway.kt`)**: Captured `thoughtSignature` from Gemini `functionCall` response parts and echoed it back (with `"skip_thought_signature_validator"` fallback on cross-provider failover), fixing `HTTP 400: Function call is missing a thought_signature`.
- **Diagnostic Log Export (`MainActivity.kt`, `ProjectArchiveAndLogs.kt`)**: `Export .txt` now exports the currently selected filter (`All` / `Errors` / `Tools` / `Commands`) instead of always exporting `All`, and Watchdog nudges are classified as `WARN` rather than `ERROR`.

## 5.1.0 — Projects Hub Overhaul, Full Diagnostic Logs, Project Archive Export/Import, Zero-Nag Auto-Recovery & UI Polish

- **Projects Management Hub (`MainActivity.kt`, `ProjectArchiveAndLogs.kt`)**: Replaced the bare project list with elevated project cards showing status pills, project summary/instructions, progress bar, file/token/error counts, and compact action rows (**Open Workspace**, **Edit Details**, **Full Log**, **Export .zip**, **Delete**), plus overview KPIs and direct **Import .zip / Bundle** support via Android SAF.
- **Full Project Diagnostic Log**: Added `ProjectDiagnosticLogBuilder` (accessible from both the Projects tab and Workspace Events tab) aggregating all execution events, tool calls, validation commands, task failures, agent messages, and live runtime errors with segmented filters (**All / Errors / Tools / Commands**), secret redaction, one-tap copy, and `.txt` export.
- **Zero-Nag Autonomous Recovery (`WorkerRuntime.kt`, `ProjectManagerEngine.kt`, `AutonomyRuntimeHolder.kt`)**:
  - Added read-only tool output caching and self-correcting Watchdog steering so repeated `read_file` / `list_files` calls return cached content + steering instead of prematurely aborting tasks and forcing manual retries.
  - Auto-resumed `PAUSED` tasks on cycle start, added interruptible backoff (`3s`–`10s`) on transient HTTP 429/provider errors, increased default `maxRetriesPerTask` to `3` and `circuitBreakerFailures` to `5`, wired real `AgentObservabilityStore` logging into `ProjectManagerEngine` so the Agent Communication Graph populates live, and fixed the stuck `"Cancelling active workers…"` banner.
- **Professional UI Polish (`Ui5.kt`, `ProvidersSettingsActivity.kt`)**: Fixed invisible light-mode status bar icons (`APPEARANCE_LIGHT_STATUS_BARS`), eliminated giant empty whitespace in short `sheetDialog` popups, added permanent labels above all `Automation Limits` fields, fixed `AUTONOMOUS` metric tile wrapping, and introduced compact `buttonRow` and pill `segmentedControl` components.

## [5.0.0] - 2026-12-06

### GitHub-Native Project Lifecycle, Remote Execution Engine & Optional Android Visual Test Lab (ADR-011)
- **GitHub Project Lifecycle Engine (`GitHubLifecycleEngine.kt`):** Added OAuth 2.0 PKCE helper (zero embedded client secrets) + Keystore-encrypted fine-grained PAT fallback (`TokenVault`), stable numeric `repository_id` bindings (`github_binding.json`), private-by-default idempotent repository creation, durable `OfflineSyncQueue`, Issues, Releases, and Chief Architect-governed Pull Request merging (`mergePullRequestGoverned`).
- **Remote Execution Engine (`RemoteExecutionEngine.kt`):** Added extensible `RemoteExecutionBackend` with `GitHubActionsBackend` — workflow discovery, budget-checked dispatch, live job/artifact monitoring, strict exact-`commitSha` mismatch rejection, zip-slip `ArtifactIntegrityValidator`, and process-death run recovery (`remote_executions.json`).
- **Optional Android Visual Test Lab (`VisualTestLabModule.kt`, `.github/workflows/visual-test-android.yml`):** Declarative-only optional module manager (`modules.json`) with SHA-256 verification, update, instant rollback, and clean uninstall; predefined Android 10–15 test profiles; structured `ScreenshotRecord` provenance; Vision-capable model enforcement (`VisualReviewCoordinator`); and Human-Assisted Device Testing workflow with build-identity verification.
- **Workspace UI & Documentation (`ProjectWorkspaceActivity.kt`, `ADR-011`, `README.md`, `apps/mobile/ROADMAP.md`):** Added progressive-disclosure **GitHub & Remote Execution** and **Android Visual Test Lab** dialogs; added reviewed, SHA-pinned `visual-test-android.yml` workflow; reconciled root `README.md` with Android-first/local-first v5.0.0 and Desktop v5.20.0.
- **Tests:** Added `GitHubRemoteAndVisualLabTest.kt` covering Scenarios A–I (162 total unit tests passing across Gradle `testDebugUnitTest` and `tools/test_mobile_jvm.py`).

## [4.9.2] - 2026-12-06

### Comprehensive Full-Repo Audit & Multi-Provider Reliability Fixes
- **Fixed Timeout & URL Propagation Across ALL 3 Adapters (`LlmGateway.kt`):** `GeminiAdapter`, `AnthropicAdapter`, and `OpenAiCompatibleAdapter` now all enforce `req.connectTimeoutMs`/`req.readTimeoutMs` (eliminating 90s hangs on Gemini/Anthropic `Test Model`), normalize Base URLs on both chat and `/models` test requests, and strip accidental `models/` prefixes on Gemini model IDs.
- **Fixed Multi-Tool Worker Turns on Gemini & Anthropic (`LlmGateway.kt`):** Consecutive `functionResponse` (Gemini) and `tool_result` (Anthropic) turns are now merged into a single `user` turn so parallel tool calls (Economy Mode) never fail with HTTP 400 role-alternation errors; added `responseMimeType = "application/json"` for Gemini `jsonMode`.
- **Hardened Keystore & Skill Import Security (`AndroidSecretVault.kt`, `LibraryActivity.kt`):** `AndroidSecretVault.has()` now verifies the key is actually decryptable; `LibraryActivity.addSkillDialog()` now uses themed `Ui5.sheetDialog` + `Ui5.input` and enforces `SkillSecurityScanner` to block high-risk prompt-injection / credential-exfiltration skills.
- **UI & Desktop Repo Hygiene (`ProvidersSettingsActivity.kt`, `apps/desktop/release_manifest.json`, `install.ps1`):** Fixed mid-word `AUTONOMOUS` wrapping in policy stat tile (`AUTO`), wrapped `testProvider()` in guaranteed loader cleanup, and reconciled Desktop `check_installer_manifest.py` (100% PASS).

## [4.9.1] - 2026-12-06

### Critical On-Device Bug Fixes (Real-Phone Feedback)
- **Fixed HTTP 402/401 Dead-End Loop (`SmartNextActionEngine.kt`, `ProblemRecovery.kt`):** When a task fails due to depleted credits or auth error on one provider and a healthy backup provider (e.g. Google Gemini) is configured, Workspace now promotes **Retry Failed & Continue (<Backup Provider>)** as the primary action instead of trapping the user in a Settings-only loop.
- **Fixed OpenRouter Free Models Discovery 404 (`LlmGateway.kt`, `ModelLifecycleAndDiscovery.kt`, `ProvidersSettingsActivity.kt`):** Added `ProviderUrlNormalizer.normalizeBaseUrl()` to strip accidental `/chat/completions`, `/completions`, or `/models` suffixes from Base URLs (fixing `.../chat/completions/models` 404s), parsed both numeric (`0`) and string (`"0"`) pricing fields, and made the **Filter: Free Models Only** toggle update in-place without stacking dialogs.
- **Fixed Infinite Loading on `Test Model` (`LlmGateway.kt`, `ModelLifecycleAndDiscovery.kt`, `ProvidersSettingsActivity.kt`):** Switched `ProvidersSettingsActivity` to a cached thread pool, bound `Test Model` to a single fast attempt (`10s` connect / `15s` read, `0` retries instead of up to 5.5 minutes across 3 retries), guaranteed loader cleanup on every exit path, and surfaced actionable HTTP 404 model-ID guidance.

## [4.9.0] - 2026-12-06

### Intelligent Model & Skill Ecosystem + Agent Collaboration Observability
- **Provider Editing, Automatic Model Discovery & Structured Testing (`ModelLifecycleAndDiscovery.kt`, `ProvidersSettingsActivity.kt`):**
  - Edit existing Provider Connections (name, Base URL, API key) without deleting them or losing Model Profiles/history; dependency-aware deletion checks (`ConfigDependencyChecker`).
  - `ProviderDiscoveryAdapter` for OpenAI-compatible (incl. OpenRouter pricing), Gemini, and Anthropic with Free/Paid/Free-Tier-Limited classification, Free Models filter, and stale-preserving `ModelCatalogStore`.
  - Low-token `ModelTestRunner` distinguishing HTTP 401 auth errors from 404 model-not-found, persisting reports in `model_tests.json`.
- **Model Intelligence Router & Benchmarks (`ModelIntelligenceRouter.kt`):**
  - 4-dimension confidence-aware evaluation (Capabilities, Task-specific Performance, Operational Reliability, Cost/Quota), hard-constraint filtering before ranking, `AUTO` / `PREFERRED` / `FIXED` policies (never silently substituting `FIXED` models), explainable `ModelRoutingDecision`, and separate `BenchmarkStore`.
- **Skill Intelligence & Security (`SkillIntelligence.kt`):**
  - Agent Skills format (`SKILL.md` YAML frontmatter), `SkillSecurityScanner` blocking prompt-injection/credential-exfiltration/destructive shell patterns with scripts disabled by default on Android, version pinning & rollback (`SkillRegistryStore`), conflict & gap detection (`SkillRouter`).
- **Agent Collaboration Observability (`AgentObservability.kt`, `ProjectWorkspaceActivity.kt`):**
  - Structured, secret-redacted `AgentMessage` persistence (`agent_comms.json`, bounded to 500 messages) with optional payload purge keeping metadata.
  - Real-edge-only `CommunicationGraphBuilder`, read-only non-deterministic `MissionReplayBuilder`, and sample-size-aware `CollaborationAnalyticsEngine` integrated into the Workspace Events tab.
- **Tests:** Added `EcosystemAndObservabilityTest.kt` (156 total unit tests passing across Gradle `testDebugUnitTest` and `tools/test_mobile_jvm.py`).

## [4.8.0] - 2026-12-05

### Project Intelligence, Architecture Governance & Autonomous Engineering Foundation
- **Persistent Project Knowledge Graph (`ProjectIntelligence.kt`):** Separates deterministically observed code facts (`CodeFileFact`: paths, SHA-256 hashes, packages, imports, classes/functions, layers, test flags) from semantic knowledge (`SemanticFeatureNode`, `ModuleResponsibility`, `TechnicalDebtItem`) with confidence, evidence, staleness detection, reverse-dependency queries, and 5 complementary views (Architecture Tree, Dependency Graph, Feature Map, Module Catalog, ADR History).
- **Chief Architect Role, Persistent ADRs & Change Impact Governance (`ArchitectureGovernance.kt`):**
  - Enforces a deterministic `RolePermissionMatrix` between Project Manager, Chief Architect, Worker, and Project Owner (PM cannot silently override rejected architecture; Chief Architect cannot expand product scope; disagreements escalate to P0 Human Assistance Requests).
  - Append-only `AdrStore` (`adrs.json`, schema v1) with full supersession history preservation.
  - `ChangeImpactAnalyzer` computing affected modules/features, reverse dependents, relevant tests, protected contracts, and ADR conflicts.
  - Multi-Dimensional `ArchitectureHealthAnalyzer` across 8 evidence-based dimensions (Build/Syntax, Test, Architecture, Dependency, Documentation Consistency, Security secret scan, Maintainability, Feature Integrity) without meaningless single global scores.
- **Cross-Model Mission Continuity & Verification Registry (`MissionContinuity.kt`):**
  - Durable `MissionState` (`missions.json`, schema v1) with process-death recovery (`recoverInterruptedMissions()`) and bounded `ContextPackageBuilder` so replacement models resume seamlessly without relying on prior chat history.
  - Revision-traceable `VerificationStore` (`verifications.json`) distinguishing `NOT_RUN`, `PASSED`, `FAILED`, `PARTIAL`, and `BLOCKED_ENV` (never treating `NOT_RUN` as passed) plus `WorkerPerformanceAnalyzer`.
- **Model Capability Registry & Asynchronous Human Assistance Queue (`CapabilityAndAssistance.kt`):**
  - Provider/model/endpoint-scoped `CapabilityRegistryStore` (`capabilities.json`) with `SUPPORTED` / `UNSUPPORTED` / `UNKNOWN` states and `CapabilityRouter`.
  - Non-blocking `HumanAssistanceQueueStore` (`assistance_queue.json`) with `P0`–`P3` priorities, batching, and full Image Generation Request workflow with PNG/JPEG/WEBP magic-byte validation.
- **Workspace Integration (`ProjectWorkspaceActivity.kt`, `AutonomyRuntimeHolder.kt`):** Progressive-disclosure **Architecture & Knowledge Graph** explorer (all 5 views + Multi-Dimensional Health) and **Human Assistance Queue** viewer.
- **Benchmark & Tests:** Added `LargeProjectBenchmarkTest.kt` covering all 12 large-project management scenarios (151 total unit tests passing across Gradle `testDebugUnitTest` and `tools/test_mobile_jvm.py`).

## [4.7.0] - 2026-12-05

### Workbench Next — Reliability, Actionable Error Recovery, Automation & Performance
- **Centralized Actionable Error & Guided Recovery (`ProblemRecovery.kt`, `Ui5.problemDialog`):** Replaced raw error popups with structured `UserFacingProblem` dialogs featuring plain-language explanations, explicit data-safety guarantees, likely causes, one-tap recovery actions, and expandable technical details + diagnostic IDs (`DIAG-*`).
- **Unified Smart Next Action Engine & Automatic Readiness Check (`SmartNextActionEngine.kt`, `MainActivity.kt`, `ProjectWorkspaceActivity.kt`):** Home and Project Workspace now share a single state-aware recommendation engine and run deterministic pre-flight readiness checks (API keys, provider cooldowns, enabled workers, DAG cycles, storage, budget) before launching autonomous runs.
- **Actionable Project Health Audit (`ProjectHealth.kt`, `Ui5.healthAuditDialog`):** Separates Verified Failures, Warnings, Unknown Conditions, and Recommendations with direct one-tap fix buttons; honestly reports `NOT_VERIFIED` when no workspace checks have run; executes off the main thread.
- **Reliability & Automation Fixes (`WorkerRuntime.kt`, `ProjectManagerEngine.kt`, `AutonomyForegroundService.kt`, `WorkspaceRegistry.kt`):**
  - Added Intelligent Worker Watchdog to stop repeated identical tool-call loops and consecutive permission denials instead of burning 12 turns.
  - Fixed missing auto-failover in `generateDevelopmentPlan()` and `planNextPhase()`.
  - Wired automatic interrupted-task recovery (`recoverInterruptedTasks()`) at run start and enabled-worker fallback when a task's assigned agent is disabled.
  - Persisted foreground service failures into project events + `AutonomyRuntimeHolder` with a tappable recovery notification.
  - Bounded `events` (300) and `usage` (500) history to prevent unbounded state growth.
- **Performance, Accessibility & Lint (`MissionMapView.kt`, `TimelineView.kt`, `BottomBar5.kt`, `StrictJson.kt`, `Ui5.kt`, `ProvidersSettingsActivity.kt`):**
  - Eliminated all 5 `DrawAllocation` lint warnings, `DefaultLocale`, `ViewConstructor`, and `Overdraw` warnings.
  - Eliminated redundant full-screen redraws during workspace live polling (redraws only when `stateRevision` or `liveStatus` changes) and fixed `MainActivity` executor shutdown.
  - Enforced 48dp minimum touch targets on buttons/chips, added TalkBack `contentDescription` on badges/chips/MissionMap/loaders, added Smart Troubleshooting Center in Events tab, and added Contextual Setup Help in Provider Settings.
- **Tests:** Added `ProblemRecoveryAndAutomationTest.kt` (147 total unit tests passing across Gradle `testDebugUnitTest` and `tools/test_mobile_jvm.py`).

## [4.6.0] - 2026-12-05

### Smart API Quota Tracker, Auto-Failover & Free-Tier Economy Mode
- **Real-Time Quota & Credit Tracking (`QuotaManager.kt`, `LlmGateway.kt`):** Captures HTTP rate-limit headers (`X-RateLimit-Limit`, `X-RateLimit-Remaining`, `X-RateLimit-Reset`, `Retry-After`) and OpenRouter 429 JSON `metadata.headers` + `/auth/key` credit balances (`limit_remaining`, `usage`).
- **Automatic Multi-API Failover (`LlmGateway.completeWithFailover`, `ProviderRouter`):** When a provider hits HTTP 429, 402 (insufficient credits), 5xx, or timeout, Workbench marks its exact cooldown reset time and seamlessly switches to the next healthy backup provider/model in priority order — without failing the task or losing work.
- **Free-Tier Request Saver (Economy Mode):** Enabled by default; instructs workers to batch `write_file` tool calls in fewer turns and avoids wasting retries on daily-quota 429 errors.
- **API Pool & Quota Control Center (`ProvidersSettingsActivity.kt`, `ProjectWorkspaceActivity.kt`):** Live remaining-quota progress bars, OpenRouter credit display, exact reset countdown (`Resets in Xh Ym`), failover priority promotion, cooldown reset button, and an in-workspace **Add Backup Free API** alert when all APIs are rate-limited.
- **Tests:** Expanded `AutonomyPlatformTest` (140 total tests passing across Gradle `testDebugUnitTest` and `tools/test_mobile_jvm.py`).

## [4.5.0] - 2026-12-05

### Root-Cause Fixes — Syntax Scanner, Silent Circuit Breaker, Missing-Deliverable Nudge & Clear Role Lanes
- **Fixed false-positive `unclosed '{'` in `check-syntax` (`ExecutionBackend.kt`):** Replaced naive character loop in `checkDelimiterBalance` with a proper scanner that skips `//` and `#` line comments, nested `/* ... */` block comments, and triple-quoted raw strings so apostrophes in comments (e.g. `// Don't divide by zero`) never break brace matching.
- **Fixed silent circuit-breaker stall (`ProjectManagerEngine.kt`, `ProjectWorkspaceActivity.kt`):** `runAutonomousCycle()` now resets `consecutiveFailures` on manual start; added `retryFailedTasks()` and a prominent **NEEDS ATTENTION** error summary banner with **Retry Failed & Continue Building** so failures are never silent.
- **Prevented empty-delivery failures (`WorkerRuntime.kt`):** Increased `maxToolTurns` to 12 and added an automatic in-attempt nudge when a worker stops before writing required deliverable files.
- **Clearer Mission Map explanation:** Clarified that lanes represent AI roles (Developer, QA, etc.) that automatically share your configured 1 API/model, and deduplicated repeated Gate/Error text on task cards.

## [4.4.1] - 2026-12-05

### Root-Cause Fix — Worker Read Scope vs Write Scope (`PermissionEngine.kt`, `QualityGate.kt`, `ExecutionBackend.kt`)
- **Fixed `Permission denied for read_file: Path 'PROJECT_SPEC.md' is outside allowed scope`:** Separated read-only workspace access from narrow task write scopes. Workers can now freely read `PROJECT_SPEC.md`, `ARCHITECTURE.md`, and cross-module source files anywhere inside the authorized project workspace (with full path-traversal protection still enforced), while `write_file`, `apply_patch`, and `delete_file` strictly enforce `allowedPaths` + `requiredFiles`.
- **Fixed `list_files` with `.` / `./`:** Normalized root dot paths in `PermissionEngine` and `AndroidLocalExecutionBackend`.

## [4.4.0] - 2026-12-05

### Animated Loading Indicators & Power Developer Tools
- **60fps Animated Loading System (`Ui5Loading.kt`):** Added `LoadingShimmerBar` (glowing indeterminate sweep bar), `TypingDotsView` (animated 3-dot wave), and `LiveStageLoader` (multi-stage progress card with live elapsed timer `0.0s`, stage transitions like *Sending request* → *Waiting for response* → *Receiving stream*, and Reduce Motion support) across PM Chat, Build Plan generation, Autonomous Runs, ZIP Export, and API Connection Tests.
- **Smart Quick-Reply Chips (`ProjectWorkspaceActivity.kt`):** Tappable context-aware quick-reply pills above the PM Chat input box speed up answering clarification questions on a phone keyboard.
- **Starter Project Blueprints (`ProjectHealth.kt`, `MainActivity.kt`):** One-tap blueprints (Android Kotlin App, Python CLI, Web App, Backend REST API, Blank) pre-configure project instructions on creation.
- **Global Code Search, Color-Coded Diff Viewer & Project Health Audit (`ProjectHealthAudit`, `LocalGitManager.diffAgainstCommit`, `Ui5Extras.diffView`):** Search symbols across all project files, inspect green/red unified diffs against the last commit, run a 0–100% automated Project Health Audit, and copy any file's code to the clipboard in one tap.
- **Tests:** Expanded `AutonomyPlatformTest` (139 total tests passing across both Gradle `testDebugUnitTest` and `tools/test_mobile_jvm.py`).

## [4.3.0] - 2026-12-05

### Guided 5-Step Flow, Post-Completion Loop, ZIP Export & Sheet Dialog Fix
- **Fixed `Inspect N Changed File(s)` dialog bug (`Ui5.sheetDialog`):** Changed dialog container height from `WRAP_CONTENT` to `MATCH_PARENT` with `isFillViewport = true` so the inner `ScrollView` never collapses to 0px and all file buttons are immediately visible and tappable.
- **Persistent 5-Step Smart Next-Step Guidance Banner (`ProjectWorkspaceActivity.kt`):** Shows your exact stage (`Step 1/5` → `Step 5/5`) across all tabs with one clear primary action button so you never hit a dead end.
- **Post-Completion Loop (`ProjectManagerEngine.planNextPhase` + automatic chat handoff):** When tasks complete, the Project Manager automatically posts a completion summary into `PM Chat` and offers **Plan Next Phase (Continue Building)**, **Export Project as ZIP**, and **Browse Project Files**.
- **Full End-to-End Plan Prompt:** Updated `generateDevelopmentPlan()` to decompose approved specs into 3–6 concrete end-to-end tasks instead of stopping at a single Setup task.
- **Zero-Friction Single-Model Readiness (`ProvidersSettingsActivity.kt`):** Displays a clear `READY TO BUILD` banner and **Done — Back to Project** button as soon as 1 provider and 1 model are configured, plus automatic navigation to **AI Team** when launching workers.

## [4.2.0] - 2026-12-05

### On-Device Visual & Technical Fixes (Real-Phone Feedback Pass)
- **Fixed `Vv1.0` Mission Map label & left-edge clipping (`MissionBridge.kt`, `MissionMapView.kt`):** Version label now renders cleanly as `V1.0` instead of `Vv1.0`, and `MissionMapView` auto-fits initial zoom to screen width so the full `PROJECT START` capsule through lane chevrons fits cleanly on narrow phones without clipping.
- **Explicit `SANS_SERIF` typography (`Ui5.kt`, `MainActivity.kt`, `MissionMapView.kt`):** Eliminates serif font fallback on OEM Android skins (MIUI/HyperOS).
- **Midnight/Daylight themed sheet dialogs & Markdown renderer (`Ui5.sheetDialog`, `Ui5.markdownView`):** Replaces flat grey system `AlertDialog` popups with custom themed dialogs and formatted Markdown rendering for `PROJECT_SPEC.md` and `.md` files.
- **Fixed worker token usage persistence (`WorkerRuntime.kt`, `ProjectManagerEngine.kt`):** Every worker LLM call's token usage and cost are now persisted into `ProjectAutonomousState.usage` (previously only PM chat usage was saved).
- **Flicker-free workspace tabs & per-task file inspector (`ProjectWorkspaceActivity.kt`):** Equal-width segmented tab bar switches tabs in-place without `recreate()` flashing; task cards now show the actual resolved model name and an **Inspect N Changed File(s)** button; KPI header displays formatted token count when model pricing is zero.

## [4.1.0] - 2026-12-05

### Technical & Visual Polish — Live Streaming, Embedded Mission Map & Multi-Turn Tool Wire Fixes
- **Phone-first visual system (`Ui5.kt`):** Added high-contrast Midnight/Daylight rounded inputs (`Ui5.input`), color-coded status pill badges (`Ui5.badge`), KPI metric tiles (`Ui5.statRow`), horizontal progress bars (`Ui5.progressBar`), chat bubbles (`Ui5.chatBubble`), and hairline dividers.
- **Live Streaming & Auto-Refreshing Workspace (`ProjectWorkspaceActivity.kt`):** Project Manager chat now renders phone-first chat bubbles with live token streaming; the AI Team tab embeds a live `MissionMapView` canvas via `AutonomyMissionBridge`, auto-polls live background worker status from `AutonomyForegroundService`, and shows real-time KPI progress.
- **Full Files & Git Controls:** Create/edit workspace files directly on phone, create/switch safe project branches, and tap any local snapshot commit to restore it.
- **1-Tap Provider Presets & Limits (`ProvidersSettingsActivity.kt`):** Quick-add presets for OpenAI, Anthropic, Google Gemini, OpenRouter, DeepSeek, Groq, and Ollama LAN, plus editable parallel worker caps, budget limits, and retry limits.
- **Multi-turn tool wire bug fixes (`LlmGateway.kt`):** Fixed `AnthropicAdapter` (`tool_use` / `tool_result` blocks with `tool_use_id`) and `GeminiAdapter` (`functionCall` / `functionResponse` parts) so multi-turn worker tool loops conform strictly to each provider's native API schema.
- **Tests:** Expanded `AutonomyPlatformTest` (138 total tests passing across both Gradle `testDebugUnitTest` and `tools/test_mobile_jvm.py`).

## [4.0.0] - 2026-12-05

### Autonomous, Local-First, Multi-Agent Android Development Platform (ADR-010)
- **Phone-first, local-first architecture:** Android is now an independent multi-agent development host without requiring a desktop computer, OpenHands server, or Cloudflare account. Existing Standalone (`state.json`), `aiwb-bundle.v1`, Mission Map, and Desktop Companion remain preserved.
- **Multi-provider LLM Gateway (`autonomy/LlmGateway.kt`):** Separate **Provider Connections** (OpenAI-compatible, Anthropic, Gemini) and **Model Profiles**, SSE streaming, connection tests, model discovery, retry/backoff, error classification, and token/cost accounting.
- **Android Keystore credential security (`AndroidSecretVault.kt`, `autonomy/SecretVault.kt`):** Provider API keys are encrypted at rest with AES-256-GCM in Android Keystore, never stored in project JSON, never logged (`LogRedactor`), and never exposed to workers.
- **AI Project Manager & DAG Orchestrator (`autonomy/ProjectManagerEngine.kt`, `TaskScheduler.kt`):** Persistent Project Manager chat with intelligent requirement clarification, structured `ProjectSpec` + Markdown artifacts (`PROJECT_SPEC.md`, `ARCHITECTURE.md`, `DECISIONS.md`, `TASKS.md`, `CHANGELOG.md`), explicit specification approval gate, dependency-aware DAG planning, bounded parallel execution, retry limits, circuit breaker, and stale-attempt revision guards.
- **Worker Runtime & Skill Registry (`autonomy/WorkerRuntime.kt`, `WorkspaceRegistry.kt`):** 6 reusable default Agent Templates (Software Architect, Developer, Debugger, Code Reviewer, QA / Tester, Documentation Writer), configurable Skill Registry, compact `TaskBrief` generation, real multi-turn tool calling, real cancellation, and structured `ExecutionEvent`s.
- **Real Local Android Execution & Git Isolation (`autonomy/ExecutionBackend.kt`, `LocalGitManager.kt`, `PermissionEngine.kt`, `QualityGate.kt`):** Modular `ExecutionBackend` interface (`ANDROID_LOCAL` + future remote sandbox extensibility), real sandboxed file ops with path-traversal protection, built-in Android validators (`check-syntax`, `validate-json`, `validate-xml`, `check-files`, `grep`, `wc`, `tree`), allowlisted process execution with honest `UNSUPPORTED_ON_DEVICE` reporting, per-task isolated workspaces, SHA-256 conflict detection, atomic backup/restore/rollback, evidence-based Quality Gate, and deterministic Autonomy Policies (`MANUAL` / `SUPERVISED` / `AUTONOMOUS`).
- **Phone-first UI & Foreground Execution:** `ProjectWorkspaceActivity` (PM Chat · AI Team · Files & Git · Events), `ProvidersSettingsActivity`, `LibraryActivity`, `AutonomyForegroundService`, and crash/restart recovery (`recoverInterruptedTasks`).
- **Bug fix:** Fixed unescaped apostrophes in `res/values/strings.xml` (`clock_skew`) that previously broke `mergeDebugResources`.
- **Tests:** Added `AutonomyPlatformTest` covering API adapters, streaming, retries, secret redaction, permission boundaries, local execution, Git isolation/conflicts/backups, crash recovery, and the full mandatory 21-step end-to-end acceptance scenario.

## [3.1.0] - 2026-10-22

### Mission Map on the phone (Roadmap 6.1.0)
- **Parallel timelines:** each project now opens with the desktop's Mission Map — a green PROJECT START capsule, the gold
  source node, curved branches to one numbered green hexagon per AI, one lane per AI and one circle per task in its
  version's column (done = green tick, active = glowing blue, blocked, needs a decision, idle = grey), dashed version
  columns with monospace labels and a chevron at each lane's end. Drawn anti-aliased on a Canvas, in Midnight or Daylight.
- **Touch:** pinch to zoom, drag to pan, tap a circle for its title and status.
- **Long press = the desktop's four-item menu:** COPY PROMPT · SEND PROMPT · GET AI RESPONSE · MARK AS DONE. Each item is
  enabled only when the guided loop offers that action for the task right now; a disabled item says why.
- **Motion:** active circles pulse softly; the pulse stops when Android's "Remove animations" (Reduce motion) is on.
- **Same map as the desktop:** `core/MissionModel.kt` is a port of the desktop `mission_model`; `MissionModelTest`
  builds every case of the shared fixture `packages/contracts/fixtures/mission/mission-map.v1.json` (written from the
  desktop by `tools/gen_mission_fixture.py`, kept fresh by desktop `test_mission_fixture`) and must return the exact same data.
- `docs/UI_MAP.md` has a mobile section (bottom bar, Mission Map, task menu), checked against the desktop design tree.
- Tests: `MissionModelTest`, `TaskMenuTest`.

## [3.0.0] - 2026-10-22

### Mobile theme — the "Mission Map" look on the phone (Roadmap 6.0.0)

- **Shared tokens:** `packages/design/tokens5.json` is the desktop `tokens5.py` written out (colours of Midnight and
  Daylight, type scale, geometry, motion, the five rail destinations). `core/Tokens5.kt` holds the same values;
  `Tokens5Test` fails if the phone and the JSON differ, and desktop `test_shared_tokens` fails if the JSON and the
  desktop differ — one palette for both apps.
- **Midnight is the default**, Daylight mirrors every role (`Theme.AIWB.Midnight` / `Theme.AIWB.Daylight`); text keeps
  WCAG ≥ 7:1 on every surface in both themes.
- **New shell:** a bottom bar with the desktop rail's five destinations — Home · Projects · Agents · History ·
  Settings — drawn anti-aliased with the same line icons and an active pill. Home continues the last project,
  Projects lists and opens projects (Standalone), Agents pairs with the desktop (Companion), History lists the
  published releases, Settings has the theme switch and the build provenance.
- Cards, caps labels, titles and rounded buttons in the desktop's visual language (`Ui5`); Standalone, Companion and
  the project timeline draw with token colours (no hard-coded colour left in the views).
- Tests: `Tokens5Test`, `Shell5Test`.

## [2.0.0] - 2026-10-20

### The whole algorithm — gate (Roadmap 4.7.0, every node F1–F28)

- `AlgorithmE2ETest` (JVM): the owner's whole flowchart end to end, through the Guide only, with three scripted AIs
  (core, desktop, mobile) working in parallel under a scripted project manager. It walks troubleshooting
  (F13 no → F14 → F15 → F11), the emergency branch (F21 yes → F10), the releases 0.1.0 / 0.2.0 / 0.2.1
  (F23 yes → F24), "no release needed" (F23 no → F25), the next stage (F25 yes → F10), completion, expansion
  (F27 yes → F1) and archive (F27 no → F28).
- Every edge counts only when its own evidence (flowchart node, timeline events, state) was observed; the test
  requires 100 % of the 32 edges of `project-flow.v1` — the same story as desktop `test_algorithm_e2e.py`.
- User guide: the whole algorithm (F1–F28) and the NOT RUN list.

## [1.7.0] - 2026-10-20

### Completion, expansion or archive (Roadmap 4.6.0, flowchart F26–F28)

- `core/Closeout.kt` (port of desktop `closeout.py`): **F26** announce completion only after the project manager's
  "complete" decision with no open task; the summary (tasks, milestones, released versions with evidence, files) is
  built from state and put on the timeline (`project_completed`).
- **F27** expand: the finished cycle is kept in `settings.flow.history`, the cycle number grows, and an expansion
  prompt (history + the user's idea + manager format) goes to the project-manager chat.
- **F28** archive: the final `aiwb-bundle.v1` is written to `archive/`; `ProjectStore.transaction` then refuses every
  write except **Reopen**.
- Guide: the closeout steps replace every other step at the end of the algorithm.
- `CloseoutTest`: announce, expand, archive read-only, reopen.

## [1.6.0] - 2026-10-20

### GitHub integration — the blue nodes (Roadmap 4.5.0, flowchart F3, F22–F24)

- `core/Repo.kt`: connect the project repository (F3) on its own branch `aiwb/<project>`. Workbench never writes `main`, `master`, `develop`, `development` or `trunk`. Approved (integrated) files are saved (F22). A version whose milestones are all accepted is detected (F23) and published as a tag plus a GitHub Release (F24).
- `core/GitHubApi.kt`: a small GitHub REST client. It makes one atomic Git Data commit, fast-forward only (`force=false`), and its transport is injectable for tests.
- `TokenVault`: the optional GitHub token is encrypted with an AES-256-GCM key in the Android Keystore. It is never exported or shown again.
- Every GitHub write needs confirmation: a dialog shows exactly what will be sent, and the request runs off the UI thread only after **Send**.
- Without a token, every GitHub step shows exact manual instructions and then "Record …" (repository, commit SHA, release), so there is never a dead end.
- `RepoTest`: shared fixture `packages/contracts/fixtures/repo/github-flow.v1.json`, manual mode, and token mode against a fake GitHub.

## [1.5.0] - 2026-10-20

### Status report and the project manager's decision (Roadmap 4.4.0, flowchart F18–F21, F25)

- `core/Report.kt`: the manager update is now a **status report**. It lists the files added since the last report, finished tasks, stuck tasks (escalated / blocked / waiting for a decision) and the repository / release facts.
- Decision contract in the manager's block: `roadmap_remaining` (true/false) and `emergency_tasks` (`{"ref", "blocks"}`).
- Routing: **emergency** → the task gets priority `critical` and the `emergency` flag, the tasks it blocks wait for it, and it is dispatched first (F10). **Stage left** → next wave (F10). **Nothing left** → F26 completion. A plan with zero operations is accepted only as the decision "nothing left".
- `ReportTest`: shared fixture `packages/contracts/fixtures/report/pm-decision.v1.json` and all three branches.

## [1.4.0] - 2026-10-20
### User approval and project files (Roadmap 4.3.0, flowchart F16–F17)
- `core/Files.kt`: each project has a file space. Files of a pasted delivery are only staged (safe, in-scope paths);
  **accepting the delivery** writes them, backs up the old content and adds `files_integrated` to the timeline.
- **Project files** screen: file list, read-only preview, **Export files as ZIP** / **Import files from ZIP**
  (an archive with an unsafe entry is refused as a whole).
- The smart check and staging honour the task's `scope.include` (not only `allowed_paths`).
- `FilesTest`: shared fixture `packages/contracts/fixtures/files/safe-paths.v1.json`, staging, integration, ZIP round-trip.

## [1.3.0] - 2026-10-20
### Smart output check and troubleshooting prompt (Roadmap 4.2.0, flowchart F13–F15)
- `core/Diagnose.kt`: every pasted delivery is checked for cut-off blocks, missing manifest, wrong attempt, unsafe or
  out-of-scope paths, empty files, missing deliverables, failed outcome, copy damage (no four-backtick fence, lost
  Python indentation) and unverified test claims.
- **Build the troubleshooting prompt**: the same AI gets only the problems found; after three prompts the task is
  blocked and handed to the project manager (correction C1).
- `DiagnoseTest`: the shared corpus `packages/contracts/fixtures/diagnose/` (same codes as the desktop) and the loop.

## [1.2.0] - 2026-10-20

### Parallel paths and the dispatch desk (Roadmap 4.1.0, flowchart F9–F12)
- `core/Waves.kt`: lanes (open tasks per AI), dependency waves (cycles and dead prerequisites reported, never
  looped over) and the dispatch desk.
- Prompts are offered only for tasks of the current wave and never for more chats than *number of AIs*; the first
  prompts are spread over the AI lanes, the rest wait for a free chat.
- **Prepare all prompts**: one tap makes the prompt for every task of the wave.
- Phase bar shows open chats / limit and waves left.
- `WavesTest` (same cases as the desktop).

## [1.1.0] - 2026-10-20

### Owner's algorithm, nodes F1–F8 (Roadmap 4.0.0)
- `core/Flow.kt`: the owner's flowchart as data (`project-flow.v1`: nodes F1–F28, kind app/user/github, phases,
  edges) and `Flow.current(state)` — which node the project is at, derived from the saved state only.
- **Start the project** form: name, goal, platform, constraints and number of AI chats you can use at the same
  time (flowchart F4). Starting writes a `project_started` event to the timeline (F2) and builds the Project
  Charter prompt (F5) with the name and brief.
- Phase bar above the next step: where the project is in the flowchart.
- Number keyboard for the "number of AIs" field.
- `FlowTest`: contract fixture parity and an F1–F8 walk.

## [1.0.1] - 2026-10-20

### Fixes from the first phone test (standalone mode stuck after step 1)
- **Verify step no longer traps the user.** It showed one action with an unlabelled `result` field, so the only
  outcome was "Error: result is required". Now: *Tests/build passed…*, *Tests/build failed…* and
  *I can't run tests — accept on review…* buttons. The last one never fakes evidence: the task is accepted on
  review alone, its policy becomes `manual_review`, a `validation_waiver` with `result: not_run` and a
  "validation NOT RUN" flag are kept, and the timeline shows a `validation_waived` event.
- Every input field has a hint (what to type, and whether it is optional); `record_validation` accepts
  ok/yes/pass/fail words.
- **Project settings**: goal and *how many AI chats you will follow at the same time* (1–12). This number goes
  into the Project Charter prompt; the project manager sizes the team inside it.
- **Project overview**: AI team, tasks with status and owner, versions, and the charter's questions for you.
- Errors are shown in red at the top and the page scrolls to them.
- Timeline: version labels at the same time are stacked instead of drawn over each other (the "0.1.0" knot).
- Prompts ask the AI to wrap every file in a four-backtick fence: chat apps strip indentation and backticks
  from text outside code blocks when it is copied (seen in a real Gemini answer).

### Validation
- `VerifyStepTest` (JVM): one-tap verify, honest waiver, team-size setting, four-backtick fence parsing.
- NOT RUN: on a physical phone.

## [1.0.0] - 2026-10-19

### Standalone mode (roadmap mobile 1.0.0 + 3.8.0)
- The phone no longer needs the desktop: **Standalone mode** keeps projects in app-private storage, in the same V2
  project document as the desktop.
- Kotlin core (`core/`): `StrictJson` (RFC 8259, output byte-identical to Python `json.dumps`), `Normalize` and
  `Intake` (same normalizer and AIWB blocks as the desktop, shared corpus), `State`/`ProjectStore` (transactions,
  backups), `Charter` (prompt, validation, fix prompt, reviewed import), `Project` (proposals, tasks, handoffs,
  evidence policy, decisions, milestones, versions), `Prompts`, `Guide` (guided loop: a next step for every state)
  and `Timeline` (lanes per AI, importance, version lines).
- UI: project list, *next step* card with its actions, paste-an-answer box (charter, manager proposal or task
  answer is recognised automatically), visual timeline with pinch zoom/pan/tap, and project bundle
  import/export (`aiwb-bundle.v1`) through the system file picker. Bundles are never merged; a backup is kept.
- Mobile Companion (pairing with the desktop) is unchanged.

### Validation
- JVM tests on the shared fixtures: `IntakeCorpusTest`, `BundleContractTest` (desktop bundle read, byte-identical
  re-export, newer/older/diverged, damage) and `StandaloneLoopTest` (from charter to a released version without a
  dead end; model claims never count as validation).
- NOT RUN: the standalone loop on a physical phone.

## [0.4.0] - 2026-10-19

### Pairing with QR (roadmap 3.7.0 + mobile 0.4.0)
- **Built-in QR scanner** (Camera2 + ZXing core): Mobile Companion → *Scan QR code* reads the code shown in
  Workbench Desktop 3.7.0 → Mobile Companion and pairs at once. The camera permission is optional.
- **Deep link** `aiwb://pair?h=<ipv4>&p=<port>&k=<code>`: scanning the desktop QR with the system camera opens
  the app directly on the pairing step.
- **Short manual code**: desktop address + 16 Base32 characters (`ABCD-EFGH-IJKL-MNOP`, 80 bits; case, spaces and
  dashes are ignored; 0/1/8 are read as O/I/B). Valid 10 minutes, single use; the desktop cancels it after 5 wrong
  attempts.
- The raw code never travels over the network: the envelope key and the pairing id are derived from it with
  HMAC-SHA256 (`companion-pairing.v2`). The old `aiwb1:` codes are no longer accepted (desktop 3.7.0 required).

### Validation
- `PairingContractTest`: the shared `packages/contracts/vectors/companion-pairing.v2.json` vectors (same as the
  desktop's `test_qr_pairing`), invalid codes/links, and ZXing decoding of the QR matrix produced by the desktop's
  pure-Python encoder (several scales and a padded camera row stride).
- NOT RUN: scanning on a physical phone.

## [0.3.0] - 2026-10-18

### Mobile Companion (Integration Spec §11, P3.1–P3.3)
- New **Mobile Companion** screen: pair with AI Workbench Desktop 2.2.0 on the same local network using the
  one-time code shown on the desktop; the desktop user approves the phone.
- View project summary, next action, warnings, tasks and recent builds; create a task and submit a model
  answer to the desktop Inbox when the desktop granted that permission. Preview/Apply/Run stay on the desktop.
- `CompanionCrypto` implements envelope v1 byte-for-byte like the desktop (shared vectors); the client only
  connects to private-LAN/loopback IPv4 addresses; the device key stays in app-private storage.
- Network security config: system CAs only; local cleartext transport carries only sealed envelopes.

## [0.2.2] - 2026-10-18

### Release pipeline fix
- The signed release build ran `testReleaseUnitTest`, which AGP 9 no longer creates by default (unit tests are generated for the tested build type only), so the `mobile-v0.2.1` release job failed before publishing anything. The release workflow now runs `testDebugUnitTest` together with `assembleRelease bundleRelease`. 0.2.2 is the first published build with AGP 9.4.1 + Gradle 9.8.1 + built-in Kotlin.

## [0.2.1] - 2026-10-18
### Tooling migration (roadmap mobile 0.2.x-tooling)
- Android Gradle Plugin 8.7.3 → **9.4.1** together with Gradle **9.8.1** in one change (AGP 8.x does not
  run on Gradle 9.8, which is why Dependabot PRs #2, #5 and #8 broke the build).
- Kotlin now comes from AGP 9 **built-in Kotlin** (bundled KGP); the separate
  `org.jetbrains.kotlin.android` plugin and the removed `kotlinOptions` block are gone; JVM target follows
  `compileOptions` (Java 17).
- No functional app change; unit tests, lint and the debug/release builds run unchanged in CI.

## [0.1.0] - 2026-10-17
### Proof-of-build (roadmap v1.14.11 step)
- First Android app in the monorepo (`apps/mobile/android`, Kotlin, no third-party runtime dependencies).
- Shows exact build provenance: versionName/versionCode, channel, commit SHA and ref baked in by CI.
- "Check latest releases": reads this repository's GitHub Releases, shows latest Desktop (Windows) and Mobile versions, offers the Setup.bat / APK download and detects a newer mobile version.
- Only `https://github.com/` links are opened; INTERNET is the only permission; no cleartext, no backup.
- English and Persian UI.
- Companion features (pairing with desktop, tasks, prompts) are **not** included yet.
