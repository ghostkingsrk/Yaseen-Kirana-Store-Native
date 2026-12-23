# Yaseen Kirana Store Native — Project Handover

## Latest UI bulk progress — 2026-12-23 (follow-up)
- Release #1207 (run 51340537256) passed for Cashbook loading/error/retry/empty-state UI.
- Release #1208 (run 51340546514) passed for Delivery/Pickup Slot retry and empty-state UI.
- Supplier Khata / Original Bill screen: commits 2c9a47321dccd0370fdbd97bd55162b937dbad25 and 7de7a39f1c03cb8a498261834a09b16ee5374b21 add in-place refresh/retry after load errors and polished empty supplier / no-bill archive cards. Latest source needs Release CI; run #1210 (51342476641) was superseded/cancelled by newer main commit.
- Customer Checkout delivery/pickup slot UI: commit 0d276d7041b84f3bd5cc409dcc8c37d90f10ac5f upgrades slot-load error and no-slots states into premium cards with clear retry/next-step messaging; same API call and slot selection behavior, presentation only. Latest run #1211 (51342557652) is pending.
- Honest progress estimate: about 70% of the broad UI/engineering polish target is implemented; roughly 30% remains in screen-by-screen finish, cross-platform consistency, final audit and regression. This percentage excludes physical device and live production QA. Production readiness is lower until user tests checkout/order/payment, notification/FCM, Admin flows and visual layouts on devices/browser.
- No backend/schema/auth/payment/stock/order/business logic changed. Continue only on main; reuse shared Compose surfaces/motion helpers; no duplicate features and no JARVIS/voice assistant.

## Latest verified UI bulk progress — 2026-12-23
- Release #1207 (run 51340537256) passed after the Cashbook loading/error/empty-state polish commit 7fccb262b6cdc9fb2fc7618df0fb0d0286f53afe.
- Release #1208 (run 51340546514) passed after Delivery/Pickup Slots retry and empty-state polish commit 0e89f11d9d58ef7853300dbf1f2429726f863bac.
- Supplier Bill Scan / Supplier Khata UI batch 1: commit 2c9a47321dccd0370fdbd97bd55162b937dbad25 adds a clear in-context retry/refresh control for failed workspace loads. Commit 7de7a39f1c03cb8a498261834a09b16ee5374b21 upgrades empty supplier and empty supplier-bill archive states into premium cards. Source-only until newest Release workflow is checked.
- These changes are presentation and recovery affordances only; they do not create purchases, update stock, supplier balance, or cashbook. Existing original-file scan/save/share behavior remains unchanged.
- Current overall project estimate: around 70% implementation + UI polish across the full project; the focused UI polish phase is roughly 70% through its planned source/CSS/motion/feedback improvements, not 70% of physical QA or production readiness. Remaining items: systematic screen-by-screen polish and parity audit, build of the newest Supplier Khata changes, responsive/accessibility regression, and user-side physical device + live website checks.
- Keep all estimates qualified; CI success proves compilation/signing/package checks, not phone interaction, FCM delivery, payment flow, or live Cloudflare appearance.

## Continuation rules
- Work only on main; inspect latest head/source before each batch.
- Continue bulk visual-only changes and reuse existing Compose/website design helpers; no duplicate UI features.
- No database/auth/payment/stock/order/billing business logic edits without explicit user approval. Do not reintroduce JARVIS/voice assistant.

## Latest UI continuation — 2026-12-23
- Android release run #1206 (51337947063) completed successfully for Cashbook import fix commit 5f84c1519de88fd76da34abc0330f756c1406e56. Customer and Admin release variants compiled; signed APKs passed signature/package/version/Firebase verification; artifact upload and public APK publishing passed.
- Admin Cashbook visual-only commit: 7fccb262b6cdc9fb2fc7618df0fb0d0286f53afe — adds a visible loading indicator, an in-context retry card for load failures, and a designed empty state. Cashbook calculations, entries, void/audit behavior, and API calls are unchanged.
- Admin Delivery/Pickup Slots visual-only commit: 0e89f11d9d58ef7853300dbf1f2429726f863bac — adds an in-context retry card for load failures and a designed empty state. Slot creation, activation, capacity, schedule validation, and API calls are unchanged.
- Native release workflow #1208 (51340546514) was triggered by the latest Admin UI commit and is pending at the time of this note. Do not call these two latest UI changes build-verified until #1208 completes successfully.
- Both changes are on main; no new branch. No Supabase schema, auth, payment, inventory, order, billing, or business rules were changed.
- Physical device QA remains separate; no device screenshots or live interaction test are claimed.

## Continuation rules
- Continue only on main. Inspect latest source and current workflow before every new batch.
- Keep changes presentation-only unless the user explicitly approves business-logic or backend changes.
- Reuse existing shared Compose theme/surface/motion helpers; do not duplicate components or reintroduce JARVIS/voice assistant.

## 2026-12-22 — Admin dashboard UI polish continuation
- Latest visual-only source commit: `65bdd20706d7f0ce97ebe96268c6354f99c8a767` — Admin dashboard overview card and metric/shortcut cards now use Compose `animateContentSize()`; the six order-status counts use the existing `AnimatedContent` API for value transitions.
- Scope is limited to `admin/src/main/java/in/yaseenkirana/admin/MainActivity.kt`. Existing tabs, click destinations, filters, business calculations, API calls, and data models are unchanged.
- Source diff reviewed. GitHub Actions lookup for this commit returned no associated workflow run yet; build/CI and physical-device visual verification are pending. Do not treat this UI batch as release-ready until the signed Release workflow is checked.
- Next: continue Customer APK home/product-card visual polish using existing motion infrastructure, then return to Admin order/stock/upload feedback. Keep all changes visual-only and reuse existing components.

Last updated: 2026-12-06
Active repository: https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native
Active branch: `main`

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
- Previous 1.1.1 baseline run: https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native/actions/runs/47653315329 (success).
- Step 6 release run `47657104455` completed successfully: https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native/actions/runs/47657104455
- The successful run includes the stale Admin metadata assertion fix, Customer/Admin versionCode 13 and versionName 1.1.2, Admin dashboard request concurrency limit, order-status notification gating, removal of delivery-completion push, and coarse/network delivery location support.
- CI completed Customer and Admin release compilation, decoded the configured existing signing key, built both signed APKs, verified APK signatures/package IDs/version/Firebase service configuration, and uploaded artifacts.
- CI success does not replace installing/testing both APKs on a physical phone. Do not claim FCM delivery, Play Protect, or UI behavior is device-verified.

## Implemented work already present (re-check latest source before changing)
- Supabase session refresh support in Core.
- Admin encrypted refresh-token persistence, session restoration on launch, token rotation, logout clearing, and retry behavior for transient restore failures.
- Customer FCM token registration is gated by secure order-access proof; the `yaseen-fcm` Edge Function verifies the order/mobile/access-key hash before accepting Android customer token registration. No schema change was made for this gate.
- Admin order status pushes are now sent only after successful transitions to accepted, revised, cancelled, or rejected; push failure is isolated from the successful order update. Bulk actions follow the same rule. OTP completion no longer sends a redundant completion push.
- Admin delivery tracking accepts either fine or coarse permission and listens to enabled GPS and network location providers.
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
- Step 6: active/in progress. Customer pack/custom-weight selector visibility was improved in source. Both apps are 1.1.2 (versionCode 13). The latest failed CI run exposed a stale Admin version assertion; this was corrected in commit `793f2e24700040f68a2215deae92d8fe6b6bba9c`, and its new workflow run must be checked. Admin half-screen/retry report remains unresolved: current source uses a Scaffold with a weighted content Box and no obvious fixed half-height constraint; do not apply a speculative layout patch. Continue tracing window insets/theme/layout and the failed-section UI. User has confirmed they tested and ticked off the checks that passed; do not ask them to repeat passed checks. All physical-device checks not marked passed by the user remain open.
- Next step: continue Step 6 from the remaining engineering list above; only move to Step 7 after Step 6 completion is supported by code review, successful build, and the relevant device-test results.

## New-chat starter
Read this `PROJECT_HANDOVER.md` first, then inspect the latest HEAD, changed files, and latest GitHub Actions run on `main`. Continue the active Yaseen Kirana Store Native Kotlin + Jetpack project from the exact current state. Do not ask me to upload a ZIP or repeat project details already documented. Work in meaningful batches, fix real remaining Customer/Admin issues, build both signed APKs, and update this handover. Be precise about what is source-verified, CI-verified, and physically tested. Never expose or alter signing secrets/keys.


## 2026-12-07 continuation — Customer/Admin search and next work
- Current branch head includes search commits through `1a11c903042873e90f1dc4fcbf71d108afd63dc8`; documentation follow-up `7aa9f361a1f6e7ecf35f3d740200df7e7587a2f7`.
- Customer multi-term search matches any token across English/Hindi product names, Hindi description and Admin-managed search keywords. Admin inventory multi-term search matches English/Hindi names, SKU/barcode field and keywords.
- Release run `47749784105` passed. Signed Customer and Admin APKs verified by CI (package IDs, versionCode 18/versionName 1.1.7, matching signing certificate and Firebase messaging service). Artifact ID `16029652057`; locally extracted APK paths were verified:
  - `/mnt/data/yaseen_step78/customer/build/outputs/apk/release/customer-release.apk`
  - `/mnt/data/yaseen_step78/admin/build/outputs/apk/release/admin-release.apk`
- User has not yet reported device tests for Customer multi-term search or Admin product/SKU/keyword search. Keep Step 7–8 as implementation + CI pass, device validation pending.
- Next engineering batch: continue the systematic screen-level loading/error/retry audit across existing Customer/Admin flows, prioritizing silent failures and actions that currently only write to a shared status message. Preserve current data and prevent failed loads from overwriting valid settings.
- Do not implement saved-address/Wishlist cloud sync or recipient-level FCM receipts without first reviewing and approving a secure identity/authorization or per-recipient logging design.
- Keep Step 6 device checks (FCM delivery, route/map, Admin layout) open until user reports results. Do not call all challenge steps complete based only on CI.


## 2026-12-07 — Step 9–10 reliability continuation
- Step 9 checkout resilience is implemented in Customer: normalized name/mobile are sent to the order RPC; successful order ID is persisted before best-effort follow-up calls; a failed secure My Orders access bind is queued locally and retried on My Orders refresh/poll. Device/network-interruption verification remains with the user.
- Step 10 Admin category bulk inventory save now counts successful per-product updates, keeps the editor open after failure, and refreshes server state to reconcile partial or ambiguous outcomes. Price/stock inputs reject negative, NaN, infinite and invalid values before Save is enabled.
- Initial signed Release workflow run 47750669939 passed on commit 4ae2ce5e632eb03f960234f3b87ea51b152db9b4; both package/signature/Firebase checks passed and artifact 16029948692 was uploaded. A follow-up Step 10 hardening commit f4ca65f163ce0d59081f49dd3cb4df6a3137fd47 plus documentation commits are now ahead of that build; wait for the newest workflow run before distributing APKs.
- Do not mark Steps 9–10 fully complete until the latest signed build passes and user confirms checkout/My Orders recovery and bulk-save partial-network-failure tests on device.


## 2026-12-07 — Steps 9–12 and Admin Quick Edit issue
- Step 9–10 implementation is complete and signed Release CI passed on commit bdc2a66f5a744d6431cb7531ccdf9bdf72ac6652 (run 47752081415). User-side checkout recovery and bulk partial-network-failure tests remain pending; do not call device verification complete.
- User reported Admin APK Product > Quick Edit dialog did not fully load/show all fields. Root cause in source: the edit dialog had a bounded `heightIn(max=520.dp)` Column but no vertical scrolling, while containing many fields. Fixed by adding `verticalScroll(rememberScrollState())` to the dialog content.
- Step 11 adds Quick Edit validation for finite/non-negative selling price, stock and optional MRP, plus save-in-progress locking and safe dismissal handling.
- Step 12 extends bounded vertical scrolling to the Pack & Weight Pricing and Edit Banner dialogs. Add Product, Create Offer and Order/Bill dialogs already had scrolling; Category-wise Quick Manager retains its own nested LazyColumn and was intentionally not wrapped in another scroll container.
- Quick Edit fix commit: 19d12a660358a1580fca17ef3ccb6af98606c1e9. Step 12 editor scrolling commit: a3e746fe639507934d432143f89a7058db659724. Latest documentation commits follow these changes.
- Latest signed Release workflow for the Quick Edit fix (run 47755912417) was in progress at handover time; subsequent editor-scroll/documentation commits supersede that source SHA. Check the newest workflow run for branch HEAD before distributing APKs.
- Steps 11–12 are implementation-in-progress pending latest signed CI and real-device verification on the user's Android screen size.

## 2026-12-07 — Customer load, banner image, Counter Bill and Quick Price editor fixes
- User reported the Customer storefront appeared stuck loading, published banner title/details showed without the image, and Admin APK Counter Bill and Quick Price Editing screens were clipped/incomplete.
- Website repo `ghostkingsrk/yaseen-kirana-store-website`, branch `main`: commit `ea8ae3526a37f5770ee08ad3465b6010822ba17f` fixes a malformed string concatenation in `productCard()` that prevented the customer module script from parsing, and adds banner image fallback from mobile image URL to the original image URL. The banner strip is also cleared when there are no active strip banners.
- Native repo `ghostkingsrk/Yaseen-Kirana-Store-Native`, branch `kotlin-feature-parity`: commit `c1580304461689985d11f4883ed8f5aa6175fe52` makes Counter Billing content vertically scrollable and changes the bill-line list to a normal Column inside that scroll; makes Category-wise Quick Manager scroll as one container instead of nesting a LazyColumn; and makes Add Banner dialog scrollable.
- Native signed Release workflow run `47769843767` was queued/in progress immediately after the source commit. Do not distribute its APKs until the run is completed successfully and artifacts/signatures are checked.
- Website source commit is pushed to `main`; production Cloudflare deployment and live browser behavior still need confirmation.
- Device verification remains pending for all four reported issues. Ask user to test only after the new native signed build is ready; do not claim these fixes are device-verified.

