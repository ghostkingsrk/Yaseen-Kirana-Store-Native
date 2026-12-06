# Yaseen Kirana Store Native — Project Handover

Last updated: 2026-12-06
Active repository: https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native
Active branch: `kotlin-feature-parity`

## Continue-work rules
- Continue in this repository and branch only. Do not switch to a ZIP, the old Android repository, or the website repository unless a task explicitly requires it.
- Make implementation changes in meaningful batches. Inspect current code and latest commits before editing; this document is a handover aid, not a substitute for checking GitHub.
- Keep Customer and Admin feature parity with the Yaseen Kirana Store website. Admin scope includes delivery management.
- Preserve the current release signing setup and GitHub Actions secrets. Never generate or replace signing keys, expose secrets, or write credentials here.
- Do not claim device verification, FCM end-to-end delivery, Play Protect approval, or production behavior based only on source inspection or a successful CI build.
- Do not change production Supabase schema or deploy Edge Functions without reviewing the exact change first.
- Update this file after meaningful implementation batches, successful builds, and newly discovered blockers. Record device test results only when the user reports them.

## Project identity
- Android stack: Kotlin + Jetpack Compose.
- Modules: `:core`, `:customer`, `:admin`.
- Customer application ID: `in.yaseenkirana.customer`.
- Admin application ID: `in.yaseenkirana.admin`.
- Firebase project: `yaseen-kirana-store-2ef24`.
- Supabase project: `ijlakzfwilussjrrkpfr`.
- Customer and Admin release APKs are built by GitHub Actions. Keep both APKs signed with the existing configured release key.

## Latest verified repository/build state
- Previous baseline: `5c7285524cd4c934f9f4f5c596e2aa88fdc6c0c2` — “Verify native release 1.1.1”.
- Step 6 changes now committed: `00331f784539dc07e98f9f3cc439a83759d437a3` (customer pack/custom-weight selector UI), `308f23da41a2076cf8af6be75af318664339421e` (customer version bump), `bee4c2a9ff6216efcd3bc97623a1de5136fbcac8` (admin version bump).
- GitHub Actions run: https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native/actions/runs/47653315329
- Run status: completed, conclusion: success.
- Latest source release target: `versionCode=13`, `versionName=1.1.2` for both apps. The previous 1.1.1 CI run remains successful; the 1.1.2 build must be checked after the latest push.
- CI verified APK signatures, package IDs, and version metadata. This does not replace installing/testing both APKs on a physical phone.
- APK artifacts are associated with the run above; check the run's current artifact availability before sharing links.

## Implemented work already present (re-check latest source before changing)
- Supabase session refresh support in Core.
- Admin encrypted refresh-token persistence, session restoration on launch, token rotation, logout clearing, and retry behavior for transient restore failures.
- Customer FCM token registration is gated by secure order-access proof; the `yaseen-fcm` Edge Function verifies the order/mobile/access-key hash before accepting Android customer token registration. No schema change was made for this gate.
- Admin dashboard metrics: today's orders, unique customers represented by loaded orders, completed-order sales, counter sales separately, and average completed order value.
- Admin offer code normalization/validation and schedule editing shortcuts/validation.
- Customer wishlist local persistence, item count, clear confirmation, and Android share chooser. Cloud wishlist sync is not implemented.
- Customer map pin selection at checkout and local saved-address coordinate persistence. Cloud saved-address sync is not implemented.
- Monthly ration local persistence guard/archive behavior.
- Customer pricing load uses bounded concurrency batches.
- Customer product list/detail source includes View details, wishlist, Add to Cart/Add more count, pack options, custom weight, and reviews. Step 6 made pack choices visible as horizontal selectable chips on product cards, added a clearly visible Custom weight chip, and shows the grams input only when custom weight is selected. Physical-device confirmation is still pending.
- Admin refresh isolates multiple data sections and uses a separate loading state; previous phone report described Retry loading admin data and half-screen layout. Device verification is still pending.

## Known device-test status / unresolved reports
The user installed earlier APKs and reported:
1. Admin app previously failed to open or showed “Retry loading admin data”; content occupied only about half the screen.
2. Customer app previously lacked a visible Add to Cart button; product details/reviews and sugar pack-rate options were reported missing/incomplete.
3. Admin login persistence fix has not yet been confirmed by a fresh physical-device test.
4. FCM end-to-end notification delivery has not yet been confirmed on physical devices.
5. Location permission prompt, map pin behavior, cart flow, checkout/payment, customer order updates, admin delivery workflow, and all other parity-critical flows still need end-to-end device tests.

## Remaining engineering work (do not mark complete without evidence)
- Inspect and fix Customer pricing/pack-option visibility and selection behavior; verify that product card and detail dialog expose the expected options and Add to Cart action.
- Inspect Admin full-screen layout and section loading/error/retry behavior, especially the prior half-screen and retry reports.
- Continue systematic Customer and Admin feature-parity audit, including delivery management, offers, offline billing, UPI/payment, complaints, notifications, inventory, reviews, and settings.
- Add robust section-level loading/error/retry where missing.
- Assess secure cloud sync for wishlist and saved addresses only after defining a safe customer identity/access model; do not authorize access by mobile number alone.
- Recipient-level FCM delivery logging is not implemented; aggregate event logging is not proof of per-recipient delivery.
- Complete visual polish/accessibility and remove duplicate or dead code where safe.
- Build both signed APKs after source changes, inspect CI logs/artifacts, and clearly separate CI verification from phone testing.

## Step tracking
- Steps 1–5: reported completed in the ongoing project conversation; retain their implementation history in Git.
- Step 6: active/in progress. Customer pack/custom-weight selector visibility was improved in source; both apps were bumped to 1.1.2, and the workflow's APK metadata assertions were updated from 1.1.1 to 1.1.2. The latest CI run must pass before distributing APKs. Admin half-screen/retry report and all physical-device checks remain unresolved; do not declare Step 6 complete yet.
- Next step: continue Step 6 from the remaining engineering list above; only move to Step 7 after Step 6 completion is supported by code review, successful build, and the relevant device-test results.

## New-chat starter
Read this `PROJECT_HANDOVER.md` first, then inspect the latest HEAD, changed files, and latest GitHub Actions run on `kotlin-feature-parity`. Continue the active Yaseen Kirana Store Native Kotlin + Jetpack project from the exact current state. Do not ask me to upload a ZIP or repeat project details already documented. Work in meaningful batches, fix real remaining Customer/Admin issues, build both signed APKs, and update this handover. Be precise about what is source-verified, CI-verified, and physically tested. Never expose or alter signing secrets/keys.
