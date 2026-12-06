# ADR-011: GitHub-Native Project Lifecycle, Remote Execution Engine & Optional Android Visual Test Lab (v5.0.0)

- **Status:** Accepted
- **Date:** 2026-12-06
- **Scope:** Android-first / local-first Workbench Mobile (`apps/mobile`, v5.0.0) with full Desktop (`apps/desktop`) compatibility.

## Context
Workbench Mobile evolved through v4.0–v4.9 into an autonomous multi-agent development platform with local Git snapshots, Project Intelligence, Chief Architect governance, and Model/Skill routing. To close the loop from autonomous coding to verified releases without overloading the phone's RAM/CPU/battery, Workbench needs first-class GitHub project lifecycle management, a controlled remote execution backend, and an optional visual testing extension.

## Decisions

### 1. GitHub Authentication & Secure Storage
- **Preferred:** GitHub App / OAuth 2.0 Authorization Code with PKCE (`GitHubPkceHelper`), shipping **zero** client secrets or private keys in the APK or public source.
- **Advanced Fallback:** Narrowly scoped Fine-Grained PAT stored encrypted in Android Keystore via the existing `TokenVault` (`AES-256-GCM`).
- **Rejected Alternative:** Embedding a shared OAuth client secret or using broad classic PATs by default (rejected due to public-client extraction risk).

### 2. Stable Repository Binding & Offline-First Synchronization
- Bindings (`github_binding.json`, schema v1) store GitHub's immutable numeric `repository_id` alongside `owner`/`repo_name`, local vs. remote sync state, and an `OfflineSyncQueue`.
- Repository creation is **private by default** and **idempotent** (checks `GET /repos/{owner}/{name}` first so retries after partial push failure never create duplicate repositories).
- Local commits and remote pushes remain distinct states; offline work never blocks or loses local project data.

### 3. Controlled Remote Execution Engine (GitHub Actions Backend)
- `RemoteExecutionBackend` abstracts remote builds/tests, with `GitHubActionsBackend` as the first concrete implementation.
- Only pre-existing, reviewed repository workflows (e.g., `ci.yml`, `visual-test-android.yml`) may be dispatched — arbitrary AI-generated YAML/shell execution is prohibited.
- Every run is pinned to an immutable `commitSha` and `remoteRunId`; SHA mismatches are flagged `NEEDS_ATTENTION` so stale green runs never validate newer code.
- Downloaded artifact ZIPs pass `ArtifactIntegrityValidator` (zip-slip path-traversal protection + size cap + SHA-256).

### 4. Optional Declarative Android Visual Test Lab Module
- Packaged strictly as a **declarative** module (`OptionalModuleManager`, `modules.json`, schema v1) containing manifests, test profiles, and workflow references — **zero** dynamic DEX/JAR/native executable loading.
- Supports SHA-256 verification, version update, instant rollback to `previousManifest`, and clean uninstall without touching user project data.
- Vision AI layout reviews require an explicitly `VISION_INPUT`-verified model via `CapabilityRouter`; otherwise Workbench falls back honestly to the Human-Assisted Device Testing workflow bound to exact `commitSha` and `apkSha256`.

### 5. Governance & Release Separation
- Workers cannot merge PRs or bypass protected branches; `mergePullRequestGoverned` blocks merge if Chief Architect returned `REJECTED`.
- `visual-test-android.yml` runs with `contents: read` and zero signing secrets, completely isolated from `release-mobile.yml`'s protected `release` environment.