## 2026-12-07 — Steps 11–12 implementation continuation
- Steps 9–10: implementation was already completed and signed Release CI passed on source commit `c4fa21b1df0c34b26d58ababc9dd0b2b8083d983` (run `47769881324`, success; artifact `16037453599`). User-side device/network tests for checkout recovery and bulk-save partial failure remain pending.
- Step 11 Quick Edit hardening commit `2c47db092bf9cd798aebbc86a7ac2f2175cac9e0`: Admin Quick Edit dialog now uses a clearer product-specific title and full-width bounded scroll container; save validation now rejects invalid/negative/non-finite optional purchase cost, malformed expiry dates (must parse as YYYY-MM-DD), and non-HTTPS pasted image URLs. Existing selling-price, stock, MRP, and save-in-progress guards remain.
- Step 12 editor completion commit `2c47db092bf9cd798aebbc86a7ac2f2175cac9e0`: Add Category and Edit Category dialogs are now bounded and vertically scrollable. Earlier Step 12 changes already made Pack & Weight Pricing, Edit Banner, Add Banner, Category-wise Quick Manager scrollable; Counter Billing tab content also scrolls as one page.
- Follow-up commit `f836daed7d9becd1c29d2394a5f0e0d16f889b9d`: Category and Banner dialogs cannot be dismissed while a save/upload is in progress; Edit Banner accepts a selected gallery image even if the pasted URL field is empty, and resets picker state on safe dismissal.
- Current branch head after these changes: `f836daed7d9becd1c29d2394a5f0e0d16f889b9d`. Latest signed Release CI for the complete head must be checked before distributing APKs. Do not mark Steps 11–12 fully complete until this exact source head passes signed CI and the user tests Quick Edit, Quick Price Manager, Counter Bill, and long Category/Banner forms on device.


## 2026-12-07 — Steps 13–14 reliability pass
- Step 11–12 source at commit 4ec6fd083c3e6de6406c53cb9a0d96327999fec6 passed signed Release CI in run 47770810773. Both Customer and Admin release variants compiled; signing, package IDs, version and Firebase service checks passed; signed APK artifact 16038118996 was uploaded. Physical-device validation of Quick Edit, Quick Price Manager, Counter Bill and long forms remains pending.
- Step 13 Customer refresh resilience commit 911e67588402dadbba8cf8e0b75bf666f45bfdae: pricing refresh now retains last-known-good pack options and pricing for products whose individual refresh request fails, rather than replacing them with empty/default data. Complaint history refresh no longer clears previously loaded complaint rows on a transient failure; switching to a different order still clears the previous order's rows to avoid cross-order display.
- Step 14 Admin complaint-data reliability commit 63ece4ede4c84dfaf1ff0979b722ede430e3b905: Admin now tracks complaint-section load failure independently, retains previously loaded complaint rows, and displays an explicit in-section Retry complaints action. A failed complaint refresh no longer looks like a successful empty result.
- Latest source head: 63ece4ede4c84dfaf1ff0979b722ede430e3b905. Signed Release CI for Steps 13–14 is pending; check the newest workflow run before sharing APKs. No physical-device verification has been reported for these changes.


## 2026-12-07 — Step 15 Admin settings refresh resilience
- Step 13–14 signed Release workflow run 47771870376 passed on commit 8a10fed247cf2ecbc23df1c2201e0e9c6aaf2202. Both Customer and Admin Release APKs compiled, were signed, passed package ID/version/Firebase verification, and were uploaded as artifact 16037359586. Device verification remains pending.
- Step 15 commit 11110068f9e2e7296b2375dd46ab021d3b3b6eaf hardens Admin singleton settings refresh. A successful but empty response for the singleton shop-control, delivery-settings, payment-settings, inventory-settings, or theme row no longer replaces the current in-memory settings with blank/default values. A missing nested theme object likewise leaves the last-known-good theme intact. Existing defaults still apply on a fresh install before any settings have been loaded.
- This protects Admin settings from appearing to reset if the backend returns an empty result unexpectedly. It does not change the database or claim that the backend row exists; investigate missing singleton rows separately if the UI still shows defaults on a fresh install.
- Step 15 signed Release CI is pending. Check the newest workflow for branch HEAD, then verify both APKs. Physical-device testing remains separate.


## 2026-12-07 — Five-step visual polish started
- Agreed visual-polish scope: (1) Customer UI, (2) Admin UI, (3) lightweight motion/animations, (4) consistent responsive theme, (5) final visual/accessibility/stability audit.
- First shared foundation commit: 5b25bfc17f1bfb740d1a3938c90703c27d2438bd updates `core/BrandTheme.kt`, used by both apps, with a coordinated premium green/gold palette, clearer semantic contrast, consistent rounded component shapes, and stronger typography hierarchy.
- This is the start of polish Step 1, not completion of the five steps. No animation or screen-by-screen redesign is claimed yet.
- Next: inspect and polish the Customer storefront components, then Admin navigation/dashboard and high-use editors; add restrained Compose motion only where it improves feedback. Build both signed APKs after a meaningful batch and keep physical-device visual verification pending until the user tests.


## 2026-12-07 — Adaptive motion foundation
- Shared motion policy added in `core/BrandTheme.kt` and used by both Customer and Admin apps. At startup it classifies the device conservatively as LIGHT, BALANCED, or RICH using available RAM, low-memory status, CPU core count, and display refresh rate.
- Both apps now use the same restrained screen-entry fade/slide. LIGHT devices receive a shorter/lighter transition; RICH devices receive a slightly longer transition. Android's animator, transition, and window animation scales are respected; when the system disables animations, the entrance transition is disabled too.
- Compose animation dependency is declared once in shared core. This policy changes presentation only; it does not alter cart, pricing, checkout, orders, inventory, delivery, or admin data flows.
- Implementation commits: `bc24235caea964c1840d88ca995912c15f14ec7b` (shared motion policy), `da82fe33d948cf6d66331e984890b3c2a4ffe4cf` (core animation dependency), `ed51aaf8d5ae0dafbf2b7cae0e8ed2f1ba2f9f8e` (Customer integration), `19e00b3d71fa1bfb9c81241e35eac7f930c8d8d1` (Admin integration).
- This is the first adaptive motion layer, not the completion of animation polish. Runtime frame-rate adaptation and deeper screen-level interaction feedback are not yet implemented. Signed CI and device verification for this change are pending.


## 2026-12-07 — Customer and Admin visual polish batch
- Customer storefront greeting now has a clearer brand hierarchy and stronger headline/subtitle typography. Product cards use a slightly larger corner radius, more breathing room, and restrained elevation. Product selection, option IDs, cart keys, prices, and add-to-cart handlers were left unchanged.
- Admin dashboard now opens with a branded primary-container overview panel; quick-access destinations use consistent filled-tonal controls. Every destination retains the same tab assignment callback; dashboard data calculations and server operations are unchanged.
- These are presentation-only edits. Both APKs must pass the release workflow before this batch is considered build-verified; physical-device visual and regression testing remains pending.


## 2026-12-07 — Interaction motion polish batch
- Added restrained size transitions to Customer product cards and Add-to-Cart controls so quantity/count label changes feel smoother; cart-line cards also animate height changes as quantities are adjusted or lines disappear.
- Added a lightweight size transition to the Admin counter-bill line list when products are added or removed.
- These are presentation-only Compose animations. Cart keys, product/option identity, quantity arithmetic, checkout, counter-bill calculations, and server calls are unchanged. The apps explicitly include the Compose animation dependency. Release CI and device testing are pending.


## 2026-12-07 — Interaction motion release verification and icon follow-up
- Latest polish branch head at verification: `bac45e1a0a0f757248fb05d179ef772c5129351d`.
- Customer/Admin interaction motion workflow run `47780933130` completed successfully. The Release job passed and uploaded the signed APK artifact `yaseen-kirana-store-signed-apks` (artifact ID to be checked from Actions if needed). This is CI verification only; no device test is claimed.
- User approved the first generated Yaseen Kirana Store icon concept (grocery basket, atta/rice/dal/sugar, green-gold, YASEEN KIRANA STORE). It is intended for both Android APK launcher icons only; do not change the website logo. The current launcher XML in both app modules references the shared `@drawable/yaseen_main_logo`; the existing shared drawable is still the previous artwork. Do not claim the new icon has been installed until a real binary icon asset has been added to the repository and both APKs have passed signed CI.
- Next polish batch: add the approved artwork as a proper launcher asset, verify Android adaptive-icon safe-area and legacy fallback, then continue Customer/Admin screen-level visual polish and regression checks. Preserve all existing app behavior and release signing setup.

## 2026-12-07 — Five-step polish progress correction and adaptive motion refinement
- Clarified the five agreed visual-polish tracks: (1) shared premium brand/theme, (2) Customer/Admin screen polish, (3) lightweight adaptive motion, (4) responsive experience across screen/device capabilities, (5) approved launcher artwork plus final accessibility/visual/regression audit.
- Accurate status: Step 1 foundation implemented but refinement/audit remains; Step 2 partially implemented (Customer product cards/greeting and Admin dashboard only; screen-by-screen polish remains); Step 3 partially implemented (adaptive entrance and selected card/cart/counter-line transitions; interaction coverage remains); Step 4 partial (motion tier adapts, but responsive layouts have not been audited across widths/font scales); Step 5 pending (approved icon binary not yet in repository; final audit not done). None of the five should be marked fully complete yet.
- New shared-theme hardening commit `0fe803aef0e74462a18b3f6f2d6d407d524d6fbb`: added consistent small-title/body/label typography tokens and corrected adaptive motion RAM fallback. The old fallback used Runtime.maxMemory() (app heap limit) as if it were physical device RAM, which could incorrectly force capable devices into LIGHT mode when ActivityManager RAM data was unavailable. Classification now uses explicit low-RAM device status and only compares physical RAM when it is actually available; unknown RAM defaults to BALANCED unless other signals indicate LIGHT.
- Release workflow lookup for this commit initially returned no run; build verification remains pending. No physical-device visual testing is claimed. Continue with Customer/Admin screen-by-screen responsive and accessibility polish, then icon asset only when the approved binary is available.


## 2026-12-07 — Customer product detail action polish
- Commit `6d48f9ba4d65a04294dbf5a10290aa7a2efbfd4e` changes the Customer product-detail dialog action area: Add to cart is now a full-width primary button, with Close separated beneath and aligned to the end. This reduces horizontal crowding on narrow screens and makes the primary action more discoverable.
- Cart key, selected pack/custom weight, quantity update, stock/weight enablement checks, and dialog dismissal behavior are unchanged.
- Signed Release CI for this source change is pending; verify the latest workflow run before calling it build-verified. Physical-device testing remains pending.
- Five-step visual polish status remains: Step 1 foundation implemented/refinement pending; Step 2 partial; Step 3 partial; Step 4 partial; Step 5 pending (approved launcher artwork binary and final audit). No step is fully closed yet.


## 2026-12-07 — Customer product availability polish
- Commit `4ff2e30eff28b21570d91b8bfcd2e5b832f8b1fe` aligns the product-card availability label, restock-alert section, and Add to Cart enablement around one shared in-stock condition (`available && stockQty > 0`). Products marked unavailable now show the error color and cannot appear available merely because their stock quantity is positive.
- Product price now receives the flexible row width and a clearer title-small treatment so the availability label is less likely to collide on compact screens.
- Cart keys, price/pack selection, custom-weight validation, and add-to-cart quantity behavior remain unchanged. Release CI and physical-device verification for this change are pending.


## 2026-12-07 — Customer product image fallback polish
- Commit `8cbb7d7ffc4997dd1bc01bee3d9ee6bd9060b2bf` gives product images rounded corners and adds a consistent branded placeholder tile when a product has no image URL. This prevents cards from shifting their visual balance when catalogue images are missing.
- Product identity, detail navigation, image loading, pricing and cart behavior are unchanged. Release CI and device verification are pending.


## 2026-12-07 — Admin dashboard interaction polish
- Commit 1368601fae799e642428cc16d67a4ae04633cb36 makes the Total Orders, Products, Pending Orders and Complaints KPI cards actionable, routing to their corresponding Admin sections; Pending Orders opens Orders with the new-status filter selected.
- Dashboard counter revenue label now explicitly says it represents the latest 30 counter bills, matching the current data query limit rather than implying an all-time total.
- This is navigation/label clarity only; no order, sales, or backend calculations were changed. Signed Release CI and device verification are pending.


## 2026-12-07 — Admin delivery permission UX
- Delivery tab now launches Android's runtime request for fine and coarse location permissions instead of sending the admin to the app settings page as the first step.
- Existing location update lifecycle remains unchanged: location updates are associated with the selected/out-for-delivery home-delivery order and stop when tracking is cleared or the screen effect is disposed.
- This improves the permission path but does not prove background tracking, device GPS behavior, or customer map refresh; those still require device testing. CI verification pending.


## 2026-12-07 — Customer product detail pack selector polish
- Commit `b815c33fd3a0289ba8baf195de53d4c709eb043f` makes every configured pack/price option visibly scannable in the product details dialog, with a clear option count, full-width selectable rows, and prices aligned separately from pack labels.
- Custom weight is now presented as a distinct choice; its grams field, per-kg rate/range, and live calculated price appear only when Custom weight is selected. Existing selected option IDs, custom-weight validation, pricing calculations, and cart key behavior are preserved.
- Signed Release CI and physical-device verification for this change are pending. If the backend has no configured pack options for a product, the app cannot invent pack sizes; that catalogue configuration must be checked separately.


