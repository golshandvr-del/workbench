# AGENT_STATE.md — Autonomous Project Evolution Engine

## 1. Mission Overview
Continuous autonomous engineering, architecture hardening, deep quality assurance, and high-value product evolution of **AI Workbench** (`golshandvr-del/workbench`) across Android Mobile (`apps/mobile`, now **v5.6.0 / versionCode=42**) and Desktop (`apps/desktop`, **v5.20.0**).

## 2. Current Project State
- **Branch:** `main`
- **Mobile Version:** `5.6.0` (`versionCode=42`) — 77 main Kotlin files, 26 test files (**177 JVM unit tests OK**), Gradle `testDebugUnitTest lint assembleDebug` **BUILD SUCCESSFUL** (0 Lint errors).
- **Desktop Version:** `5.20.0` — 149 Python files (0 syntax errors), 40/40 non-GUI headless test modules PASS (45 GUI test modules require Windows/Tkinter, verified in GitHub Actions `ci.yml`).
- **CI/CD:** 4 workflows (`ci.yml`, `release-desktop.yml`, `release-mobile.yml`, `visual-test-android.yml`) — all passing.

## 3. Architecture Map
- **Android UI Shell:** `MainActivity` (Home, Projects Hub with status filters & cloning, Agents, Global Mission Control History, Settings), `ProjectWorkspaceActivity` (PM Chat + multimodal attachments, AI Team + live Execution Supervisor + Human Assistance card + Mission Map, Hierarchical File Explorer, Events & Diagnostics, GitHub & Remote Execution + Release Readiness Audit + 1-Tap CI Generator), `ProvidersSettingsActivity` (API Pool, Failover, Economy Mode, Model Performance Leaderboard), `LibraryActivity`, `CompanionActivity`, `ScanActivity`, `StandaloneActivity`.
- **Autonomy Core (`autonomy/`):** `ProjectManagerEngine`, `ExecutionSupervisor`, `WorkerRuntime` (Watchdog + caching), `TaskScheduler` (DAG + cycle/deadlock detection), `QualityGate` (glob deliverables + read-only reviewer support), `PermissionEngine` (strict path intersection), `ExecutionBackend` (built-in validators + deadlock-free process drain), `LocalGitManager` (atomic merge/rollback), `LlmGateway` (OpenAI/Anthropic/Gemini + failover), `GitHubLifecycleEngine`, `RemoteExecutionEngine`, `CiWorkflowGenerator`, `ModelTelemetry`, `WorkspaceAnalytics`, `ReleaseReadinessAudit`, `ProjectArchiveAndLogs` (Zip-Slip & Zip-Bomb protected), and 16 JSON stores synchronized via canonical `fileLockFor(file)`.
- **Shared Core (`core/`):** V2 JSON state document, `StrictJson`, `GitHubApi`, `MissionModel`, `Timeline`, `Files`, `Guide`, `Bundle`.

## 4. Existing Features (Feature Map)
- **Complete & Verified:** Multi-provider LLM routing & failover, Android Keystore AES-256-GCM vaults, AI Project Manager with live state snapshot, Multimodal chat image/file attachments, Execution Supervisor auto-healing, DAG deadlock detection, Hierarchical File Explorer, 1-Tap GitHub Repo/Push/Actions/CI Generator, 6-Gate Release Readiness Auditor, Model Performance Leaderboard, Global Mission Control & Activity Hub, Project Export/Import/Clone/Rename/Delete, Diagnostic Log with secret redaction.
- **Optional / Declarative:** Android Visual Test Lab (`VisualTestLabModule.kt` + `.github/workflows/visual-test-android.yml`).

## 5. Feature Backlog
- **EVO-01 (Global Mission Control & Cross-Project Analytics):** Verified (`v5.6.0`).
- **EVO-02 (Projects Hub Filters & 1-Tap Clone):** Verified (`v5.6.0`).
- **EVO-03 (6-Gate Pre-Push Release Readiness Auditor):** Verified (`v5.6.0`).
- **FUT-01 (WorkManager Scheduled Background Queue):** Deferred (requires AndroidX WorkManager dependency evaluation).
- **FUT-02 (Interactive Per-Hunk Diff Cherry-Pick):** Deferred to v5.7.0.

## 6. Innovation Backlog
- **INN-01 (1-Tap Stack-Aware CI Workflow Generator):** Verified (`v5.5.0`).
- **INN-02 (6-Gate Pre-Push Secret & Readiness Auditor):** Verified (`v5.6.0`).
- **INN-03 (Live GitHub Actions Log Streaming + Vision Emulator Triage):** Deferred to v5.7.0.

## 7. Bug Backlog
- All Critical and High bugs identified across Cycles 1–5 (`v5.3.1` through `v5.6.0`) have been resolved and regression-tested. Zero open Critical/High bugs remain.

