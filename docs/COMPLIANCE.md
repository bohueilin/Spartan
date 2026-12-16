# Spartan — privacy and wellness release evidence

Updated 2026-10-26. This is an engineering evidence record, not legal advice, regulatory approval, or a completed store declaration. [V2_STORE_READINESS.md](V2_STORE_READINESS.md) is the current store checklist and SDK inventory; [PRIVACY_POLICY.md](PRIVACY_POLICY.md) and [PLAY_STORE_LISTING.md](PLAY_STORE_LISTING.md) are unpublished drafts.

Spartan is an independent, founder-led general-wellness planner. It processes imported wearable history and local user entries to suggest everyday activities. User-facing information must remain value/history based. Legacy clinical classifiers and population tables are not presented, and their presence is not evidence of medical validation.

## Evidence and boundaries

| Claim | Source / limit |
| --- | --- |
| No Spartan backend or app account | Local Room/DataStore repositories; mock WHOOP and stub Calendar injection by default and in every release build. This does not mean every dependency or external action is offline. |
| Data stays local during CSV parsing/planning | WHOOP CSV importer and domain engines. Sharing an export is an explicit user-directed transfer. |
| Credentials separated from health records | `SecureTokenStore`/`EncryptedTokenStore`, Keystore-backed encryption. Hardware backing varies by device. |
| Backup and transfer excluded | `allowBackup=false`, `fullBackupContent=false`, `data_extraction_rules.xml`; database, preferences and private profile files excluded. Validate the candidate on actual OS versions. |
| Optional local profile photo | OS Photo Picker, private image copy, metadata stripped; no library-wide permission. Remove/full delete must clear private files and in-flight work; gallery originals remain unchanged. |
| User-directed external flows | Google Play review/rating, external video/policy links, export receiver, and enabled provider APIs. See the privacy draft and SDK inventory. |
| Health Connect off | Adapter dependency exists; the flag is false by default, pinned false in release builds, and there are no health permissions. Any activation is a reviewed build change and a separate release review. |
| Local deletion | Repository data/preferences/token cleanup and reminder/notification cleanup; profile-photo deletion added in v2. Cannot delete shared exports, gallery originals, provider data or Play feedback. |
| General-wellness presentation | Full not-medical-device disclaimer, neutral recorded readings/history, generic healthcare-professional prompt. Automated tests and UI audit complement each other; the limited `SafetyEngine` patterns are not proof that all possible medical claims are blocked. |
| No declared analytics/ad/crash SDK | Direct dependency and source audit. Confirm the full final release dependency tree and runtime behavior. Play Review is present and must be accounted for. |

## Release review requirements

- [ ] Supply a public, active, non-geofenced HTML policy URL and monitored support/privacy contact; verify it in-app and in Console.
- [ ] Verify all runtime SDKs, transitive dependencies and build flags before answering Health apps and Data safety forms.
- [ ] Review all visible copy, charts, accessibility descriptions, screenshots, notifications, hidden/restored routes and exports for clinical/prediction claims.
- [ ] Verify consent, disconnect, private-photo lifecycle, export notice and full local deletion on the final release artifact.
- [ ] Confirm permissions in the freshly merged manifest; remove unused permissions and avoid broad photo/media access.
- [ ] Confirm target audience, jurisdiction, developer identity, retention commitments and any applicable legal duties with qualified advice as needed before publication.

Local-first architecture reduces some data-exposure paths. It does not by itself determine HIPAA, GDPR, state consumer-health, breach-notification, FDA or EU MDR obligations, remove all device risks, or establish a legal exemption. Previous unconditional conclusions in this file are withdrawn.

## Residual risks

- An unlocked or compromised phone can expose on-device records; there is no app-level health-database encryption beyond Android device protections.
- Unlocked notifications, widgets, screenshots and recents can reveal activity context. Users control those device surfaces.
- External destinations apply their own data handling. Spartan cannot retract a file already shared or revoke a provider token while offline with certainty.
- A future flag change, SDK update or cloud feature can change the privacy claim. Repeat this review for each release candidate.