## 2026-12-07 — Customer product review presentation polish
- Commit `e8fcf927a47dcab23d13a70068d91712ea4f4a72` presents approved reviews in a dedicated card with reviewer names, individual star ratings, review text, and a valid 1–5 average (invalid/missing ratings are excluded from the average).
- Empty reviews and review-fetch failures now show different messages, avoiding a false claim that no reviews exist when the request failed. The screen still displays approved reviews only; review submission/moderation rules are unchanged.
- Signed Release CI and physical-device verification are pending.


## 2026-12-07 — Admin full-screen layout safeguard
- Commit `be213ab9282953305392d014e074956a23ee5616` explicitly applies `Modifier.fillMaxSize()` to the authenticated Admin `Scaffold`, so the top bar, tab strip, content area, and bottom navigation are measured against the full available app window instead of relying on implicit parent sizing.
- This is a targeted layout safeguard for the previously reported half-screen Admin UI. It does not prove the visual issue is fixed on the user's device; verify after installing the next signed APK, especially with display-size/font-scale settings.
- Customer product-card and product-detail Add to Cart controls are present in source and use the selected pack/custom-weight cart key; runtime visibility and successful add/checkout still need device verification.
- Signed Release CI and physical-device verification are pending.


## 2026-12-07 — Customer CTA and shared screen sizing polish
- Customer product-card Add to Cart CTA moved directly below the price/stock row, ahead of pack selectors and secondary product information. Existing stock and custom-weight validation, cart key, and quantity increment behavior are preserved.
- Customer CTA commit: `bd89328c98a77cc400de812b8a205039864be0ec`; release workflow run `47821322407` completed successfully.
- Shared `StoreScreenEntrance` AnimatedVisibility container now explicitly uses `Modifier.fillMaxSize()` so the entrance animation does not constrain the app screen's available layout size. This is a layout safeguard for both Customer and Admin; it does not by itself prove the earlier Admin half-screen issue is fixed on-device.
- Shared screen sizing commit: `7e3c92f9794d700d2b4baab005a73d7e674f5322`; CI pending at time of handover update.
- Reinstall the next successful Customer/Admin APKs and verify the Customer Add to Cart visibility and Admin full-screen layout on a physical device.


## 2026-12-07 — Admin section-aware load failure feedback
- Commit `87c3f573503d6b1fefd6a96421ae0be24617ba48` tracks which Admin data sections failed during the parallel dashboard refresh and maps those failures to the currently selected Admin area (Dashboard, Orders, Products, Categories, Banners, Offers, Delivery, Counter, Inventory, Reports, Complaints, Reviews, Settings).
- The shared status row now identifies when the selected area depends on failed data and provides a context-labelled Retry action, rather than only showing a generic global refresh error. A retry still refreshes the complete Admin data set so related dashboard values remain consistent.
- Last-known-good section data remains preserved by the existing guarded refresh logic. This change does not alter backend requests, schema, or permissions.
- Release CI for this source commit was not yet returned by the commit-run lookup; check the latest branch workflow after this handover update. Physical-device verification remains pending.


## 2026-12-07 — Customer/Admin visual polish continuation
- Customer product-card polish committed in `daa2f173f05b9708199689fce045cfeebcd8b160`: product titles are capped at two lines for consistent card rhythm; availability is shown as a rounded semantic status chip; price gets stronger primary-color hierarchy; card rating averages/counts use only valid 1–5 star reviews. Cart keys, pack/custom-weight selection, stock gating, wishlist, and detail actions are unchanged.
- Shared motion polish committed in `4098a5b8a36e38cbd8143c2bb3d9c8aa04444e63`: Android Power Saver mode now selects the LIGHT motion tier alongside low-memory/low-core devices. Reduced-motion accessibility settings continue to disable entrance animation. No business logic changes.
- Prior commit `92b2435daab3ef654656930bff3839e81de22db9` release workflow `47829517324` completed successfully, including Customer/Admin compilation, signing-key decode, signed APK build, package/version/Firebase/signature checks and artifact upload. This build predates the two polish commits and is not evidence for them.
- Customer polish run `47829974147` was superseded/cancelled. Shared motion run `47829991835` was re-run (job `146666390615`) and is currently in progress; Gradle setup is running, with compile/signing/artifact checks still pending. No signed artifact exists yet for the new polish commits.
- Launcher resource audit: both app manifests point to `@mipmap/ic_launcher`; both adaptive-icon XML files point to `@drawable/yaseen_main_logo` and `@color/yaseen_icon_background`. The approved shared PNG exists in `core/src/main/res/drawable-nodpi/yaseen_main_logo.png` and the Core library resource is available to both app modules. Device launcher rendering remains unverified.
- Visual source review only; no new physical-device verification has been reported. Install and test the latest signed APKs after the active CI run completes.


## 2026-12-07 — Admin dashboard KPI visual polish
- Commit `9395b1569cc556b64d92f32175c090214c2672f8` refines the four primary Admin dashboard KPI cards with consistent 18dp rounded corners, clearer label/value typography, primary-color emphasis for values, and balanced internal spacing. Quick Access buttons now have a 48dp minimum height for more reliable touch targets.
- Existing KPI navigation callbacks, order filters, counts, backend requests, and business calculations are unchanged. This is a presentation/touch-target polish batch, not a fix claim for the previously reported half-screen issue; the Scaffold and entrance container already use full-size modifiers, and physical-device layout verification remains necessary.
- Signed Release CI for this exact source commit is pending. Do not distribute this revision until the Customer and Admin signed build, signature/package/Firebase checks, and artifact upload complete. Physical-device visual testing remains pending.


## 2026-12-07 — Customer product detail and cart polish
- Commit `b62ad56fd824c4171b38bfafe5036fe7c09f2643` improves the product detail dialog: product image gets a larger rounded presentation, current price is surfaced in a primary-container price panel, information/review cards use consistent rounded corners, and stock is shown as a semantic availability pill. Existing pack selection, custom-weight validation, review data, and add-to-cart logic remain unchanged.
- Commit `c43ced0e4d477e9872c3929ea36b85da4f43d206` improves the cart with clearer item hierarchy, separated quantity controls, consistent rounded item cards, a highlighted order-total summary, and a larger checkout touch target. Quantity and checkout actions remain unchanged.
- Release CI for these exact latest source changes is not yet confirmed. Do not treat this as a verified release build until the current workflow passes compile, signing, package/Firebase verification, and artifact upload. Physical-device visual testing remains pending.
- Polishing estimate after this batch: 3 focused implementation batches remain (Customer checkout finishing, remaining Admin screen consistency, and final cross-app responsive/accessibility/release regression). This is an estimate, not a claim that all functional parity or device QA is complete.


## 2026-12-07 — Current visual polish continuation
- Customer product detail visual polish: `b62ad56fd824c4171b38bfafe5036fe7c09f2643`.
- Customer cart visual polish: `c43ced0e4d477e9872c3929ea36b85da4f43d206`.
- Customer checkout visual polish: `681eb5685612d378d01194b93f972e530226d3dc`. Checkout now groups customer details and payment into clearer rounded sections, and displays item total, delivery charge (when applicable), and estimated payable in a highlighted summary. Confirm Order is full-width with a larger touch target. Order validation, delivery/pickup selection, saved addresses, map/current-location actions, UPI availability checks, RPC payload, secure My Orders access binding, and best-effort FCM calls were intentionally left unchanged.
- Admin dashboard KPI and Quick Access visual polish: `9395b1569cc556b64d92f32175c090214c2672f8`.
- Admin order-card visual polish: `7dc5abcdbb05d5078ee7c646cc67b35162998aae`. Cards use consistent rounded surfaces and subtle content-size animation; order total/payment status is highlighted in a compact summary; QR display was made slightly more compact. Order status transitions, selection/bulk actions, customer notification rules, and order details actions remain unchanged.
- Latest known successful signed Release run before these newest checkout/order-card changes: run `47834148920`, commit `2fc3294528a3609f6ae0ae5cc45ab2322dfb9313`. It completed Customer/Admin compilation, decoded the configured release signing key, built both signed APKs, verified signatures/package IDs/version/Firebase service, and uploaded artifact `yaseen-kirana-store-signed-apks`.
- Checkout-only run `47834782396` was cancelled by the subsequent Admin order-card push. Latest combined run for commit `7dc5abcdbb05d5078ee7c646cc67b35162998aae` is `47834868225` and was queued at the time of this update. Verify this latest run and its jobs/artifact before saying these newest changes are build-verified or distributing APKs.
- Source audit reconfirmed both app manifests point to `@mipmap/ic_launcher`; both adaptive launcher XML files use the shared `yaseen_main_logo` foreground and `yaseen_icon_background`. This verifies resource wiring only, not how the icon renders on the user's launcher.
- Shared motion logic selects LIGHT/BALANCED/RICH based on device RAM/low-RAM flag, CPU cores, refresh rate, Power Saver and Android animation scales. Power Saver/low-memory conditions choose LIGHT; Android animation scales set to zero disable entrance motion. Physical performance and visual appearance remain unverified on devices.
- Remaining before declaring engineering polish complete: latest combined signed Release CI must pass; complete final source-level responsive/accessibility/release regression; inspect latest artifacts. Physical tests remain required for the user's prior Admin half-screen/retry report, launcher icon appearance, Customer product/pack/Add-to-Cart/cart/checkout/UPI/My Orders, Admin login/data reload/order/delivery workflows, location permission/map, and actual FCM delivery. Do not equate CI success with device verification.


## 2026-12-07 — Final cross-screen visual consistency batch
- Admin screen card surfaces standardized across 18 full-width cards (Dashboard snapshot, Customers, Products, Categories, Banners, Offers, Delivery, Counter, Inventory, Reports, Reviews, Notifications, bulk editor and shared list cards): consistent 18dp corners and subtle 2dp elevation. No list filtering, data loading, pricing, stock, order, payment, or navigation behaviour changed. Commit: `6fc6db898fa6947dd88d16f784ac056837302dd1`.
- Customer screen card surfaces standardized across 5 plain full-width cards (notifications, My Orders, complaint history, product detail and offers): consistent 18dp corners and subtle 2dp elevation. Existing product-card and cart-card custom treatments were retained. Commit: `2ce2ddce4f72c98fe8f23685a1ad06f36a121200`.
- Release CI for the preceding source batch was confirmed successful in run `47834982135` on documentation commit `91720dfe3b78f6f3d88e0bf80c4a43c6d1472306`. Customer/Admin release compilation, existing signing-key decode, signed APK creation, signature/package/version/Firebase verification and artifact upload all passed. Artifact `16067022285` (`yaseen-kirana-store-signed-apks`, 21,006,149 bytes; expires 2027-03-07).
- The Admin root layout was re-inspected: the authenticated screen uses a full-size Scaffold, a weighted full-width content Box, top/bottom app navigation and horizontal secondary-tab navigation. No fixed half-height constraint was found. Because the user's earlier half-screen report is a physical-device symptom, do not apply a speculative layout rewrite; confirm the latest APK on-device before closing that issue.
- Current final polish changes still require a new signed Release workflow run after commits `6fc6db8` and `2ce2ddc`. Confirm the newest branch-head run, all release steps, and artifact before calling this latest batch build-verified.
- Source-level review confirms Compose text uses scalable typography units, primary action controls generally use Material touch targets, and adaptive motion remains centralized in Core. Actual font scaling, contrast, TalkBack navigation, animation smoothness, launcher icon appearance, FCM receipt, location prompt/map, and the reported Admin half-screen behaviour require physical-device checks and are not marked verified.


- Follow-up responsive Admin catalogue layout: `8e10f5552c121a2a030f4a804a75331cb7d681de` restructures product cards into a clear name/price/stock/SKU header, visible active/hidden pill, divider, and separated Quick Edit/Pricing/Hide actions. Search matching and every action callback are unchanged.
- Category layout: `86356909ce4c66665432b9f0779c725e862aad6e` separates category name/storefront order/status from reorder/edit/visibility actions, with consistent card hierarchy and touch-friendly controls. Sorting and all action callbacks are unchanged.
- The product/category source was re-fetched after both commits and visually reviewed; no fixed-height or half-screen modifier was introduced. These commits need the newest signed Release CI run before being considered build-verified.


## Counter Billing UPI QR update — 2026-12-08
- Added automatic UPI payment QR preview for the live Counter Bill total when UPI is enabled and a UPI ID is configured.
- Added a separate manual amount generator inside Admin > Counter so staff can enter any positive INR amount and generate a fixed-amount UPI QR.
- QR payload uses the configured UPI ID and payee name, INR currency, and the entered/bill amount; QR generation is disabled when UPI is disabled, the UPI ID is missing, or the amount is invalid.
- Build verification for this source change is pending; do not mark the change released until the branch-head signed Release workflow succeeds.
- Physical scan/payment confirmation remains a device test: scan with a UPI app and verify the displayed payee and amount before accepting payment.


## Admin Settings Save fix — 2026-12-08
- Reworked the Settings screen Save Store Settings button so it remains actionable whenever the app is not busy; invalid values now show a clear validation message instead of silently disabling the button.
- Added explicit validation for shop latitude/longitude, delivery charge, free-delivery minimum, optional minimum order, preparation minutes, and opening/closing time format.
- Save progress is visible. If one of the four existing settings table updates fails after earlier updates succeeded, the UI now reports which sections were saved rather than implying that nothing happened.
- Successful save still writes the same four existing tables: store_shop_control, store_delivery_settings, store_payment_settings, and store_site_theme, then refreshes admin data.
- CI build for this fix is pending. Device verification of changing and saving each Settings group remains required.


