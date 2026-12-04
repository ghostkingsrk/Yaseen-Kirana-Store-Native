# Yaseen Kirana Store — WebView rebuild

This branch is isolated from `main`; the existing native release source and signing workflow remain untouched.

## Target
- Two separate Android release APKs: Customer and Admin.
- Load the live store website in Android WebView so website-side UI and feature updates do not require an APK rebuild.
- Keep native Firebase Cloud Messaging (FCM) in each APK. The website's browser push/service-worker flow is not a substitute for Android FCM.
- Route notification taps to the relevant website order/details page.
- Support Android runtime notification permission, location permission, file chooser, external UPI/payment intents, telephone links, downloads, back navigation, session cookies, and safe HTTPS navigation.
- Use the existing release signing secrets; never create or commit a new keystore.

## Known source facts
- Website source repository: `ghostkingsrk/yaseen-kirana-store-website`.
- Customer website entry: `/`; Admin website entry: `/admin/`.
- Website currently includes browser FCM code in `fcm-client.js`; native FCM registration and tap routing must be integrated independently.
- Current native app IDs are `in.yaseenkirana.customer` and `in.yaseenkirana.admin`. Preserve these unless signing/package compatibility checks show an unavoidable conflict.
- Website repository and production website are reference-only; this branch must not modify them.

## Release gates
1. Confirm the exact production HTTPS origin before enabling WebView navigation.
2. Implement and build both WebView apps.
3. Verify APK signatures using the existing GitHub Actions secrets.
4. Test customer/admin login, order flows, file upload, UPI intent, location permission, FCM receipt, and notification tap routing.
5. Do not claim Play Protect approval; it is determined by Google's scanning/reputation systems.
