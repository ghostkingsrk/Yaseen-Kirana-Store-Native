# WebView release implementation

The Customer app loads the live Customer storefront at `https://yaseen-kirana-store-website.shahrukhkhan16805.workers.dev/`.
The Admin app loads the live Admin panel at `https://yaseen-kirana-store-website.shahrukhkhan16805.workers.dev/admin/`.

## Android integration
- Each APK keeps the existing application ID and uses the existing repository release keystore secrets.
- Release version is 108 / 2.0.0 so it can update an installed version 1 package when the signing certificate matches.
- Native Firebase Messaging registers Android platform tokens with the existing `yaseen-fcm` Edge Function.
- The Admin token is registered after the website Supabase session appears in local storage; Customer token registration links the mobile number when available.
- Android FCM sends high-priority data-only messages so `StoreMessagingService` creates the notification and carries its exact website path into the tap intent.
- The WebView permits only the configured HTTPS website origin internally; external schemes (UPI, telephone, email, maps, and other HTTPS links) are handed to Android.
- File selection, browser storage/cookies, runtime notification/location permissions, and WebView back navigation are enabled.

## Deployment and validation
- This branch has its own Actions workflow: `.github/workflows/webview-release.yml`.
- Build verifies both release APK signatures and uploads both APKs as one artifact.
- Real-device checks are still required for FCM receipt/tap routing, Admin session token registration, file uploads, location permission, UPI handoff, and order flows.
- Google Play Protect results cannot be guaranteed by a local build; Google makes the final reputation/scanning decision.