## Full parity inspection and Admin Settings persistence fix — 2026-12-08
- Inspected active website repository `ghostkingsrk/yaseen-kirana-store-website` (main) Customer storefront and Admin control panel sources alongside Native Customer/Admin Kotlin sources.
- Confirmed Native project is Kotlin/Jetpack Compose; no Java source files exist in the active native source tree. Customer/Admin launcher XML both reference the shared `@drawable-nodpi/yaseen_main_logo` foreground, and the current PNG asset is present in the branch.
- Latest signed Release run before this inspection: `47972992708`, branch head `f5ddf748678be99c4ad1e0d9375c43f1348e3cc1`; Customer/Admin Release compilation, signing-key decode, signed APK build, signature/package/version/Firebase verification, and artifact upload all passed. Artifact `yaseen-kirana-store-signed-apks`, ID `16129336910`, 22,259,744 bytes.
- Root cause found in Native Admin Settings persistence: website settings use Supabase `upsert` (insert-or-update), while Native used PATCH only. If a settings row with id=1 did not exist, PATCH updated zero rows and settings could not be saved. Native also overwrote the full theme JSON with only four color/mode keys.
- Added `StoreApi.adminUpsertById` using PostgREST `on_conflict=id` and merge-duplicates/return-representation. Admin Settings now upserts Shop, Delivery, Payment and Theme rows, adds `updated_at`, and preserves all existing Theme JSON keys while changing the four native controls. Schedule-time validation is enforced only when schedule is enabled; UPI ID and payee name are validated.
- New commits: `499a3569dce2a0ce17cd26e3f1d54cf949b11cc0` (upsert API helper), `11a8135cffac07102183cefb48a24243e3b4cfdf` (Admin Settings persistence).
- The above Settings persistence fix requires a fresh signed Release CI run and APK verification. Do not claim device-level save testing until user confirms changes persist after leaving/reopening Settings and on the website.
- Full source parity review is still in progress; source inspection does not prove every workflow works on physical devices. FCM delivery, live location, QR scan/payment, Admin screen sizing and launcher rendering remain device tests.

- Follow-up compatibility review replaced the new timestamp generation with `SimpleDateFormat`/UTC `Date` so it does not introduce a `java.time.Instant` runtime dependency on the project's Android 24 minimum SDK. Commit: `da99294ba7898d0b8ac4b3678e296d6c815da9be`.


## 2026-12-08 — Step 13 Admin payment-status reliability
- Current baseline before this step: `35b9598fcef5c0eaf73aca2b2c6b460735675d86`, branch `kotlin-feature-parity`.
- Admin `adminUpdatePaymentStatus` previously returned `ok=true` after an HTTP-success PATCH even when Supabase returned no matching row or the stored status was not the requested value.
- Fixed the write to request `return=representation`, require a matching updated row, validate the returned status, and surface API/response errors. Existing Admin UI closes the dialog and shows success only after this method returns successfully.
- Customer and Admin version advanced together to 1.1.8 / versionCode 19; release workflow assertions updated.
- [ ] Latest GitHub Actions signed release build and physical-device save/reopen test pending.


## 2026-12-08 — Step 14 Customer UPI payment QR
- Customer My Orders now builds a UPI intent URI with payee VPA/name, exact amount formatted to two decimal places, INR currency and order reference note.
- A dedicated payment QR is shown only for unpaid UPI orders with UPI enabled and a valid positive amount. The same URI powers the Open UPI App action.
- Existing order-identification QR is preserved separately. The UI explicitly avoids claiming payment is complete; Admin confirmation remains authoritative.
- Customer and Admin release version: 1.1.9 / versionCode 20.
- [ ] Signed CI release and physical UPI scanner/bank-app test pending.


## 2026-12-08 — Step 3 Customer bill-details view
- Implemented in Customer My Orders as a dedicated **View Bill Details** dialog, separate from the existing order-identification QR, UPI payment QR, text invoice share, and PDF export.
- Displays saved order metadata, delivery/pickup details, item-wise quantities and line totals, subtotal, a clearly named total adjustment when stored grand total differs from item subtotal, authoritative grand total, payment method/status, order status, and Admin bill-revision note.
- Uses stored order values and does not modify backend order/payment data. Long content is vertically scrollable.
- Customer/Admin versions are now 1.2.0 / versionCode 21, with matching GitHub Actions package/version assertions.
- Source commit for bill UI: `ee9fe1afb6818da4d4ce5199ac10b936bc6a0f61`. Supporting release/version/docs commits follow it.
- [ ] Confirm branch-head signed Release CI success before installing. Physical-device verification of long bills, pickup/delivery details, amount adjustment, and revised bills remains required.


## 2026-12-08 — Step 4 Customer shop schedule / pause / holiday
- Customer public settings fetch now includes pause and holiday fields.
- Customer availability is computed in Asia/Kolkata time and enforces manual close, temporary pause, inclusive holiday dates and configured daily hours.
- UI availability ticks every 30 seconds; checkout entry is disabled while unavailable and final order submission checks availability again.
- Both apps are versionCode 22 / 1.2.1; CI assertions updated.
- [ ] Signed CI and real-device boundary tests pending.


## 2026-12-08 continuation — Steps 4 and 5
- Step 4 shop availability enforcement: Customer app now reads Admin shop open/close, temporary pause, inclusive holiday range, daily schedule, and delivery/pickup toggles; it refreshes availability periodically and rechecks at checkout submission. Corrected signed Release workflow run 47983255098 passed for commit 66d2c5ae9688378de8501a6eca5f7fa384360218.
- Step 5 saved-address reliability: local saved addresses are now namespaced by the currently registered customer mobile number. Existing legacy unscoped address data is migrated once for the currently saved mobile, preserving labels and map coordinates. Editing a saved address detects map-coordinate-only changes as well as text/label changes.
- Customer wishlist remains local-device persisted, matching the website's device-local wishlist; no backend schema or cloud-sync behavior was added.
- Both apps advanced to versionName 1.2.2 / versionCode 23. Step 5 CI run must pass signed APK build, signature, package, version, Firebase checks before Step 5 is marked build-complete. Physical-device checks remain pending.


## Step 6 — 2026-12-08
- Customer delivery map now displays the most recently reported courier marker and a courier-to-customer segment; customer order polling is already 15 seconds.
- Restock subscriptions verify explicit server acknowledgement. Admin stock quick-edit and bulk category editor invoke the secured restock notification action when an available product moves from zero stock to positive stock.
- Supabase `yaseen-fcm` Edge Function deployed as version 11: restock notifications include Android customer tokens as well as web tokens; initial order-received notifications are not sent to customers (Admin still receives new-order alerts). Customer status notices are limited to admin-updated states.
- Native release 1.2.3 / versionCode 24; signed build/device checks pending.


## 2026-12-08 — Steps 6 to 8 continuation
- Step 6 source review: Customer My Orders already refreshes secure order data every 15 seconds. The delivery map plots the returned courier latitude/longitude as a distinct marker and courier-to-customer segment. Restock subscriptions are acknowledged by the server; Admin quick edit and category bulk stock updates invoke authenticated restock notifications on a zero-to-positive transition for available products. Active Supabase `yaseen-fcm` Edge Function version 11 supports Android and web customer tokens.
- Step 7 additions: Admin Counter now saves a paginated PDF receipt through Android's document picker while retaining text sharing and offline idempotent queue. Unknown scanned barcodes prefill the Add Product SKU field. Theme Studio has a live colour/mode preview and strict HEX validation. Customer directory is intentionally order-history-derived because no separate directory source is present in the website/native data model.
- Step 8 FCM review: Customer Android token registration is gated by verified order access proof; Admin tokens register after authenticated Admin session. Android messages are data-only/high priority and rendered by StoreMessagingService with order deep-link extras. New-order alerts go to Admin only; customer order notifications are sent after Admin status changes, not on initial received state. Customer and Admin order screens can open the relevant order from notification extras.
- Both apps advanced to versionName 1.2.4 / versionCode 25. Current release run must pass signed APK build, signature, package/version, Firebase config and messaging-service manifest checks before the implementation batch is called build-complete. Physical device push tests remain necessary.


## 2026-12-13 continuation — main-only workflow and Photo Search V2
- Active development branch is `main`. The older branch name above has been corrected; do not switch to or create feature branches.
- Native main commit `f0708af0e9e6c011120a1e0e41979b04d175183f` routes the Android visual photo search to the separate `store-photo-search-v2` endpoint. The legacy `store-photo-search` endpoint remains active for older app compatibility.
- Native release workflow run `49061120512` / Build 798 completed successfully. Customer and Admin release variants compiled; the configured existing release key was used; APK signature, package IDs, version and Firebase service configuration checks passed; signed artifacts and public release assets were uploaded.
- Release tag: `android-v1.2.6-build-798`; versionName `1.2.6`; versionCode `27`. APK assets: `customer-release.apk` and `admin-release.apk`.
- Website main commit `f05a9ad47234b147c558d7b2445bcedc947f3116` routes storefront photo search to `store-photo-search-v2`. Its JavaScript syntax workflow run `49061113683` passed.
- Supabase project `ijlakzfwilussjrrkpfr`: `store-photo-search-v2` ACTIVE version 1; legacy `store-photo-search` ACTIVE version 9; `yaseen-fcm` ACTIVE version 15.
- Follow-up website fix committed on main: catalogue selection now filters for photo-bearing products before taking the first 250, so products without photos do not consume the comparison limit. Website syntax workflow for this follow-up must be checked before treating it as verified.
- Visual Photo Search has not been end-to-end tested on a physical phone or live storefront. Native implementation currently compares only available products with image URLs; UI/requirements for surfacing out-of-stock visual matches still need review before claiming full out-of-stock handling.
- Do not claim production deployment or device-level FCM delivery from CI/source checks. Keep user device testing for the final consolidated round after the approved development batches.


## 2026-12-13 — Android notification permission recovery
- Customer and Admin launch flows now show a concise in-app explanation when Android 13+ notification permission is denied, with a direct link to the app's notification settings and a safe fallback to app details settings.
- The prompt can be dismissed without repeatedly forcing the Android permission dialog. Notification-launch activity content preserves the same recovery prompt.
- Both apps advanced to versionName 1.2.7 / versionCode 28; release workflow package/version assertions and release tag/name metadata were updated together.
- Source commits: Customer permission recovery a0f9e8528ce0fde2b9a064e439e7d0bdc2640e8d, Admin permission recovery f802207c48c49da821f6ac074300cc36cb958436, release version/workflow updates c357da525e2a100e7caa2c6a9136818993a18409, and notification-intent prompt preservation 682bc885b43df3f3a5bf06439ad2949a03fa46dc, fa42897db6aff37299633553f8ea8e7584a8d676.
- Latest signed CI run for the final source head must pass before distributing v1.2.7. Physical-device permission-denial/settings-return checks remain pending; do not claim FCM delivery is fixed by this permission UX change alone.


## 2026-12-13 Native notification deep-link audit
- Audited the shared Firebase Messaging service and Customer/Admin activity entry points. Previously the service forwarded only `order_id`; feedback and product URL query parameters were ignored, and both apps did not route feedback notification taps to the related screen.
- Updated notification intents to carry parsed order, feedback, and product IDs plus notification title/body. Customer app opens the matching order bill, feedback reply notice, or restocked product detail; Admin app opens Orders or Feedback and prioritizes the exact feedback row.
- Native release version advanced to 1.2.8 (versionCode 29). Physical-device tap-through testing is still required for cold-start and warm-start notification behavior.


## 2026-12-13 — Admin homepage/header settings save reliability
- User reported that Admin APK changes to Top Header Text and Homepage Bottom Intro Banner fields/toggles did not persist.
- Root cause in the current save flow: the `store_site_theme` write was last in a single sequential try block after Shop, Delivery, and Payment writes. Any failure in an unrelated settings section prevented the theme write from running, and the save path did not verify the persisted theme values.
- Native Admin source now saves the theme first, then reads `store_site_theme` back and verifies all affected header/homepage fields and enabled flags before reporting Theme as saved. A verification mismatch now surfaces as a failure rather than a false success. Other settings continue to save afterward.
- Source change: `987d75c29aca5408893758439d4a0ca312c57d76`; all work remains on `main`.
- Release version advanced to 1.2.9 / versionCode 30 for both APKs; CI must pass before distributing. This source/CI change does not count as physical-device verification; user confirmation is still required after installing the new Admin APK.


## JARVIS dashboard section — 2026-12-14
- Commit: 17281c05dafaae79fd6d5448bd634175adcc29cf.
- Added a dedicated JARVIS assistant card to the Admin Dashboard with a persistent ON/OFF switch, explicit mic action, current voice status, latest transcript/reply, clear-chat action, and shortcut to Settings.
- Dashboard switch shares the existing `jarvis_settings/enabled_v1` preference with the Settings switch; disabling stops TTS and mic remains tap-to-start only. Existing Settings switch retained.
- Updated obsolete Settings copy to reflect existing store-command support.
- CI build and physical-device UI/voice verification are pending; do not mark device behavior complete until tested.


