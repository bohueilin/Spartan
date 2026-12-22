# Spartan — Security & Privacy Engineering Checklist

Spartan handles sensitive health, fitness, and calendar-derived data. This is an engineering-control checklist, not a compliance certification or a determination of legal obligations. The current wellness/store release gates, SDK inventory and unresolved public-policy/contact requirements are in [V2_STORE_READINESS.md](V2_STORE_READINESS.md). [COMPLIANCE.md](COMPLIANCE.md) records the evidence and its limits.

Legend: ✅ implemented · 🟡 partial / scaffolded · ⬜ planned (documented, not built). Re-verify checked controls against the final release artifact.

## Data classification & minimization
- ✅ WHOOP metrics, coaching plans, calendar-derived availability, and check-ins are treated as sensitive PHI-like data.
- ✅ Calendar reads are **free/busy only** — never event titles or contents (`calendar.freebusy`).
- ✅ WHOOP scopes are least-privilege (`read:*` only; `read:body_measurement` omitted from the MVP).
- ✅ Local-first storage: app records live on-device in Room + DataStore and private profile files; there is no cloud backend in the MVP.

## Storage & secrets
- ✅ Tokens are never stored in Room, never logged. `SecureTokenStore` abstraction; `InMemoryTokenStore` for mock, `EncryptedTokenStore` when a real integration is enabled.
- ✅ `EncryptedTokenStore` (Android Keystore–backed `EncryptedSharedPreferences`, AES-256-GCM) implemented and bound via DI when a debug build sets `USE_MOCK_* = false` or an encrypted store already exists. Release builds pin `USE_MOCK_* = true`.
- ✅ Real OAuth via AppAuth (authorization-code + PKCE) for WHOOP and Google, in the auth managers (no screen launches the sign-in flow yet — *Connect* only records a status); tokens flow only through `SecureTokenStore`; bearer added per-request by an OkHttp interceptor (never in URLs/logs).
- ✅ No secrets/keys in the repo. `.env` / `local.properties` / `*.keystore` are gitignored; only `.env.example` (placeholders) is tracked.
- ✅ Secrets flow via `local.properties`/env → `BuildConfig` at build time for debug builds only (a `local.properties` key wins over the environment); release builds compile blank provider values whatever is configured, and every build works with none set (mock mode).
- ✅ Android backup & device-transfer exclude the database, shared prefs, DataStore and private profile folder (`data_extraction_rules.xml`); `allowBackup=false`.

## Transport
- ✅ Cleartext traffic disabled app-wide (`usesCleartextTraffic="false"` + `network_security_config.xml` `cleartextTrafficPermitted=false`).
- ✅ `INTERNET` permission present for Phase-2 authenticated syncs over TLS only.
- ✅ Access tokens auto-refresh on 401 via an OkHttp `Authenticator` (single retry), so expiry never leaks a request or loops.
- 🟡 Certificate pinning: prepared with a rotation runbook ([CERT_PINNING_RUNBOOK.md](CERT_PINNING_RUNBOOK.md));
  deliberately enabled only alongside the first real-integration release (a stale pin bricks sync;
  the sample-data 1.0 has no live traffic to pin).
- ✅ StrictMode (thread + VM policies) in debug builds; never in release.
- ✅ Dependabot CVE/version watch (`.github/dependabot.yml`); `security-crypto` pinned note included.

## Consent & user control
- ✅ Explicit consent screen before connecting WHOOP or Calendar, with plain-language scope explanations (`ConnectionsScreen`).
- ✅ Consent + connection state persisted in the `integration_connections` table (single source of truth).
- ✅ Disconnect any integration at any time: clears the connection and local tokens immediately, then best-effort revokes the grant server-side (WHOOP `DELETE /v2/user/access`, Google `/revoke`; never blocks the UI). Delete-all does the same.
- ✅ Full local data deletion (`deleteAllLocalData()` clears every table incl. activities & connections + preferences).
- ✅ Local export preview (user-directed sharing only).

## Logging, analytics, telemetry
- ✅ No health values or tokens intentionally logged; no declared analytics/advertising/crash-reporting SDK. Google Play Review is present and processes user-submitted feedback outside Spartan; include it in Data safety review.
- ⬜ Phase 2: if analytics is added, it must be opt-in, carry **no** PHI (event names + non-identifying counters only), and go to a BAA-covered processor.
- ⬜ Push payloads (if cloud push is added) must contain no PHI (title/body generic; details fetched locally).

## Safety (non-diagnostic)
- 🟡 `SafetyEngine` blocks a limited set of unsafe phrases; it is not a complete medical-claim detector. Review all rendered copy and keep legacy clinical assessments out of presentation.
- ✅ General-wellness presentation with the full not-medical-device disclaimer. Verify app, accessibility text, screenshots and store copy together.
- ✅ Concerning vitals emit a non-diagnostic `CLINICIAN_REFERRAL` activity recommending a qualified clinician.

## Access control & audit
- ✅ Append-only, non-PHI audit trail (`audit_events` table): consent grants/revocations, sync runs,
  plan generation, and data deletion are recorded as actions + timestamps only. Cleared on
  delete-all (the right to erase includes the trail), leaving a single fresh `ALL_DATA_DELETED` marker.
- ✅ Feature flags gate experimental data flows in debug builds only (`USE_MOCK_*`, `USE_HEALTH_CONNECT` — off by default). Release builds pin mock WHOOP, the stub calendar and Health Connect off.
- ⬜ Role-based access control for coach/client workflows (needed only when multi-user lands; BAA/DPA review first).

## Business Associate Agreement (BAA) surface
The device-local MVP minimizes BAA needs. Introducing any of these processors triggers a BAA/DPA review for a HIPAA-regulated deployment:

| Vendor / service | Role | BAA consideration |
|---|---|---|
| WHOOP (Developer API) | Health data source | Confirm data-sharing/enterprise terms; user OAuth consent governs access. |
| Google (Calendar / OAuth / any GCP) | Availability + identity | BAA available under Google Workspace/Cloud terms; keep scope to free/busy. |
| Firebase Cloud Messaging (if added) | Push delivery | No PHI in payloads; FCM is not a PHI processor if payloads are generic. |
| Crash/analytics vendor (if added) | Diagnostics | Avoid, or ensure BAA + strictly no PHI. |
| Cloud backend/hosting (if added) | Sync/coach data | Requires BAA (e.g. AWS/GCP/Azure BAA) + encryption at rest + access controls. |

## Pre-release gate (each release)
- [ ] `git grep` finds no secrets/tokens; `.env`/`local.properties` untracked.
- [ ] No new PHI written to logs, analytics, or crash tooling.
- [ ] New integration scopes are least-privilege and explained in `ConnectionsScreen`.
- [ ] Delete + disconnect flows still clear all new data stores.
- [ ] `assembleDebug`, `testDebugUnitTest`, `lintDebug` green.
