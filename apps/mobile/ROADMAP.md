# AI Workbench Mobile — Android Roadmap

> Dedicated roadmap for the Android application (`apps/mobile`), maintained separately from Desktop (`apps/desktop`) versioning.
> Current version: **4.9.0** (`versionCode=29`). UI language policy: English-only until Persian UI localization is explicitly requested by the product owner.

## Completed Milestones
- **v4.0.0–v4.1.0:** Standalone local-first multi-agent Android platform (Provider adapters for OpenAI-compatible/Anthropic/Gemini, Android Keystore AES-256 vault, Project Manager chat with streaming, DAG Task Scheduler, isolated LocalGitManager, Quality Gate, Foreground Service, Mission Map).
- **v4.2.0–v4.3.0:** On-device UI polish (`SANS_SERIF`, Midnight/Daylight themed sheet dialogs, Markdown viewer), worker token persistence, flicker-free segmented tabs, 5-step guided flow, next-phase planning, and ZIP export.
- **v4.4.0–v4.5.0:** 60fps `LiveStageLoader` & shimmer bar (Reduce Motion aware), quick-reply chips, starter blueprints, global code search, color-coded diff viewer, Project Health Audit, comment-aware syntax scanner, read/write permission scope separation, circuit-breaker recovery banner, deliverable nudge.
- **v4.6.0:** Real-time API quota & OpenRouter credit tracking, automatic multi-API failover, Free-Tier Economy Mode.
- **v4.7.0 (Workbench Next — Reliability, Guided Recovery, Automation & Performance):**
  - Centralized `ProblemRecovery.kt` (`UserFacingProblem`, `RecoveryAction`, `ProblemClassifier`) replacing raw error strings with plain-language explanations, data-safety guarantees, likely causes, direct recovery actions, and expandable technical details + diagnostic IDs.
  - Unified `SmartNextActionEngine.kt` & `ProjectReadinessCheck` shared across Home, Workspace, PM, and Health Audit (eliminates contradictory guidance and pre-flight blocks doomed runs).
  - Actionable `ProjectHealthAudit` separating Verified Failures, Warnings, Unknown Conditions, and Recommendations with one-tap fix buttons (never claims `HEALTHY` on 0 checks).
  - Intelligent Worker Watchdog in `WorkerRuntime.kt` stopping repeated identical tool-call loops and consecutive permission denials.
  - Full auto-failover in `generateDevelopmentPlan()` and `planNextPhase()`, automatic interrupted-task recovery on start, and enabled-worker fallback.
  - Foreground service failure persistence + tappable result notification (`AutonomyForegroundService.kt`).
  - Bounded `events` (300) and `usage` (500) history, zero-wasted-redraw workspace polling, off-main-thread Health Audit, zero `DrawAllocation` in `MissionMapView` & `TimelineView`, 48dp accessible touch targets, and contextual setup help.

- **v4.8.0 (Project Intelligence, Architecture Governance & Autonomous Engineering Foundation):**
  - Persistent Project Knowledge Graph (`ProjectIntelligence.kt`) separating observed code facts from semantic knowledge with staleness detection and 5 views.
  - Chief Architect governance (`ArchitectureGovernance.kt`): `RolePermissionMatrix`, persistent `AdrStore` with supersession, `ChangeImpactAnalyzer`, `ChangeScope`, and 8-dimension `ArchitectureHealthAnalyzer`.
  - Cross-model `MissionState` & bounded `ContextPackageBuilder`, revision-traceable `VerificationStore`, and `WorkerPerformanceAnalyzer` (`MissionContinuity.kt`).
  - Endpoint-scoped `CapabilityRegistryStore` + `CapabilityRouter` and non-blocking `P0`–`P3` `HumanAssistanceQueueStore` with image magic-byte validation (`CapabilityAndAssistance.kt`).
  - Verified via 12-scenario `LargeProjectBenchmarkTest`.

- **v4.9.0 (Intelligent Model & Skill Ecosystem + Agent Collaboration Observability):**
  - Provider editing without losing profiles, `ProviderDiscoveryAdapter` (OpenAI-compatible/OpenRouter/Gemini/Anthropic), free-model classification, `ModelCatalogStore`, and `ModelTestRunner` (`ModelLifecycleAndDiscovery.kt`).
  - 4-dimension `ModelIntelligenceRouter` (`AUTO` / `PREFERRED` / `FIXED`), explainable routing decisions, and `BenchmarkStore` (`ModelIntelligenceRouter.kt`).
  - Agent Skills validation, `SkillSecurityScanner` (scripts disabled by default), version pinning, conflict/gap detection, and `SkillRouter` (`SkillIntelligence.kt`).
  - Redacted `AgentObservabilityStore`, payload purge, `CommunicationGraphBuilder`, read-only `MissionReplayBuilder`, and `CollaborationAnalyticsEngine` (`AgentObservability.kt`).

## Next Planned Android Milestones
- **v4.8.0 (On-Device Instrumentation & Adaptive Device Scheduler):**
  - Espresso/UI Automator instrumentation tests for critical flows (Onboarding, Provider Setup, Workspace Tabs, Problem Recovery dialogs) on Android 10–15 emulators/devices.
  - Battery, thermal, and network-aware parallelism throttling (`PowerManager` / `ConnectivityManager`) in `AutonomyForegroundService`.
  - Optional bounded Project Autopilot toggle with per-project cost ceiling and milestone notifications.
- **v4.9.0 (Incremental Workspace Indexing & Diff Performance):**
  - Background file-index cache for instant global search and diffing on 500+ file repositories.
  - Paginated event timeline and virtualized large-file viewer (`RecyclerView` / chunked reader) for multi-megabyte files.
- **v5.0.0 (Signed Release Readiness & Physical Android 10+ Gate):**
  - Real-device verification across Android 10, 13, and 15 (low-RAM 3GB profile, TalkBack audit, rotation/process-death stress test).
  - Signed AAB/APK release pipeline verification.