## 2026-12-14 — JARVIS male-voice preference and command improvements
- Latest JARVIS parser fix remains on `main`; Build 886 compiled and signed both APKs but failed the final version assertion because the workflow still expected Admin 1.2.9/versionCode 30 while Admin Gradle was already 1.3.0/versionCode 31. Corrected the Admin assertion to 1.3.0/versionCode 31 in commit `253950df877d6efe1a38c81fc1470ee05954fae2`.
- Admin JARVIS now prefers installed Hindi TTS voices whose names explicitly identify male/masculine, preferring offline voices; if none is exposed by the phone TTS engine, it uses an installed Hindi voice with a deeper pitch and displays that this is a fallback. Speech rate is 1.18x. Admin new-order FCM voice alerts use the same selection preference and pitch. Commits: `8cc11b03b65b82e967f4995cecee7d927b34861d`, `ce77714f514a0491b8a9951761b5500e7f930a32`.
- JARVIS now supports stock refill suggestions based only on current active product stock and the configured low-stock threshold (suggests the gap up to threshold; does not invent demand or supplier pack sizes), plus a store-reminder summary from loaded pending orders, low-stock products, and open complaints. Commit: `d9928904897a4f1380653387e79fde64ff135a3b`.
- Latest source head is expected to be `d9928904897a4f1380653387e79fde64ff135a3b`; release workflow run 890 must pass before sharing APKs. Device verification of actual male voice depends on installed TTS voices and remains pending. Do not claim a true male voice model is installed unless the engine exposes one and the user confirms playback.


## 2026-12-14 — Animation continuation batch 2
- Animation work is the active priority; JARVIS is paused and must not be modified until the animation project is complete.
- Customer APK commit `c219da317905245e1188aa5219e47ab469d0a93b`: product-card and product-detail quantity numbers now transition with Compose AnimatedContent; quantity control rows animate their size. Cart data, stock checks, product upload and checkout logic were not changed.
- Admin APK commit `71e68e66d08431c303395208ab975e8ef755ca23`: order status chip transitions with AnimatedContent when the loaded order status changes. Existing status mutation and notification logic was not changed. JARVIS code/voice was not changed.
- Native Release run 896: `49300860917`, source head `71e68e66d08431c303395208ab975e8ef755ca23`. Customer/Admin release compilation, configured signing-key decode, signed APK build, package/version/Firebase/signature checks, artifact upload and public APK publish steps all reported success. Artifact `16759162403` (`yaseen-kirana-store-signed-apks`) was uploaded; workflow post-job cleanup was still running at the last check. Verify final run conclusion before distributing.
- Physical-device animation verification remains pending. A successful build does not prove the motion has been seen on a phone.
- Both native and website animation work continues on their single `main` branches. Product uploads remain ordinary image uploads; no 3D upload is required.


## 2026-12-15 — Animation project continuation status
- Animation work remains the active priority across Customer Website, Admin Website, Customer APK and Admin APK. JARVIS is still paused and must not be modified until the animation scope is complete.
- Native main head for this animation batch: `dcd72f1877147ad7b1015471ea27962ef7b974b5`. Native Release Build 904 run `49431667503` completed successfully: Customer/Admin release compilation, signing key decode, signed APK creation, APK signature/package/version/Firebase verification, artifact upload and public APK publishing all passed. This confirms the native source head above, not subsequent future commits.
- Website/Admin Web commit `db14b82d83a0e2ddbf8a932ca53b792aac29d264`: animated selected-image previews for product, category, desktop banner and mobile banner, with reduced-motion support. Existing upload remains attached to the pre-existing Save flow.
- Website/Customer commit `abe4fe9c0b0dda7f2b17e88b8dc1721195f5fb38`: cart and order-history sheets enter smoothly and checkout sections fade/rise; reduced-motion disables these new effects. No cart/stock/payment/order logic changed.
- Website syntax-check run `49435321684` passed all steps, including required shopping-control checks and parsing storefront/admin inline scripts, for the Admin preview commit. No workflow run was returned for Customer Website commit `abe4fe9c0b0dda7f2b17e88b8dc1721195f5fb38`; do not call that commit workflow-verified.
- Animation handover document updated in website repository at commit `5d095229c9d5c288edd3ae14e282c4e13bbae09d`.
- Live Cloudflare deployment, browser visual QA and physical-device UI testing are still not confirmed. Do not claim those checks or overall 100% completion. Do not distribute APKs as the final consolidated animation release until the latest Native main head has a successful signed release workflow and artifact verification.


## 2026-12-15 continuation — native main-tab transition polish
- Customer APK commit `05a714b71445ef08c07822f487e40f7353b1170e`: main customer tab content now uses a visible horizontal slide + fade transition (260 ms in / 180 ms out). Existing tab selection, navigation and business logic are unchanged.
- Admin APK commit `8182eceb82dfee0d0041ba4320688e123c01157c`: Admin content inside the main section container now uses the same restrained horizontal slide + fade transition. Existing tab routing and actions are unchanged; JARVIS code was not edited.
- Native Release run `49448715161` (Build 909) includes both commits at exact head `8182eceb82dfee0d0041ba4320688e123c01157c`. Customer/Admin release compilation, signing-key decode and signed APK build steps passed; APK signature/package/version/Firebase verification and artifact publishing were still pending at this update. Do not distribute Build 909 until the remaining verification and publishing steps pass.
- Physical-device visual QA remains pending. JARVIS remains paused and product upload remains ordinary image selection + existing Save flow.


## 2026-12-15 animation continuation
- Active branch remains `main` only. The repository branch listing was checked and showed only `main`.
- Customer and Admin tab transitions were added in commits `05a714b71445ef08c07822f487e40f7353b1170e` and `8182eceb82dfee0d0041ba4320688e123c01157c`.
- Build 910 completed successfully for source head `e35e826eed59c0074ae8b9fb040e6dcae96c9d98`: Customer/Admin release compilation, configured signing-key decode, signed APK builds, signature/package/version/Firebase verification, artifact upload, and public APK publishing all passed. Release tag: `android-v1.3.0-build-910`. Signed APK artifact ZIP size: 26,678,485 bytes. Release page: https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native/releases/tag/android-v1.3.0-build-910
- Customer product-detail image entrance animation was added in commit `2c335a534fe66843a6f431fda06a6c75248129f6`. It applies a short fade + upward slide to the existing product image inside the existing detail dialog; product/cart/pricing logic is unchanged.
- Build 911 was triggered for that commit and must be checked before calling the change release-ready: https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native/actions/runs/49451966697
- No physical-device visual test has been performed by the assistant. Ask the user to confirm the new transition appearance only after Build 911 publishes signed APKs. Do not claim Play Protect or FCM end-to-end verification.

## Updated continuation rules (2026-12-15)
- Continue from the latest `main` head; do not use the stale branch name in older notes below.
- Keep JARVIS paused while animation work is the active priority.
- Keep product upload workflow unchanged: ordinary image selection and the existing Save action; no required 3D asset upload.
- Continue visible but lightweight animation polish across Customer Website, Customer APK, and Admin APK. Preserve reduced-motion support and all business logic. Verify each source change with its relevant CI workflow before release claims.


## 2026-12-15 professional polishing phase
- Polishing is organized into 5 implementation/verification steps: (1) Customer APK visual polish, (2) Admin APK visual polish, (3) Customer/Admin website consistency and responsive polish, (4) performance/accessibility/reduced-motion review, and (5) regression checks plus final signed release builds.
- Step 1 started on native `main`: commit `2fcce4fcdfaaf7ef0abadb1b3819fe07c1d9502b` increases Customer APK category-card and product-card visual depth through restrained rounded corners and elevated-card shadows. No product, stock, cart, pricing, checkout or navigation logic changed.
- Native Build run `49459265150` was triggered for this commit and must pass all release/signature/package/Firebase/artifact checks before the change is called build-verified.
- Website card-depth polish commit `67c5ab01a3e9dee2c1e7cc40a3c0bf12a57a8e52` passed Website CI run `49458548356`.
- Physical-device UI testing and live website visual QA remain pending; do not claim them based on CI.


## 2026-12-15 — Professional polish Build 955 and regression handoff
- Admin APK visual polish batch is complete in source; the remaining JARVIS Voice Billing card was intentionally left visually unchanged to respect the paused JARVIS scope.
- Customer APK visual polish batch is complete in source, including the final piece-wise bundle price comparison surface. Admin Counter Billing received its final section hierarchy and Bill Summary/Grand Total treatment. Existing business logic and click/navigation handlers were preserved in these visual-only changes.
- Latest native source head: `99b63041bc665cebb16393212be1c2d29565087c` on `main`.
- Build 955 run `49493252319` completed successfully. All 23 workflow steps passed: Customer/Admin release compilation, existing signing-key decode, signed APK generation, signature/package ID/version/Firebase service verification, artifact upload and public release publishing.
- Release tag: `android-v1.3.0-build-955`; versionName `1.3.0`; versionCode `31`. Release assets: `customer-release.apk` (13,473,520 bytes) and `admin-release.apk` (14,325,355 bytes). Artifact ZIP ID `16857126267`, size 26,693,743 bytes, expires 2027-03-15.
- Native repository branch listing and website repository branch listing both show only `main`.
- Static source review confirmed the final Customer change only replaces the bundle comparison card wrapper and heading treatment; the displayed pricing calculations and savings text remain unchanged. No TODO search hits were returned by GitHub code search. This is not a complete semantic or runtime regression test.
- Remaining Step 5 validation: install both Build 955 APKs on the target Android phone and check visual layout/scrolling, customer product options/Add to Cart/cart/checkout, Admin login/dashboard/Counter Billing/Order QR, and notifications/permission behavior. FCM end-to-end delivery, Play Protect, live website visual QA, and physical-device behavior are not verified by CI. Do not call the entire project 100% complete until the relevant device checks and outstanding feature-parity checks are completed.


## 2026-12-16 — JARVIS continuation and final user-testing handoff
- Active Native branch remains `main` only. JARVIS is active again; older notes saying it is paused for animation work are superseded by the dated JARVIS entries and current source.
- JARVIS source work includes authenticated intent interpretation, explicit one-time confirmation for write actions, allowlisted operations, exact database read-back checks, cancellation cleanup, and local deterministic handlers for store controls.
- Native Release Build 993 run `49685251067`, source head `db5afc2bbf82cda773ef51fb54a8438c540d6b04`, completed successfully. Customer/Admin release compilation, signing-key decode, signed APK creation, package/version/Firebase/signature checks, artifact upload and public APK publishing all passed.
- Build 993 includes the confirmed Customer Notice voice command: exact notice preview, one confirmation, 300-character limit, explicit clear flow, authenticated update of `store_shop_control.customer_notice`, and exact read-back verification.
- Source audit found feedback reply has an exact target, one confirmation, and save/read-back workflow; complaint status commands include `under_review`, `resolved`, and `rejected` with complaint-number targeting and confirmation. These still need end-to-end user testing against real records.
- Remaining JARVIS work before user testing: add a global text-command entry alongside the mic, correct the stale TTS speed label to match the configured normal speech rate, run the final signed Customer/Admin release build, and then hand off for physical-device testing.
- CI success verifies compilation/signing/configuration and artifact publishing only. It does not prove microphone recognition, speech playback, actual Supabase row mutations, FCM delivery, Play Protect, or visual behavior on the user's phone. User will test the final APKs and report any gaps for the next fix batch.



## 2026-12-16 — JARVIS debtor and inventory purchase batch
- Active Native branch remains `main` only. Latest feature source commit: `dc9a30b205624ac31d1091cb783d8f7b7926f5b1`.
- Native Build 1006 run `49749867435` completed successfully for that exact source head. Customer/Admin release compilation, signing-key decode, signed APK build, package IDs, version, Firebase service, signature checks, artifact upload and public APK publishing all passed.
- Release tag: `android-v1.3.0-build-1006`. APK assets: [Admin APK](https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native/releases/download/android-v1.3.0-build-1006/admin-release.apk) (14,423,659 bytes) and [Customer APK](https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native/releases/download/android-v1.3.0-build-1006/customer-release.apk) (13,473,520 bytes). Artifact `16975273353`, ZIP size 26,784,860 bytes.
- Supabase migration `jarvis_debtor_ledger_inventory_purchases` was applied successfully to project `ijlakzfwilussjrrkpfr`. It creates admin-read-only debtor and supplier purchase tables, an immutable debtor entry RPC with per-customer concurrency locking and overpayment prevention, an atomic inventory purchase RPC that increases stock and records the paid amount as a Cashbook expense, and an admin debtor-balance read RPC. Anonymous execute was verified false for both write RPCs; authenticated execute is true and each RPC checks admin membership internally.
- Supabase `jarvis-assistant` Edge Function version 13 is ACTIVE with JWT verification enabled. It now recognizes `debtor_entry`, `debtor_balance`, and `inventory_purchase` structured intents.
- Native JARVIS supports one-confirmation debtor debit/payment entries, exact mobile targeting, debtor balance lookup, supplier purchase previews, stock/cost read-back, Cashbook read-back through the purchase transaction, and safe idempotent retry. Website JARVIS has matching workflows. Website CI run `49749952972` passed for commit `b3510ceab355f9680a3fb330a98bed2942220ef8`.
- Known remaining validation: install Build 1006 on the phone and test real voice/text commands and Supabase writes. Current debtor ledger records explicit JARVIS debit/payment entries; automatic conversion of existing/pending counter-credit bills into ledger entries is not yet implemented. Supplier purchase outstanding is recorded on each purchase, but later supplier-payment settlement is not yet a separate workflow. Do not claim these integrations are complete.
- Earlier Native Build 1005 failed on a Kotlin string-length call; that was corrected in commit `dc9a30b205624ac31d1091cb783d8f7b7926f5b1`, and Build 1006 passed.


