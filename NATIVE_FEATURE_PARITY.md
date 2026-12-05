# Yaseen Kirana Store — Native Kotlin Feature Parity

Baseline: `main` branch of this native repository, compared against the current customer and admin website source.
Working branch: `kotlin-feature-parity`.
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
- [x] Saved delivery addresses (local save, select and remove in checkout; edit/labels, map-pin selection and cloud sync still pending).
- [x] Checkout current-location capture button with reverse-geocoded address plus GPS coordinates; permission/GPS-denied manual-address fallback. Customer/shop/delivery map still requires live-device verification.
- [x] Wishlist/favourites (local persistence + saved-product filter; sync and richer wishlist management still pending).
- [x] Monthly ration list (device persistence, month archive, pack selection, quantity editing/removal, estimated total and add-entire-list-to-cart; build verification passed, device verification pending).
- [x] Customer notifications inbox and unread count (website Edge Function actions verified; signed Release build passed, device verification pending).
- [x] Product review submission from completed orders (server RPC validates eligibility); approved public review cards show average rating and count (signed Customer/Admin Release build passed `47487984807`; real-device display check pending).
- [x] Stock-alert subscription for zero-stock products (registered mobile required; actual restock notification delivery still needs verification).
- [x] One-tap reorder from order history (available products only; checkout rechecks stock and price). [x] Shareable text invoice from order history. [x] Save Invoice as PDF using Android document picker and native PDF generation; signed Release build passed (`47486391604`), saved-file rendering/share verification on device pending.
- [x] Customer complaint history per order (status, description and admin reply) plus optional JPG/PNG/WEBP complaint photo upload (5 MB limit); photos stored in private `store-complaint-photos` bucket, Admin reads time-limited signed URLs and previews photos; Customer/Admin combined signed Release build passed (`47486824971`); real-device upload/preview test pending.
- [x] Best-value comparison for weight packs (lowest comparable price per kg); bundle-mode price label and conditional bundle savings badge now shown on product cards (signed Customer/Admin Release builds passed `47488464987` and `47488642557`); broader piece-comparison UX and device verification pending. [x] Customer pricing defaults to the first available pack, honors single-unit configured price and recognizes bundle pricing mode; signed Release build passed (`47483199234`), checkout validation still needs a real customer order.
- [x] Hindi voice search launcher and WhatsApp support shortcut (device availability/launch verification pending).
- Customer home catalog now has explicit connection retry; My Orders refresh now exposes an error and retry state (signed Release build passed `47489044732`). Product pack/weight pricing fetch now tracks partial API failures and shows a dedicated retry action rather than silently hiding the failed price-option load (commit `f9b33bc6`; release build `47495563839` passed). Systematic loading/error/retry pass across all remaining screens is still pending.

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

## Release guardrails
- Keep application IDs stable: `in.yaseenkirana.customer` and `in.yaseenkirana.admin`.
- Preserve the existing new release keystore in GitHub Actions secrets; never generate or commit another key.
- Before the next release, set versionCode above the most recently installed native-compatible release and verify signing-certificate continuity.
- Never claim Play Protect approval; Google Play Protect makes that decision.