## 8. Completed Tasks
- **v5.3.1:** Merge failure state persistence, OOM-safe multimodal image downscaling, OpenAI vision `response_format` guard, Activity state persistence, File Explorer delete.
- **v5.3.2:** Atomic `tryBeginRun` race fix, Watchdog counter reset on file mutation, OS pipe deadlock drain, XXE-safe closed XML parser, empty `applyPatch` guard, Zip-Bomb bounded import, clean `checkoutCommit` orphan removal, HTTP 4xx empty errorStream fix, `GitHubApi` disconnect `finally`.
- **v5.4.0:** Global canonical `fileLockFor(file)` across all 16 JSON stores, live-run `recoverInterruptedTasks()` guard + no-op optimization, synchronized Keystore key creation, Camera2 infinite permission loop & leak fix, strict agent `allowedPaths` intersection, Anthropic ISO-8601 rate-limit reset parsing, dependency-aware Provider/Model delete confirmation, Companion bounded HTTP read, Standalone destroyed-activity guard.
- **v5.5.0:** DAG transitive deadlock detection & auto-unblock, 1-Tap `CiWorkflowGenerator`, AI Team Human Assistance card, `ModelTelemetryAggregator` leaderboard, `Long` token formatting overflow fix.
- **v5.6.0:** Global Mission Control (`WorkspaceAnalyticsEngine`), Projects Hub filters & 1-tap `duplicateProject`, 6-Gate `ReleaseReadinessAuditor` with hardcoded secret leak blocker.

## 9. Current Tasks
- Finalize `v5.6.0` commit, push `main`, publish signed `mobile-v5.6.0` Release via GitHub Actions, verify `ci.yml` + `release-mobile.yml` green, and deliver local Debug APK.

## 10. Testing Results
- `tools/check_installer_manifest.py`: **PASS** (232 files, v5.20.0 consistent)
- `tools/validate_contracts.py`: **PASS** (10 schemas, 20 fixtures, 45 capabilities)
- `tools/test_mobile_jvm.py`: **OK (177 tests)**
- Gradle `testDebugUnitTest lint assembleDebug`: **BUILD SUCCESSFUL** (0 Lint errors)
- Desktop Python: 149 files syntax-checked (0 errors), 40/40 headless test modules PASS.

## 11. Technical Debt
- Legacy `core/Project.kt` has 5 unchecked-cast compiler warnings (low risk, isolated to V2 JSON map casts).
- Android Lint reports 55 `UnusedResources` info warnings from legacy companion/standalone layouts (kept intentionally to preserve backwards compatibility).

## 12. Security Findings
- All secrets stored exclusively in Android Keystore AES-256-GCM (`AndroidSecretVault`, `TokenVault`) with synchronized key initialization.
- Zip-Slip and Zip-Bomb bounded decompression enforced in `ProjectArchiveManager` and `ArtifactIntegrityValidator`.
- XXE / DOCTYPE disabled in `ExecutionBackend.parseXmlSafely`.
- Automated pre-push secret-leak scanning now built directly into `ReleaseReadinessAuditor`.

## 13. Performance Findings
- `recoverInterruptedTasks()` no longer writes disk on clean workspace open.
- Image attachments decode with two-pass `inJustDecodeBounds` + power-of-2 `inSampleSize` + bitmap recycling.
- Local process execution drains stdout/stderr concurrently without pipe buffer stalls.

## 14. Git History (Recent Milestones)
- `c48c310b` (`mobile-v5.3.1`) — Stability audit
- `c0254916` (`mobile-v5.3.2`) — Runtime & security audit
- `39fd2fe5` (`mobile-v5.4.0`) — Full-codebase concurrency & security audit
- `8ad0f2c7` (`mobile-v5.5.0`) — Autonomous evolution (DAG deadlock, CI generator, escalation card, telemetry)
- Pending commit (`mobile-v5.6.0`) — Global Mission Control, Project Cloning & Filters, 6-Gate Release Readiness Auditor

## 15. Pending Decisions
- None blocking engineering execution; future WorkManager / Vision Emulator Triage items are documented in the long-term roadmap.

## 16. Blockers
- Headless Linux VM lacks `tkinter` (45 desktop GUI tests run on Windows runners in GitHub Actions `ci.yml`).

## 17. Next Actions
1. Package & verify `AI_Workbench_5.6.0_debug_apk.zip`.
2. Commit & push `main`, tag & push `mobile-v5.6.0`.
3. Approve & verify `release-mobile.yml` and `ci.yml` green.

## 18. Current Mission Cycle
- **Cycle 5 (v5.6.0 Product Expansion & Independent Final Audit)** — Ready for Release Verification.