## 2026-12-16 — JARVIS counter-credit and supplier settlement completion
- Native branch remains main only. Native Build 1011 run 49751546938 completed successfully for source head b06ce9d4a68f41359b596a8c631a285cd8650f9a. Customer/Admin release variants compiled, signing material decoded, signed APKs built, package IDs/version/Firebase/signatures verified, artifact uploaded and public APK publishing step passed. Artifact 16976567188, ZIP size 26,793,063 bytes.
- Native JARVIS now verifies that a pending counter bill has a matching debtor-ledger debit row tied to the exact counter_sale_id, customer mobile and sale subtotal. Pending counter bills require customer name plus a valid 10-15 digit mobile. Database RPC automatically creates the debtor row in the same transaction; duplicate retries are idempotent.
- Supabase migration jarvis_counter_credit_supplier_settlement applied successfully. It links existing pending counter-credit bills with valid customer mobile to debtor ledger, creates supplier-payment transaction records, and adds the admin-only admin_settle_supplier_purchase RPC. Supplier settlement reduces purchase pending amount and creates a linked Cashbook expense atomically. The counter sale wrapper is security-definer with an empty search path and verifies admin membership.
- Supabase jarvis-assistant Edge Function version 15 is ACTIVE with JWT verification enabled. It supports supplier_payment intent and requires customer mobile for pending counter credit.
- Website JARVIS adds supplier payment preview/one-confirmation/DB read-back, counter-credit ledger read-back, and live read-only Orders, Products, Inventory, Reports and Complaints queries. Website checks: run 199 (49751973192) success; run 198 (49751841002) success; run 196 (49751567692) success; run 195 (49751444869) success.
- No debtor, counter-sale, supplier-purchase or supplier-payment records existed in the live database at verification time, so these workflows have not yet been exercised against a real business record. CI verifies compilation and configured release pipeline; it does not verify actual mobile voice recognition, TTS, Supabase row writes, or UI on the physical phone. Install the newest Admin APK and test a low-risk debtor entry, a pending counter bill with mobile, an inventory purchase, a supplier settlement, and read-only lookups before claiming the full experience is field-verified.


## 2026-12-16 — JARVIS financial lookup hardening
- Native Build 1012 run 49752264084 passed on commit 0c250048cd7cacb83ab14f89dd5e28c169d434b6. Customer/Admin release compile, signing, package/Firebase/signature verification, artifact upload and public APK publishing all passed.
- Supabase JARVIS Edge Function version 16 is ACTIVE with JWT verification enabled. The structured response schema explicitly includes supplier_payment so the AI can return the object consumed by both Admin clients.
- Native debtor-balance lookup now uses the admin-only aggregate/history RPC instead of loading a capped 1,000-row ledger page. This avoids stale or incomplete balances as the ledger grows.
- Remaining field validation is still required on the physical Admin APK; no live customer/supplier test entries were created during implementation.


## 2026-12-16 — JARVIS pending confirmation clarity
- Native Build 1013 run 49752880159 passed for commit 236de25305109cba317fd31fc5604d4c4ad96796. Secure debtor-balance lookup now uses the admin-only RPC, avoiding capped REST pagination.
- Native JARVIS now identifies pending Counter Bill and Supplier Payment confirmations correctly if the user asks a follow-up before confirming. This is a UI/voice clarity fix; no database behavior changed.


## 2026-12-16 — Debtor collection Cashbook integration
- Added migration `20261216100000_jarvis_debtor_cashbook_link.sql` and applied its SQL to Supabase.
- A new debtor payment now writes a linked `Debtor collection` income row in `store_cashbook_entries` atomically with the ledger payment; an overpayment is rejected and a retry returns the same ledger/cashbook linkage.
- Native Admin and Website JARVIS verify the linked Cashbook row's ID, income type, category, non-voided state, and exact amount before reporting success.
- Historical ledger rows were not backfilled, so no historical cashbook income was fabricated.
- Native Admin build and Website checks are pending for this code update; physical device and live test-entry verification remain outstanding.


## 2026-12-16 — JARVIS counter pricing and supplier balance
- Edge Function v18 adds the read-only `supplier_balance` intent; Website check #205 passed with supplier outstanding aggregation by exact supplier name.
- JARVIS counter billing now reads configured `store_product_pricing` and applies quantity bundle pricing (bundle price plus remaining single-unit rates), matching the Admin Counter screen.
- If a product has custom-weight or selectable weight pack options, JARVIS refuses to guess and directs the operator to select the exact option in Counter.
- Native changes are included in the next release build; device-level verification is still required.


## 2026-12-16 — JARVIS read-only parity and cashbook summary
- Supabase Edge Function v20 ACTIVE, JWT verification enabled. Read-only intents include cashbook_summary, top_products, reviews, feedback, customers, shop_status, offers, categories and daily_briefing, with explicit intent-selection guidance.
- Website check #207 passed after expanding these read-only responses and fixing mobile normalization/current-offer filtering.
- Native Build 1018 run 49755390108 passed: both release variants compiled, signed, package IDs/Firebase messaging checks passed, artifacts uploaded and public APKs published.
- Native JARVIS now handles cashbook_summary directly and reads today's non-voided cashbook entries to report income, expense, net and count.
- Remaining validation is physical Admin APK testing and safe end-to-end verification using explicitly authorized test entries; no fake ledger/purchase data was inserted.


## 2026-12-16 — JARVIS banner catalog actions
- Edge Function v22 adds banner_create, banner_update and banner_archive with an allowlisted field set and exact target validation.
- Website check #208 passed for banner create/update/archive with HTTPS image URL, supported placement validation and exact database read-back.
- Native Admin JARVIS now supports the same banner actions. Archive is a soft hide only; no permanent delete. Image upload still uses the existing Banner screen because voice cannot attach a local gallery file.
- Native Build 1019 run 49756038345 passed with the previous cashbook-summary feature. The next build includes native banner actions.
- Database debtor/supplier payment functions now use the India-local business date for linked Cashbook entries; supplier settlement also serializes same-request retries with an advisory lock.


## 2026-12-16 — Native banner action compile correction
- Build 1020 exposed a misplaced banner preview branch inside the save dispatcher. That build failed at Kotlin compile and no APK was published.
- Moved banner_create/update/archive preview validation into the catalog intent parser; the save dispatcher retains only database write/read-back branches.
- Rebuilding before any APK is shared.


## 2026-12-16 — JARVIS atomic active-offer workflow
- Added the admin-only `admin_create_replace_active_offer` RPC with request-ID idempotency and a transaction-level single-active-offer lock. Creating a new offer deactivates older active offers and inserts the new offer atomically.
- Added `admin_set_active_offer` so activating an existing offer deactivates all others under the same lock; JARVIS verifies the single-active-offer rule after the RPC.
- Edge Function v23 recognizes `offer_create`; Website check #210 passed for offer creation through the RPC and exact read-back.
- Native Admin JARVIS now prepares offer_create with exact reward-product match, unique code, timezone-aware dates and one confirmation, then verifies the offer row and exactly one active offer.
- Native Build 1021 run 49757203119 passed with banner create/update/archive. The next build includes native offer creation and RPC-based offer activation.


## 2026-12-16 — JARVIS financial hardening and offers
- Added migration `20261216110000_jarvis_financial_hardening.sql` to record the already-applied offer RPCs and India-local Cashbook date hardening.
- New offer creation uses a unique request ID and atomic single-active-offer lock; activating an existing offer deactivates others in the same transaction.
- Debtor collections and supplier settlements use India-local business dates; supplier settlement is idempotency-locked.
- Native Build 1022 run 49757964894 passed with JARVIS offer creation and activation, banner management, counter pricing, debtor/cashbook, supplier and inventory workflows.
- Website check #213 passed with matching atomic offer activation/deactivation. Edge Function v25 ACTIVE with JWT verification.
- No live test offer, debtor entry, supplier purchase or payment was created during implementation. Physical Admin APK validation remains pending.


## 2026-12-21 continuation — Stable refresh and scroll preservation (Android)
- Customer APK commit `00d7db14802df6be0dd911084d8ad2225868cf35` keeps the existing 30-second catalog and 15-second My Orders polling cadence, but only replaces Compose state when product/order content actually changes. Customer notification polling likewise updates its list/count only when changed. This avoids unnecessary recomposition while the customer is browsing.
- Admin APK commit `a3aab54df177cf1cc83f8456f27acb337d4d1cfe` compares refreshed order content before replacing Admin Orders state and adds stable order IDs as LazyColumn item keys, so insertion or update of other orders does not unnecessarily reset the visible order row.
- Native Release run 1052 (`50727719100`) targets the exact latest Native main commit above and was queued/in progress when this note was written. Do not distribute new APKs until release compilation, signing, package/version/Firebase verification, artifact upload and publish all pass.
- Earlier Native Release run 1051 (`50727696885`) for the Customer-only commit was cancelled by the next main-branch push; run 1052 includes both Customer and Admin changes.
- No API contract, Supabase schema/RLS, order/payment behavior, stock calculations, or refresh cadence was changed. Physical-device scroll QA remains pending.


## 2026-12-21 continuation — Customer product-list motion
- Customer APK commit `79477fa25b55abb8f5c81ec2191938a6d16741cb` applies Compose LazyColumn `animateItem()` to the existing keyed product cards. Product additions/removals/reordering now receive the built-in item fade/placement motion while preserving stable product IDs and the existing content-size transition.
- This is presentation-only: cart quantities, pack selection, stock validation, price calculation, search, and checkout logic were not changed. No new dependency or duplicate animation helper was introduced.
- Native Release CI for the new main head must pass before distributing the next APK. Physical-device animation/scroll QA remains pending.


## 2026-12-21 continuation — Admin Orders list motion
- Admin APK commit `47d809c5730ff90501040124111cf1b83de15cb1` adds Compose `animateItem()` to the existing keyed Admin Orders list row container. New/removed/reordered order cards can transition smoothly while retaining the existing stable order-ID keys and status entrance animation.
- Presentation-only change: order status/payment filters, bulk actions, status updates, notifications, order data and polling remain unchanged. No new dependency or duplicate component was added.
- Native Release CI for the latest main head must pass before distributing this Admin APK. Physical-device visual/scroll QA remains pending.


## Admin APK Inventory list motion polish (2026-12-21)
- Inventory/low-stock/expiry rows now use stable product-ID LazyColumn keys and Compose `animateItem()` so rows animate smoothly when the threshold or refreshed stock/expiry data changes the visible list.
- Existing inventory threshold, stock values, expiry display, API loading, and product operations are unchanged. No Supabase schema/data changes or new dependencies.
- Release build and physical-device QA are pending for this commit; do not treat it as verified APK until Actions passes.


## Customer APK category-grid layout motion polish (2026-12-21)
- Category grid rows now use Compose `animateContentSize(tween(220))` so layout changes animate smoothly rather than snapping. Existing category hierarchy (top-level first, children after selection), click navigation, product filtering and images are unchanged.
- Presentation-only change; no new dependency, API/Supabase changes, or duplicate animation helper. Release CI and physical-device QA pending.


## Admin APK Banner & Offer list motion polish (2026-12-21)
- Existing Banner and Offer LazyColumn lists now use stable record IDs as item keys and Compose `animateItem()` on their cards, helping inserts/removals/reordering animate consistently.
- Banner edit/activate/deactivate and Offer activate/deactivate logic, API calls, campaign rules, and displayed data are unchanged. No new dependency or Supabase schema/RLS/Edge Function change.
- Release CI and physical-device QA pending.


## 2026-12-21 — Khata Admin-created account linking
- Added Admin APK `Create Customer Khata` UI using the existing shared `customer-khata` Edge Function action. It sends customer name, 10-digit mobile and initial 6-digit PIN; the server verifies Admin authorization and creates/approves the account through the existing mobile-unique registration RPC.
- Duplicate mobile is rejected by the same database uniqueness/advisory-lock path; the customer then uses the existing account login rather than creating a second one. Ledger history remains keyed to customer mobile, so existing manual ledger rows continue to appear in the customer profile.
- Native Android Release workflow was triggered for this source commit. Confirm workflow success and inspect release artifacts before distributing APKs.
- Field validation still required on both APKs: Admin create → customer QR login → ledger/history → duplicate create rejection → customer self-entry request → Admin approval. No physical device test has been completed.


## Khata implementation status — 2026-12-21 (latest)
- Customer APK includes **Mera Khata**; Admin APK includes **Khata Management**. Both use the shared `customer-khata` Supabase Edge Function and one customer account/ledger per unique mobile number.
- Admin-created accounts are approved at creation and the customer uses that same mobile + initial 6-digit PIN after scanning the common shop QR. Customer self-registration creates a pending account for Admin review. Do not create a second account for an existing mobile.
- Customer PIN sessions are stored with AndroidX EncryptedSharedPreferences in the Customer app. Database PINs are bcrypt hashes; session token hashes are stored server-side. Customer credit requests remain pending until Admin approval.
- **Live backend sync:** Supabase `customer-khata` was found deployed without the current source's `admin-create-customer` action. It has now been redeployed from website main source blob `f2d189ded44d44816e513285800381cfa976f093`; Supabase reports ACTIVE version 2 and the deployed source contains `admin-create-customer`, `admin-list`, and `admin-reset-pin`. Existing `verify_jwt=false` was preserved because the function performs its own Admin token verification.
- **Release verification:** Native Release #1071 succeeded for main commit `52abd8971342d359a6889531a828cf67a326324a`. Both signed APKs passed CI package/version/Firebase/signature checks and were published as release `android-v1.3.0-build-1071`:
  - Customer: https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native/releases/download/android-v1.3.0-build-1071/customer-release.apk
  - Admin: https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native/releases/download/android-v1.3.0-build-1071/admin-release.apk
