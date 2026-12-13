# Yaseen Kirana Store — Native Kotlin Feature Parity

Baseline: `main` branch of this native repository, compared against the current customer and admin website source.
Working branch: `main` only. Do not create or switch to feature branches.
Architecture: Kotlin + Jetpack Compose, separate Customer and Admin APKs, shared Supabase backend, native Firebase Cloud Messaging. Delivery operations remain inside Admin.

## Customer app

### Already present in the native baseline
- Product and category loading, product search, product images and stock availability.
- Pack/weight pricing options and custom-weight validation; single-unit and bundle pricing mode support.
- Store banners, active offer display and manual offer claim.
- Cart quantity controls and totals.
- Checkout for home delivery or pickup, cash/UPI, address/arrival-time fields, order notes.
- Secure My Orders lookup, order timeline, delivery location/OTP display.
- Order cancellation and order issue/complaint submission.
- Customer FCM token registration.

### Website parity still to implement or verify in native UI
- [x] Saved delivery addresses (local save, select, edit, remove, Home/Work/Other labels, saved map coordinates, and per-registered-mobile isolation; legacy local addresses migrate once for the currently saved mobile). Updating only the map pin now enables Save Update. Cloud sync remains intentionally out of scope; device verification pending.
- [x] Checkout current-location capture button with reverse-geocoded address plus GPS coordinates; permission/GPS-denied manual-address fallback. Customer/shop/delivery map still requires live-device verification.
- [x] Wishlist/favourites (local persistence, saved-product filter, count, clear confirmation, share chooser; matches website's device-local behavior. Cloud sync is not part of website parity).
- [x] Monthly ration list (device persistence, month archive, pack selection, quantity editing/removal, estimated total and add-entire-list-to-cart; build verification passed, device verification pending).
- [x] Customer notifications inbox and unread count (website Edge Function actions verified; signed Release build passed, device verification pending).
- [x] Product review submission from completed orders (server RPC validates eligibility); approved public review cards show average rating and count (signed Customer/Admin Release build passed `47487984807`; real-device display check pending).
- [x] Stock-alert subscription for zero-stock products (registered mobile required; actual restock notification delivery still needs verification).
- [x] One-tap reorder from order history (available products only; checkout rechecks stock and price). [x] Shareable text invoice from order history. [x] Save Invoice as PDF using Android document picker and native PDF generation; signed Release build passed (`47486391604`), saved-file rendering/share verification on device pending.
- [x] Customer complaint history per order (status, description and admin reply) plus optional JPG/PNG/WEBP complaint photo upload (5 MB limit); photos stored in private `store-complaint-photos` bucket, Admin reads time-limited signed URLs and previews photos; Customer/Admin combined signed Release build passed (`47486824971`); real-device upload/preview test pending.
- [x] Best-value comparison for weight packs (lowest comparable price per kg); bundle-mode price label and conditional bundle savings badge now shown on product cards (signed Customer/Admin Release builds passed `47488464987` and `47488642557`); broader piece-comparison UX and device verification pending. [x] Customer pricing defaults to the first available pack, honors single-unit configured price and recognizes bundle pricing mode; signed Release build passed (`47483199234`), checkout validation still needs a real customer order.
- [x] Hindi voice search launcher and WhatsApp support shortcut (device availability/launch verification pending).
- Customer home catalog now has explicit connection retry; My Orders refresh now exposes an error and retry state (signed Release build passed `47489044732`). Product pack/weight pricing fetch now tracks partial API failures and shows a dedicated retry action rather than silently hiding the failed price-option load (commit `f9b33bc6`; release build `47495563839` passed). Systematic loading/error/retry pass across all remaining screens is still pending.
- [x] Product details now allow choosing a fixed pack or custom weight and adding directly to cart; product-card and detail actions both block unavailable/zero-stock items. Signed Release build `47524992230` passed; on-device flow verification pending.
- [x] Admin secondary navigation is horizontally scrollable, the data-load warning/retry is compact, and the selected section is measured in the remaining content area rather than competing with full-screen content. Signed Release build `47524992230` passed; device layout verification pending.

## Admin app

### Already present in the native baseline
- Admin authentication and FCM token registration.
- Order list, order status actions, order detail/bill editing and payment status.
- Delivery live-location sharing and OTP verification.
- Product create/edit/availability/stock, category create, banner create, active offer setup.
- Offline counter sale and sales report.
- Low-stock/expiry alerts.
- Complaints management.
- Customer broadcast notification.
- Shop hours/open-close/busy settings, delivery rules and UPI settings.

### Website parity still to implement or verify in native UI
- [x] Admin dashboard with loaded order/product/complaint metrics, order-status breakdown and quick navigation (website-wide metrics still pending).
- [x] Customer directory from order history (search by name/mobile, order count, spend summary and jump to filtered orders); customers without orders are not included.
- [x] Order filters by status and live search by order number, customer name or mobile. [x] Safe bulk acceptance and sequential bulk advancement (new → accepted → processing → delivery/pickup completion); delivery OTP remains individually verified.
- [x] Bulk category product availability/price/stock editor (category selector, bulk price/stock/availability edits; signed Release build passed).
- [x] Product editor includes SKU/barcode, purchase cost, expiry, search keywords, gallery photo picker and compressed authenticated upload to the existing public product-images bucket. [x] Pack/weight pricing builder supports fixed weight labels/prices, single-unit pricing, bundle pricing and optional custom-weight rate/min/max/step using the existing pricing tables; Admin signed Release build passed; Customer single-unit/bundle integration signed Release build passed (`47483199234`). [x] Offline Hindi description helper in Add/Edit Product (template-based, editable; no paid AI/API dependency); signed Release build passed (`47483199234`), wording review remains.
- [x] Category sort-order controls (up/down), active visibility, Hindi description editor and category photo upload to product-images storage; signed Release build passed (`47482743630`).
- [x] Banner creation/editing supports title, subtitle, desktop/mobile image URLs, link, placement and sort order; Admin can now choose and upload a compressed banner image from gallery to authenticated product-images storage (signed Release build passed `47488938544`).
- [x] Offer code and start/end schedule controls; customer app filters offers by active schedule and Admin still enforces one active offer. Code validation and schedule editor usability/device verification pending.
- [x] Admin notification history (list, refresh, mark-read and delete; signed Release build passed); added explicit loading, empty, error and retry states (commit `77a05b39`; release build pending). Delivery/recipient status still pending.
- [x] Counter custom items (manual name/price, persisted as custom sale lines), remove-before-save and shareable text receipt after save; signed Release build passed (`47482690315`). Barcode camera scan by matching product SKU and recent counter bill history added; signed Release build passed (`47483199234`), real-device scan verification pending. [x] Offline counter-sale queue now persists complete bill payload + stable client bill UUID in Admin app private preferences before network submission; manual retry sync reuses the same UUID and removes an item only after the idempotent RPC succeeds. Signed Release build passed (`47487652155`); offline phone test pending.
- [x] Configurable low-stock threshold stored in existing `store_inventory_settings` and applied to the inventory alert list; signed Release build passed (`47482815206`). Sales report uses existing RPC data for revenue, known purchase cost, estimated gross profit, missing-cost count and top products; Admin UI now adds KPI cards, daily sales rows and top-product breakdown (signed Release build passed `47489002150`).
- [x] Admin product-review moderation (list, approve/reject; signed Release build passed).
- [x] Website theme editor controls (primary/accent/background colours and light/dark mode) in Admin Settings; signed Release build passed (`47483199234`).
- [x] Holiday dates, temporary pause-until schedule, scheduled opening hours, extra prep time, delivery/pickup toggles, customer notices, shop open/close and delivery/payment settings; latest pause-control signed Release build passed (`47483432651`).

## Backend and reliability checks
- Reuse existing Supabase tables, RPCs and Edge Functions; do not deploy replacement functions or alter working production schemas without an explicit migration review.
- Preserve existing cancellation rules, pickup rules, free-delivery threshold, offer claim semantics, delivery OTP and live-location lifecycle.
- Verify all API calls use correct auth/session handling and never expose service-role credentials in APKs.
- [x] Corrected notification tap Activity class names for Customer and Admin packages; Admin launcher manifest now points to the actual Kotlin Activity class. Verify FCM foreground, background, exact-order tap routing, and Android 13+ notification permission on real devices.
- [x] GitHub Release workflow validates package IDs, version, release signatures and Firebase service before publishing artifacts (latest combined build `47483199234` passed).
- Do not call an APK complete until critical customer and admin journeys are tested end-to-end against Supabase.

## Step 3 — Reliability and checkout validation (source/build complete)
- [x] Customer notifications inbox now exposes loading, failure message and retry; signed Release build passed (run 47497680846).
- [x] Admin Sales Report validates the date range (end date cannot precede start date), reports load failures and offers retry; signed Release build passed (run 47498047941).
- [x] Customer stock-alert subscription prevents duplicate taps while a request is pending and shows progress; signed Release build passed (run 47498086706).
- [x] Customer checkout validates non-empty customer name, exactly 10 mobile digits, a delivery address for home delivery, and pickup time for pickup before sending the order; signed Customer/Admin Release build passed (run 47498584477).
- [x] Final CI checks for Step 3: Customer and Admin release variants compiled, the existing release key was decoded, both signed APKs were built, package IDs/version/Firebase configuration/signatures were verified, and artifacts uploaded successfully.
- [ ] Real-device verification remains separate: checkout order submission, notification delivery/tap routing, stock-alert restock delivery, OTP and live-delivery location must be tested on the phones. Step 3 source/build work is complete; end-to-end device verification is not being marked complete.

## Release guardrails
- Keep application IDs stable: `in.yaseenkirana.customer` and `in.yaseenkirana.admin`.
- Preserve the existing new release keystore in GitHub Actions secrets; never generate or commit another key.
- Before the next release, set versionCode above the most recently installed native-compatible release and verify signing-certificate continuity.
- Never claim Play Protect approval; Google Play Protect makes that decision.



- [x] Release version advanced to `versionCode 4` / `1.0.3`; workflow package/version assertions updated together. Signed Release build `47524992230` verified both APKs and uploaded artifact `15934508715`.

- [x] Admin initial refresh fetches its 13 independent data sections concurrently with per-section failure isolation. Signed Release build `47524992230` passed.
- [x] Customer initial storefront refresh now fetches products, categories, banners, offers and public settings concurrently; a failure still surfaces through the existing catalog error/retry UI. Signed Release build `47526736774` passed.
- [x] Saved delivery addresses now support Home/Work/Other labels and label editing while retaining backward compatibility with previously saved plain-text addresses. Signed Release build verification pending.


## Product information presentation — 2026-12-06
- [x] Website customer product cards no longer repeat the full product description below the product name; product detail view now has a dedicated View Information section with Admin-managed Hindi description, expiry date when available, and pack/unit. Existing website Admin product form already writes `description_hi` and `expires_on` to `store_products`.
- [x] Native Admin Add Product and Edit Product already write `description_hi` and `expires_on` to the same existing `store_products` table; no schema migration or Edge Function change required.
- [x] Native Customer StoreApi now selects `expires_on` and maps it to the product model. Product cards hide the description; product detail dialog contains a View Information panel showing description, expiry date when present, and pack/unit.
- [ ] Release build and real-device verification of the product-information flow pending.
- [x] Release version advanced to `versionCode 5` / `1.0.4`; workflow package/version assertions updated together.


## Offline counter single/bundle pricing — 2026-12-06
- [x] Website Admin offline billing now loads existing `store_product_pricing` quantity rules and applies configured single-piece and bundle rates to selected product quantities. Example: 1 = ₹20, 6 = ₹110, 7 = ₹130, 12 = ₹220. Cart quantity edits recalculate bundle totals; manual rate edits switch that line to manual pricing.
- [x] Website caches quantity pricing rules locally alongside cached products so the same configured bundle rates remain available for offline counter billing.
- [x] Native Admin Counter fetches the selected product's existing quantity-pricing row and shows the single/bundle rate and current quantity total. Bill line stores the effective average unit price so saved bill and receipt totals remain accurate.
- [ ] Release build and device verification pending.
- [x] Release version advanced to `versionCode 6` / `1.0.5`; workflow assertions updated.

## Coordinated remaining-feature implementation — 2026-12-06
- [x] Customer product cards now show a piece-wise comparison when single-unit and bundle pricing are configured: single-piece rate, bundle total, effective per-piece rate and savings. Existing pack/weight comparison remains intact.
- [x] Customer Wishlist now shows its saved-item count and provides a confirmation-protected Clear Saved action. Clearing the wishlist does not affect cart items or orders.
- [x] Admin Dashboard now includes today's orders, unique customers represented in the loaded order history, completed-order sales, counter sales and average completed-order value. Counter sales are shown separately to avoid silently combining unlike sales sources.
- [x] Admin offer creation validates code format (3–20 uppercase letters/digits/hyphens) and rejects duplicate codes already present in the loaded offer list. Existing timezone-aware start/end validation and single-active-offer behavior remain in place.
- [ ] Customer saved-address cloud sync and saved-address map-pin selection still require a reviewed backend identity/access design. The current customer app uses mobile + per-device order access key rather than a signed-in customer account; the production schema has no saved-address table/RPC. Do not store customer addresses in an unprotected table or infer identity from mobile number alone.
- [ ] Admin recipient-by-recipient FCM delivery status still requires a reviewed per-recipient delivery-log schema and matching Edge Function changes. Existing `store_fcm_events` records aggregate sent/failed counts only; they cannot truthfully identify which customer received a message.
- [ ] Systematic per-section loading/error/retry states across every remaining Customer and Admin screen are still pending; current global/per-feature retry handling remains as implemented.
- [ ] Release build for this coordinated source update and on-device testing are pending.

## Follow-up implementation — 2026-12-06
- [x] Customer checkout now offers an OpenStreetMap pin picker for home delivery. The selected map center is attached to the order's customer latitude/longitude fields; manually editing the address clears stale coordinates.
- [x] Saved delivery addresses now retain their map latitude/longitude locally on the device. Selecting a saved address restores its saved pin; removing or updating an address also updates its coordinate record.
- [x] Admin offer creation editor now includes India-time ISO date/time examples and Start now / End in 24 hours / Clear dates shortcuts. Start/end parsing and chronological validation run before save.
- [x] Release compile diagnostics were inspected and the nullable bundle/expiry smart-cast and Admin counter-pricing expression errors were patched. The next Actions run must confirm compilation.
- [ ] Saved-address cloud sync and Wishlist cloud sync remain blocked on a secure customer identity and authorization design; local-only storage must not be presented as cross-device sync.
- [ ] Recipient-level FCM delivery status remains blocked on a reviewed per-recipient delivery log and server-side sender changes.
- [x] Customer wishlist restore now waits for saved IDs before writing local preferences, preventing the initial empty Compose state from erasing an existing wishlist.
- [x] Monthly ration restore now waits for saved items/month archive processing before persisting, preventing the initial empty state from overwriting a saved list.
- [x] Customer pack/weight pricing now loads in bounded batches of six products concurrently, reducing sequential catalog wait while limiting backend request bursts.
- [ ] Latest signed release build and real-device verification remain pending.


## Native reliability pass — 2026-12-06
- [x] Shared OkHttp client now bounds API calls with a 45-second overall call timeout, 20-second connect timeout, and 30-second read/write timeouts; transient connection retry is explicitly enabled. This applies to normal REST/RPC and multipart complaint-photo uploads.
- [x] Customer and Admin release versions advanced together to versionCode 7 / versionName 1.0.6; CI package/version assertions updated to match. The existing release signing key and Firebase secrets are unchanged.
- [ ] Confirm the new signed Release build succeeds before distributing version 1.0.6.
- [ ] Continue systematic screen-level loading/error/retry audit and real-device Customer/Admin end-to-end tests.
- [ ] Secure saved-address/Wishlist cloud sync requires a customer identity/auth design review; recipient-level FCM delivery receipts require a server-side per-recipient logging design. Neither is represented as complete.


## Admin notification history auto-load — 2026-12-06
- [x] Opening the Admin Notifications tab now automatically fetches notification history instead of showing an empty state until the user manually presses Refresh. Existing loading, failure, and retry states are reused; no backend changes.
- [ ] Signed Release build and real-device tab-entry/refresh verification pending.

## Admin pricing safety — 2026-12-06
- [x] Pack/weight pricing editor now tracks whether existing pricing rules loaded successfully. Save Pricing remains disabled until the existing configuration fetch succeeds; a failed load shows an explicit retry action. This prevents an intermittent API failure from allowing default/empty editor values to overwrite a product's real pricing rules.
- [ ] Signed Release build and real-device retry/save behavior verification pending.


## Multi-term product search — 2026-12-07
- [x] Customer catalog search now tokenizes whitespace/comma/semicolon-separated queries and matches any term across English name, Hindi name, Hindi description and Admin-managed `search_keywords`.
- [x] Customer product API now fetches `search_keywords` from the existing `store_products` column; no schema migration required.
- [x] Admin Products inventory now searches product English/Hindi names, SKU/barcode field and `search_keywords`, with multi-term matching and result count.
- [x] Combined Customer/Admin signed Release build passed in GitHub Actions run 47749784105. CI compiled both release variants, built signed APKs, verified package IDs/version/signatures/Firebase messaging service, and uploaded artifact 16029652057.
- [ ] Real-device test remains: Customer search query `atta shakkar daal`; Admin search by product name, SKU/barcode and keyword. Do not mark the search flow device-verified until user confirms.


## Step 9 — Customer checkout and order-access resilience — 2026-12-07
- [x] Checkout now sends the normalized 10-digit customer mobile and trimmed customer name to the order RPC, matching the validation already shown to the customer.
- [x] Once the order RPC succeeds, its order ID is persisted immediately. A later failure while binding the customer's secure My Orders access no longer reports the whole checkout as failed, which could otherwise cause duplicate orders on retry.
- [x] Failed access binding is stored locally with the matching mobile number and retried when My Orders is opened/refreshed; it is cleared only after the bind succeeds.
- [x] My Orders manual and automatic refresh use the normalized 10-digit mobile; automatic refresh also retries any pending access binding.
- [ ] Signed Release build and real-device checkout/network-interruption verification pending.

## Step 10 — Admin inventory bulk-save reliability — 2026-12-07
- [x] Category bulk inventory save now counts each successfully committed product update. If a later product update fails, Admin reports the exact partial completion count and refreshes server data instead of showing a generic failure that hides already-saved changes.
- [x] The bulk editor stays open after a partial failure so the operator can inspect and retry remaining changes.
- [x] Bulk price and stock validation now rejects negative, non-finite and invalid numeric values before enabling Save.
- [x] On any save failure, Admin attempts a server refresh—even when the first request's result is uncertain—so the operator can reconcile actual server state before retrying.
- [ ] Latest signed Release build and real-device partial-network-failure verification pending.


## Step 11 — Admin Quick Edit dialog reliability — 2026-12-07
- [x] Product Quick Edit content now scrolls vertically inside the bounded dialog, so lower fields and Save Changes remain reachable on smaller screens.
- [x] Quick Edit rejects negative, invalid and non-finite selling price/stock values and invalid optional MRP; save is locked during image upload/API update and the dialog cannot be dismissed mid-save.
- [ ] Signed build and physical-device test on the user's Android screen size pending.

## Step 12 — Admin long-form editor usability — 2026-12-07
- [x] Pack & Weight Pricing editor now scrolls within its dialog rather than clipping fields below the visible area.
- [x] Edit Banner form now scrolls within its dialog; Add Product, Create Offer and Order/Bill dialogs already had bounded scrolling.
- [ ] Signed build and physical-device verification of all long editor forms pending.


## Step 13 — Admin payment-status save confirmation — 2026-12-08
- [x] Admin payment-status update now requests PostgREST `return=representation` and verifies that a matching order row was actually updated.
- [x] The API rejects blank order IDs and unsupported payment states, and verifies the returned `payment_status` matches the requested state.
- [x] The Admin dialog only shows “Payment marked as received” after the server confirms the saved row; failures remain visible and do not close the dialog.
- [x] Customer and Admin release versions advanced together to versionCode 19 / versionName 1.1.8; CI package/version assertions updated.
- [ ] Signed Release build and real-device payment-status save/reopen verification pending.


## Step 14 — Customer order UPI payment QR — 2026-12-08
- [x] Customer My Orders now generates a standards-based UPI payment URI using the configured UPI ID, payee name, exact order total, INR currency and order-number note.
- [x] The order screen renders a dedicated scannable payment QR for unpaid UPI orders and retains the Open UPI App action using the same payload.
- [x] The QR is not shown for paid orders, cash orders, disabled UPI, invalid UPI configuration, or non-positive totals. The UI clearly states that payment status changes only after Admin confirmation.
- [x] Customer and Admin release versions advanced together to versionCode 20 / versionName 1.1.9; CI assertions updated.
- [ ] Signed Release build and real-device scan/payment confirmation remain pending.


## 2026-12-08 — Step 3 Customer bill details
- Added a dedicated **View Bill Details** action to each Customer My Orders card.
- The bill view shows order number/date, customer and delivery or pickup details, item-wise quantity and line amount, item subtotal, any difference between subtotal and stored grand total as delivery/other charges or discount/adjustment, grand total, payment method/status, order status and any Admin bill-revision note.
- Amounts are derived from the saved order record; the app does not recalculate or overwrite the server's authoritative order total. Existing shareable text invoice, PDF export, order QR and UPI payment QR remain separate and unchanged.
- Customer and Admin release versions advanced together to versionCode 21 / 1.2.0; GitHub Actions assertions updated.
- [ ] Signed Release CI and physical-device layout/content verification pending. Verify long item lists, zero/negative adjustment, pickup orders, and revised bills on device.


## 2026-12-08 — Step 4 Customer shop availability enforcement
- Public shop settings now include `pause_until`, `holiday_start`, and `holiday_end` from `store_shop_control`.
- Customer app evaluates manual shop closure, temporary pause (ISO date/time; date-only pause remains active through that India-local date), inclusive holiday date range, and scheduled daily opening/closing time using Asia/Kolkata local time.
- Availability is refreshed in the UI every 30 seconds while the app is open. Cart checkout is disabled when the shop is unavailable, and the checkout submission handler rechecks current shop, fulfilment and payment availability.
- Customer-facing closure text uses Admin's configured closed message when supplied, otherwise a clear reason-specific message.
- Both APK versions advanced together to versionCode 22 / 1.2.1; release workflow assertions updated.
- [ ] Signed Release CI and physical-device tests pending: manual close, pause expiry, holiday boundaries, before/open/after hours, and refresh after Admin changes settings.


## Step 5 — Customer wishlist and saved-address reliability
- Saved-address storage is now namespaced by the registered customer mobile number, preventing different customer profiles on the same Android device from seeing one another's saved addresses.
- Existing unscoped address data is migrated once to the currently saved mobile profile; address labels and latitude/longitude are preserved.
- Updating a saved address now detects map-coordinate-only changes, so changing the pin without editing the text/label still enables the update action.
- Wishlist behavior remains device-local, consistent with the website's localStorage implementation; no schema or Supabase migration was introduced.
- Release version advanced to 1.2.2 / versionCode 23 for both APKs. CI/device verification pending.


## Step 6 — Live delivery marker and Android restock alerts
- Customer My Orders continues to refresh order data every 15 seconds; the delivery map now plots the courier's latest latitude/longitude as a separate live marker and draws a courier-to-customer segment while retaining the shop-to-customer route.
- Restock subscription now requires the server's explicit `ok` plus `subscribed`/`already_available` response before showing success.
- Admin inventory quick edit and category bulk editor trigger the authenticated `restock-notify` action when stock transitions from zero to positive for an available product.
- The deployed `yaseen-fcm` Edge Function now sends restock alerts to both web and Android customer tokens, rather than web tokens only.
- Both apps advanced to 1.2.3 / versionCode 24. Build and device verification pending.


## Step 7 — Admin tools and receipt workflow
- Counter billing now offers a PDF export path using Android's document picker; receipts paginate when the text exceeds one page. The existing text-share action and offline idempotent queue remain unchanged.
- An unknown scanned barcode now pre-fills the Add Product form's SKU/barcode field instead of stopping at an instruction to open Quick Edit manually.
- Theme Studio now displays a live preview of primary/accent/background colours and selected light/dark mode, and validates all three HEX values before save.
- Customer Directory remains derived from order history because the current website/native data model does not provide a separate all-customers directory source; it shows distinct mobiles, names, order count, spend and order history.
- Both APKs advanced to versionName 1.2.4 / versionCode 25. Build and device verification pending.


## 2026-12-13 — Main-only challenge verification
- All ongoing native work is committed to `main`; the repository currently has only the `main` branch.
- Customer and Admin FCM exact-target routing now forwards order, feedback and product identifiers on cold and warm notification launches. Native release workflow #813 passed all compile, signing, package/version, Firebase service, artifact upload and public-release steps.
- Signed release: Android v1.2.8, versionCode 29. Public assets: `admin-release.apk` and `customer-release.apk`.
- Website main workflow #31 passed after the matching FCM payload change; website FCM Edge Function is active at version 16. Photo Search V2 is active at version 1.
- Photo Search V2 compares actual customer/catalogue images, batches catalogue photos in groups of 12, handles up to 250 photo-bearing products per request, and applies a visual confidence threshold. Customer APK source includes result auto-scroll; device verification remains separate.
- Supabase production migration history includes the current feature migrations through photo-search rate limiting, admin function search-path hardening and overlapping RLS policy consolidation. Project status is ACTIVE_HEALTHY and the Health advisor reports no issues.
- Security review confirms exposed customer RPCs are intentional public customer flows with validation; admin RPCs require authenticated admin membership; privileged functions use an empty search_path, while trigger-only functions are not executable by anon/authenticated. Supabase still reports Leaked Password Protection disabled; enable this in Auth password security settings before treating the security checklist as fully clear.
- Remaining physical-device verification is reserved for the single final user test round. Festival image selection in Admin and the dedicated illustrated Festival Specials section in Customer, plus the reported APK Photo Search scroll refinement, remain explicit post-challenge polish tasks.
