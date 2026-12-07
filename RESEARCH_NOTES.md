# RESEARCH_NOTES.md — Technical & Competitive Research Log (Sandbox)

- **Sprint 1 (2026-12-06):**
  - **Topic:** End-to-End integration of v6.0 autonomous engines into user-facing mobile workflows (Cross-Project Memory, Screenshot-to-Fix, Live Model A/B Arena) without adding external Gradle dependencies or breaking API 24 compatibility.
  - **Findings:** All 3 features were wired using zero new third-party dependencies (pure Kotlin + existing `LlmGateway` + `Ui5` design system), preserving fast release APK size (~550 KB) and zero AndroidX overhead.
  - **External Downloads:** None required in Sprint 1.
  - **Next Research Target (Sprint 2):** Verify GitHub Actions `/actions/jobs/{job_id}/logs` HTTP 302 redirect behavior on Android `HttpURLConnection` (which sets `instanceFollowRedirects = false` in `LlmGateway` vs default redirect following in `GitHubApi.http`) before wiring live log download in `SB-05`.