- **Not yet end-to-end verified:** No test account was created during this audit. Run a controlled test with a dedicated test mobile: Admin create → scan common QR → login same account → submit ₹20 → Admin approve → verify balance on website and both APKs. Do not use a real customer's ledger for testing. Successful CI is not physical-device proof.
\n\n## 2026-12-21 — Supplier Bill Scan build/share follow-up\n- Supplier Bill Scan (2026-12-21): Admin-only screen uses on-device ML Kit Latin + Devanagari OCR; captures a draft, matches recognized product lines to the active catalogue, supports manual item entry/correction, duplicate-invoice precheck, and calls the existing `admin_record_inventory_purchase` RPC only after explicit Confirm Purchase. The camera action lambda was corrected to return Unit for Compose. Added Android share-sheet action for original captured bill image plus a generated supplier/invoice/date/items/amount summary. Sharing does not invoke purchase or payment RPCs. Physical-device OCR/share and release CI verification remain pending.\n

## 2026-12-21 — Supplier Bill Scan simplified to AI name + original archive
- Admin Supplier Bill Scan now has only camera/gallery, AI-detected editable supplier name, Save Original Bill, Share Original and saved-bill history/view. The previous on-device product/item OCR and purchase-entry form was replaced.
- Added Core API helpers for authenticated Gemini supplier-name extraction, private Storage upload, metadata insert and expiring signed view URL.
- Original image bytes are stored unchanged in private Supabase bucket `supplier-bills`; metadata uses `store_supplier_bill_scans`. No inventory purchase RPC, stock, supplier balance or cashbook update occurs during scan/archive/share.
- Customer APK source is intentionally unchanged. Native Admin build and physical device camera/AI/share tests remain pending.


## 2026-12-21 — Supplier-wise Khata and original bill archive
- Added supplier master linkage: every archived bill stores the selected `supplier_id` while preserving the supplier-name snapshot and its own original file record.
- Admin Supplier Bill Scan now loads supplier Khata records, creates a supplier once, selects an existing supplier for future bills, shows bill counts, and opens each supplier's individual bill list.
- Added original file sharing from archived history. The app downloads the exact stored bytes and passes them through Android's share sheet with the original MIME type; it does not re-encode, crop, resize or convert the bill.
- Camera/gallery supports image bills and PDF file selection; AI name recognition runs on images only. PDF remains PDF and requires manual supplier selection.
- Core API save contract now requires supplier ID. Customer APK source remains unchanged.
- The Supabase migration was applied and the matching migration file is committed in the Website repository. No purchase RPC, stock, supplier balance or cashbook changes occur in this archive workflow.
- Native Release CI and physical Admin phone verification remain pending; do not distribute a new APK until the signed build and artifact checks pass.


## 2026-12-21 Supplier Khata continuation
- Added shared `store_suppliers` master with case/whitespace-normalized unique supplier names and Admin-only RLS. Bill archive rows now link to `supplier_id`; each scan remains a separate original-file record.
- Website supplier bill workspace now supports supplier selection, one-time Add New Supplier, AI suggestion preselection for matching supplier, supplier-wise bill counts/history, individual original-file links, and JPG/PNG/WebP/PDF file intake. Original bytes are uploaded unchanged; PDF stays PDF. No purchase, stock, supplier balance, or cashbook mutation is performed.
- Native Admin supplier bill screen uses `store_suppliers.name` for supplier master records and `store_supplier_bill_scans.supplier_name` for each bill's required name snapshot. The save flow resolves the selected supplier name from the master list and rejects blank names before upload/metadata insert. Customer APK intentionally unchanged.
- Fixed supplier-name Edge Function Bearer token parsing and redeployed `supplier-bill-name` as Active v4.
- Website UI/Edge checks and native release build are pending; no physical-device scan/share test has been performed. Gemini extraction accuracy has not been verified with a real sample. PDF supplier-name AI extraction remains manual; PDF original archiving is supported.

## 2026-12-22 — Customer product-card feedback polish
- Visual-only commit: `fce18087dbf8c4dced278bfe8bfe340946107638` — the Customer APK product-card wishlist label now uses the existing Compose `AnimatedContent` to transition between “♡ Save” and “♥ Saved”.
- Scope: `customer/src/main/java/in/yaseenkirana/customer/MainActivity.kt` only. Wishlist state mutation, product selection, cart, pack pricing, stock checks, and APIs are unchanged.
- Previous Admin dashboard UI release workflow #1167 completed successfully (compile, signed APK build, signature/package verification, artifact publishing). This new Customer UI commit still requires its own release build and physical-device visual check.


## 2026-12-22 — Customer product card polish Release verification
- Native Android Release workflow #1168 (run `51030695952`) completed successfully after the Customer product-card wishlist `AnimatedContent` polish. Both Customer and Admin release variants compiled, signed APKs were created, package/version/Firebase/signature checks passed, and artifacts were uploaded and public APK downloads published.
- Source commit: `fce18087dbf8c4dced278bfe8bfe340946107638`; handover record commit before this note: `d243d547c2446b5db50615d650a0563d80b7242d`.
- This is CI/build verification only; no physical-device visual or interaction test is claimed.
- Admin Orders and Inventory screens were inspected: both already use premium surfaces and motion (order cards use animated entry/content sizing; inventory cards use animated list placement and animated stock-count transitions). Avoid layering duplicate animations; next UI work should focus on the Website Admin/customer parity and actual gaps found in the markup/source audit.


## 2026-12-22 — Customer Home brand header responsive cleanup
- Customer APK source commit: `a35f66d4159d0e5d3c650b56aba492e5fcb0e3ba` on existing `main`.
- Removed the duplicate logo image + static shop-name/tagline from the top app bar; existing top-bar action icons remain.
- Home brand panel now uses a compact store glyph beside a single-line `YASEEN KIRANA STORE` heading. Admin-controlled tagline and header note remain below and wrap naturally; the panel has no fixed height so future text changes can expand it without clipping/overlap.
- Existing home content order remains brand panel → search/photo/voice search → Brand/Budget filters → product count → offers/categories/catalog. Business logic and settings/API fields are unchanged.
- Release workflow and physical-device screenshot/rotation/font-size QA are pending. Do not claim device-tested until checked on phone.


## 2026-12-22 — Customer Home Wishlist + Monthly Ration shortcuts
- Source commit: `916cf7c5dba8681e5943f8c207d05db324bb3ab0` on `main`.
- Added two responsive premium shortcut cards to the Customer Home feed after search/brand/budget controls: My Wishlist (live saved-item count) and Monthly Ration (live list count).
- Taps route to existing wishlist view and existing Monthly Ration tab; no duplicated feature screens, no changes to persistence/cart/order/price logic. Existing bottom navigation and full feature pages remain available.
- Native release workflow pending at handover; physical device visual/navigation QA pending.


## 2026-12-23 — Customer Home header cleanup and release verification
- Customer APK source commits: `03baa9ae48778c93425b2ba13d99d919531c4627` and follow-up `3217e975197c4f64b52ea2814afdfe7acc826339` on the existing `main` branch.
- Home header now places the full `Yaseen Kirana Store` name first, preserves the Admin-configured tagline/note, and keeps the existing Wishlist, Monthly Ration, Notifications, Cart and More actions together beneath it. The existing search remains below the header.
- Removed the duplicate Home feed shortcut cards for Wishlist and Monthly Ration; the original header actions, bottom navigation and feature screens remain the entry points. No new feature screen or business logic was added.
- Native Android Release workflow #51246914978 passed for `3217e975197c4f64b52ea2814afdfe7acc826339`: Customer and Admin release variants compiled; signed APKs built; package IDs, version, Firebase service and APK signatures verified; artifact uploaded and public downloads published.
- Physical-device screenshot, font-scale, rotation and interaction QA are still pending. CI success is not a substitute for phone verification.


## 2026-12-23 — Admin Dashboard keyboard focus polish
- Native Admin source commit: `457f40f697bd12383a2e68ccde378a0ccd1c9ce1` on the existing `main` branch.
- Added a reusable focus-visible treatment to the eight existing Dashboard action/stat cards (Total Orders, Products, Pending Orders, Complaints, Categories, Low Stock, Offline Billing and Sales Report). Keyboard focus now receives a restrained gold outline while pointer/touch behavior and existing click destinations remain unchanged.
- No dashboard metrics, order filters, stock thresholds, billing, reports, APIs, database, authentication or payment logic were changed. No new dashboard cards or duplicate features were added.
- Native Android Release workflow #51289735746 was triggered for the source commit and was queued when this handover was written. Check its final result and published APK artifacts before calling the build passed.
- Physical-device keyboard/focus and touch QA remain pending; CI does not replace phone verification.

- Follow-up source commit: `005d9ba9ecec6ee68b3061238ab5625ca5ab8b75` extends the same focus treatment to every existing Dashboard Quick Access feature tile. The search/filter, feature destinations, and Inventory/Counter refresh behavior are unchanged.
- The earlier release run for the first Dashboard focus commit was superseded/cancelled by the follow-up source update. The final handover commit below triggers the release workflow for the combined source state; verify that run's result.


## 2026-12-23 — Customer product-card focus polish
- Customer APK source commit: `912d8a6cb48bc4b5e65b9eecd035a911384f9cf4` on the existing `main` branch.
- Added a restrained gold focus outline to existing product cards when keyboard/accessibility focus is within their controls. The normal outline remains unchanged when not focused.
- Existing product detail, wishlist, pack/weight selection, stock-alert, cart quantity and add-to-cart actions are unchanged. No new controls, features, APIs, or business logic were added.
- Native release workflow for the final source + handover state must be checked before distributing APKs. Physical keyboard/accessibility focus and touch QA remain pending.


## 2026-12-23 — Admin list action-row focus polish
- Admin APK source commit: `4b26ec570ec29ef30ec8f701262615f542dcd92f` on existing `main`.
- Added the same restrained gold focus outline to existing reusable `SimpleAdminList` rows when the row's existing Activate/Deactivate control receives keyboard or accessibility focus.
- Existing activation callback, row content, data, and business rules are unchanged. No new actions or duplicate screens were introduced.
- Customer product-card focus polish is included in successful release build #1183 for source/handover commit `efd64e20e85d59d5bb0f27f7b83234e0862f03c5`; this new Admin list-row polish is a subsequent change and needs its own release build.
- Physical keyboard/accessibility and touch-device QA remain pending.


## 2026-12-23 — Supplier Khata focus polish and Build #1186 verification

- Native release workflow #1186 (run `51294491025`) completed successfully for main commit `8e886aa648d55464576a3c8d9cea800b8f57fd63`.
- Both Customer and Admin release variants compiled; signing key decoded; both signed APKs built; package IDs, version, Firebase service and APK signatures verified; release assets published under `android-v1.3.1-build-1186`.
- Customer APK: https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native/releases/download/android-v1.3.1-build-1186/customer-release.apk
- Admin APK: https://github.com/ghostkingsrk/Yaseen-Kirana-Store-Native/releases/download/android-v1.3.1-build-1186/admin-release.apk
- Build #1184 had been cancelled by the previous `cancel-in-progress: true` workflow concurrency policy; it was not a compiler failure. Workflow was corrected in commit `8e886aa`: documentation-only Markdown pushes are ignored and in-progress signed releases are no longer cancelled by a subsequent main update.
- Supplier Bill Scan source commit `55c6c256c738be7f1adfa785ec2a491b9b7f3d08` adds the existing gold/primary focus outline to Supplier Khata clickable cards and archived original-bill rows when their existing View/Share controls receive keyboard/accessibility focus.
- No bill save/share behavior, supplier records, purchases, stock, supplier balance, cashbook, API, database or business logic changed. Customer APK source is unchanged.
- Native Release workflow #1187 (run `51298600880`) is triggered for this supplier-screen polish; verify its final compile/signature/release result before distributing that source.
- Latest honest checklist snapshot: `NATIVE_FEATURE_PARITY.md` contains 85 checked and 24 unchecked checklist items. This is a source/parity checklist ratio, not a claim that 78% of the complete product is production-tested. Physical-device end-to-end checks remain outstanding for checkout, notification routing, payment/OTP/live delivery, camera/AI supplier scanning and sharing, screen-size/accessibility, and other listed flows.
- Website Admin JavaScript syntax workflow #391 and storefront syntax workflow #392 were reported successful for their respective source commits; no live Cloudflare/browser/device verification is claimed by those syntax checks.
- No physical-device test is claimed for Build #1186 or the new Supplier Khata focus treatment.


## 2026-12-23 — Coordinated Supplier Khata focus polish and honest progress snapshot

- Website Admin CSS commit `7706da3adb47c22e450be4c5669454ee60e3b910` adds a subtle gold focus-within treatment to the existing Supplier Khata archive accordion and saved-bill rows when View/Share actions receive keyboard focus. Existing supplier card and global focus-visible treatments were inspected and reused; no duplicate focus system, JavaScript, API or business logic was added.
- Website syntax workflow #393 (run `51298889580`) is running for the exact website source commit. Check its final result; do not infer deployment or live browser QA from syntax CI.
- Native Supplier Khata focus source commit `55c6c256c738be7f1adfa785ec2a491b9b7f3d08`; Native Release #1187 (run `51298600880`) is still compiling Customer/Admin release variants at the latest poll. No new APK is verified or published for this change until that run passes all signing and artifact checks.
- Honest progress snapshot (2026-12-23): `NATIVE_FEATURE_PARITY.md` has 85 checked and 24 unchecked items (85/109 = 78% of that checklist only). Because that checklist includes mixed feature groups and many real-device checks, it is not a whole-product completion percentage. Current cross-surface implementation + premium UI polish is estimated at about 70% as a working estimate, not a measured QA score. The earlier animation-only baseline was 60–65%; recent focus/motion work adds polish but does not erase the outstanding flows.
- Production/device readiness must be reported separately and remains materially lower than source/build progress: checkout and order creation, UPI/payment status, notification delivery and exact-order taps, OTP/live delivery, search, supplier camera/AI/archive/share, long forms, layout/accessibility and screen-size behavior still need systematic real-device end-to-end verification. Do not call the project 90–100% complete or production-verified.
- Secure cross-device saved-address/Wishlist sync and per-recipient FCM delivery receipts remain design/backend blockers in the parity checklist; do not mark them complete or implement without a reviewed identity/access and logging design.


## 2026-12-23 — Bulk native UI continuation
- Latest native baseline before this batch: `f9f76a2730cd8658ddecc21224bcbf577d4aa049`; its Native Android Release workflow run #1193 (`51327614727`) completed successfully with the `release` job successful. This confirms that baseline source built and produced the release workflow outputs; it is not physical-device UI verification.
- Customer product listing was inspected: product cards already use the shared premium surface, focus border, lazy-item animation, animated size changes, visible details/wishlist/cart controls, and animated quantity state. Avoid duplicating that work.
- Admin `SimpleAdminList` now applies Compose lazy-item placement animation and animated content-size changes to its existing premium list rows. Existing focus treatment, Active/Inactive labels, and toggle actions are preserved. No API, database, inventory, or business logic changed.
- New source commit: `14f9486ce53ad86bea858b4790c3bde83e7f80fa`. Check its Native Android Release workflow before describing the new change as build-verified.
- Next: continue a visual-only batch on Admin order/stock/upload feedback using existing components; then run the full signed release workflow and review the job result. Physical-device verification remains pending unless the user reports it.

- Follow-up visual-only Admin product-list polish committed as `f0779973589fb74931c5c709ab5af2215ce583a2`: product rows now have stable product-ID keys plus lazy-item placement animation and animated content-size changes while search filters/reorders the list. Search matching, product data, edit/save actions, stock/pricing behavior, and upload operations are unchanged.
- Workflow lookup for the product-list commit did not yet return an associated run at documentation time. Re-check Actions before claiming this follow-up batch is build-verified.


## 2026-12-23 — Bulk Customer + Admin list-motion pass (continued)
- Customer source commit `d0e3d2999361f4f32d1ac3dd44fbde0ccc2e1f57`: existing cart rows, order-history cards, home banner cards, and festival product cards now combine their existing animated size behavior with lazy-item placement motion. Existing item keys, cart quantities, order actions, banner content, campaign/product selection and checkout logic are preserved.
- Admin source commit `465eae85e77238a26b2edecc919092605d05272c`: category, review, complaint, and notification lists now use stable record IDs and subtle placement motion; customer directory uses the customer mobile key. Existing approve/reject, complaint status, notification read/delete, category ordering and filtering logic are unchanged.
- Admin source commit `22cfdf5e61a7924502b6b9201bf2a05ccec73a8a`: delivery-in-progress order cards use stable order IDs and placement motion; existing location sharing controls and order state remain unchanged.
- Latest verified workflow before this batch: Native Release #1195 for Admin product-list commit `f0779973589fb74931c5c709ab5af2215ce583a2` succeeded. New Customer Release #1196 (run `51333740106`) was in progress at handover; Admin Release #1197 (run `51333813070`) was pending. Recheck Actions and report exact results; do not claim these newest commits are build-verified until their runs succeed.
- No database, authentication, payment, stock, billing, API, or business logic changes. No physical-device testing is claimed. Next: verify #1196/#1197; then continue audit of remaining non-keyed/under-polished surfaces, responsive behavior, loading/error feedback, and the website/native visual parity without duplicating existing components.


## 2026-12-23 — Continued bulk Customer/Admin native UI pass
- Customer source commit `d0e3d2999361f4f32d1ac3dd44fbde0ccc2e1f57` adds lazy-item placement motion to existing cart rows, order-history cards, home banners, and festival product cards while retaining existing stable keys and business actions.
- Admin source commit `465eae85e77238a26b2edecc919092605d05272c` adds stable IDs and subtle list placement motion to categories, reviews, complaints and notifications; customer-directory grouping is keyed by mobile. Admin source commit `22cfdf5e61a7924502b6b9201bf2a05ccec73a8a` adds stable order keys and motion to the delivery-in-progress list.
- Admin source commit `16452f638716d6ae5e07818e0f8445ae0fb4f85a` adds stable keys to the secondary Admin tab row and order/payment status filters. Customer source commit `c1e9b9ba1c0478d7ed042fae713d24f9ce77564e` adds a stable brand key to the Customer filter row. Search/filter behavior is unchanged.
- Remaining unkeyed Admin list scan: product catalogue uses a stable product-ID key (the key is on the multiline items declaration); `SimpleAdminList` is currently only a helper declaration with no call sites. Customer scan found no remaining unkeyed `items(...)` lists.
- Latest source head at time of note: `c1e9b9ba1c0478d7ed042fae713d24f9ce77564e`. Native Release #1196 (`51333740106`) for Customer source was still in progress; #1197–#1199 were cancelled as newer main commits superseded them; #1200 (`51334149597`) was pending for latest Customer commit. Re-check Actions; do not call latest head build-verified until #1200 succeeds.
- No database, authentication, payment, stock, billing, API or business-logic changes. No device testing claimed. Keep physical QA outstanding.


## 2026-12-23 — Further Admin and Customer list-motion finish
- Customer source commit `6e87e032bb9d1c1f9d16f7a5b9b17e0453cd8fd4`: Khata ledger/request rows, customer notification cards, and monthly-ration rows now use existing lazy-item placement motion alongside their existing surfaces/content resizing. Stable row keys and all balance/request/notification/cart logic are unchanged.
- Admin source commit `854edc2252b6abb3ef9e9066a032f94cd8ec4023`: pending access/customer/request lists, customer Khata balance rows, festival rows and feedback cards now use subtle lazy-item placement motion. Admin source commit `b6c76f7fe7602e7e683a2a3fd6ae00fb44abf97e`: approved Khata customer cards receive the same motion. Existing record keys, reminder controls, customer access actions, review/feedback handling and festival selection are unchanged.
- Customer product catalogue cards already use `.animateItem()`; do not duplicate. Customer brand/budget chips and Admin status/tab chips are selection controls rather than content cards, so no extra card animation was added. Admin `SimpleAdminList` remains an unused helper with no call sites; do not refactor/delete it without a separate cleanup pass.
- Native Release #1196 for Customer commit `d0e3d2999361f4f32d1ac3dd44fbde0ccc2e1f57` completed successfully. Release #1201 for Customer commit `6e87e032bb9d1c1f9d16f7a5b9b17e0453cd8fd4` was in progress; #1202 for Admin commit `854edc2252b6abb3ef9e9066a032f94cd8ec4023` was pending. Final Admin commit `b6c76f7fe7602e7e683a2a3fd6ae00fb44abf97e` was pushed after #1202 and requires its own/latest-head workflow confirmation. Re-check Actions; do not mark final head build-verified prematurely.
- No database, authentication, payment, stock, billing, API or business-logic changes. No physical-device testing claimed.


## 2026-12-23 — Admin Cashbook and Delivery Slot UI batch

- Admin Cashbook source commit `0fb8a4bedc86bf785687433f5e6fb74c61ec3e64`: the income summary now reuses the shared `StorePremiumSurface` instead of a one-off ElevatedCard, and cashbook entry cards animate their placement/content size using stable entry IDs already present. Amount calculations, entry creation, void/audit behavior and date loading are unchanged.
- Admin Delivery Slot Manager source commit `3ee5438e93ad017294abbad1599a73a56b51e13b`: upcoming delivery/pickup slots now render in consistent shared premium cards with animated content-size changes and clearer active/inactive status color. Slot validation, capacity, enable/disable actions, API calls and booking rules are unchanged.
- Both changes are UI-only. No database, authentication, payment, stock, billing, API or business logic was changed. No physical-device test is claimed.
- Latest source head after these changes: `3ee5438e93ad017294abbad1599a73a56b51e13b`. Verify the Native Android Release workflow for this head before distributing these exact changes; Build #1203 success covers the previous Admin/Customer motion batch, not these two follow-up commits.
- Build #1203 (run `51334412593`) succeeded: Customer/Admin release variants compiled; signing, package/version/Firebase verification, artifact upload and public download publishing all completed. Artifact: `yaseen-kirana-store-signed-apks` (47,670,214 bytes; expires 2027-03-23).


## 2026-12-23 — 5-step UI polish plan: Batch 1 Customer catalogue feedback
- Native Android Release #1212 (run `51343584497`) passed for Supplier Bill Scan import fix commit `5b5533cf98b29ba67e0374ee813f1a4a7cf4bd9e`; Customer/Admin compile, signing, package/version/Firebase verification and publishing passed.
- Batch 1 Customer source commit `94025b580fe6f53255d2bac240869458bfe9c6be` upgrades catalogue load failure, pack/weight rate failure and review-load failure into shared premium retry cards; adds a polished no-products/no-search-results empty state and clear-search/filter action where relevant.
- Existing retry triggers, catalogue/search/filter logic, prices, reviews, cart and order behavior remain unchanged. Visual state only; no API, database, auth, payment, stock or billing changes.
- Release workflow for Batch 1 commit must be checked before calling this batch build-verified. Device UI/interaction QA remains outstanding.
- 5-step plan status: Step 1 in progress. This is a batch plan, not a guaranteed 100% production-readiness claim; regressions may require extra fix rounds and real-device QA remains separate.


## Admin APK UI Step 3 bulk — 2026-12-23
- Admin Orders: polished empty state distinguishes no incoming orders from no filter matches; offers clear search/status/payment filters without changing order data/actions.
- Admin Products: polished empty catalogue/no matching search results card with clear-search shortcut; existing search logic and product management preserved.
- Admin Complaints: premium empty-state card explaining where customer submissions and resolution actions appear.
- Commits: `076400b48a5b065c3451c5d73e364c0c78150092`, `c7f3cf50471fcc4aa66ed1b408335d0981326cba` (and small safe compile dependency adjustment `e70039030d0ed1cda186370af9ca1e117be96ad2`).
- Customer Step 2 latest commit `e70039030d0ed1cda186370af9ca1e117be96ad2` release #1216 (run `51355813756`) passed; prior #1215 failed, but newer #1216 passed.
- Admin Step 3 changes are committed on `main`; release build verification pending. UI-only, no stock/order/financial API behavior intentionally changed.


## 2026-12-23 — Admin APK Step 3 remaining empty-state polish
- Confirmed Native Android Release #1219 (run `51359233783`) passed for Admin `TextAlign` import fix commit `82d8771cfc14568ae397f2f3615b5ab0874c43a2`; this verifies the prior Admin Orders/Products/Complaints and Customer Step 2 changes included in that main head.
- Admin UI-only follow-up source commit `5e1519da2e622a071c91cf72cf1d4c59dc7f3190` introduces one reusable `AdminEmptyState` premium surface and applies it to Customer Directory, Khata device approvals, registrations, udhaar requests, approved customers, quick udhaar/jama search, product reviews, customer feedback, notification history and inventory restock requests.
- Follow-up UI-only source commit `04fb8c074c9ae9a03716ace3d496890471fdeab2` extends the same reusable empty-state treatment to Dashboard quick-feature search, Categories, Banners, Offers and Reports top-product/daily breakdown states.
- Existing actions, navigation, filtering, order/stock/financial calculations, API calls, single-active-offer behavior, supplier/purchase/Khata records and permissions are unchanged. No new feature or duplicate screen was added.
- Release build for these two latest source commits is required; do not call Step 3 build-verified until the exact latest main head passes compile, signing, APK/package/Firebase verification and artifact publishing.
- Step 3 source polish is substantially covered, but final completion still requires latest-head CI pass plus visual/interaction verification on the actual Admin phone. CI does not prove screen layout, font scaling, touch targets, scrolling or long-form behavior.

## 2026-12-23 — Customer APK / Supplier Bill Scan user-test findings
- User tested the APK artifact from Native Build #1221 and reported: Supplier Bill Scan save succeeds but “View Original” returns `{"error":"requested path is invalid"}`; Customer APK showed an Admin-approved offer but not the expected banners/festival campaign; website visual changes were not apparent to the user.
- Confirmed source behavior: Customer APK loads active banners from `store_banners` and has an “Offers & Highlights” rendering section. Festival campaigns are fetched only when `is_active=true` and today's India date is within `start_date` / `end_date`; therefore Active alone does not guarantee current visibility. Need verify the exact Admin banner/campaign records and dates before changing data or loosening visibility rules.
- Confirmed source filter controls: product discovery includes category selection, Brand chips, preset Budget chips (₹100/₹250/₹500/₹1,000), custom budget and Clear. User-facing test should verify these on the catalogue screen.
- Fixed a concrete signed URL construction issue in `core/src/main/java/in/yaseenkirana/core/StoreApi.kt`: Supabase Storage relative `/object/sign/...` responses are now prefixed with `/storage/v1` when constructing the absolute URL. Commit: `611cdb596c9f89cffa33fc5da0189bc40cb5171b`.
- This source fix is NOT yet confirmed by a new signed APK build or a real device test. Do not claim the View Original error is resolved until a fresh build is installed and the saved original bill opens successfully.
- Website batches recorded in the prior handover are presentation-only CSS changes, not new customer/admin features. Live Cloudflare deployment and visual confirmation remain unverified; user explicitly reported no visible change. Next: inspect deployment status and run a side-by-side live browser audit before calling Website UI work complete.
- No database rows, Storage objects, supplier balances, stock, purchase, billing, cashbook, auth, or payment data were changed.
