# Yaseen Kirana Store — Native Android

Fresh native Android rebuild using Kotlin and Jetpack Compose.

## Apps
- Customer app
- Admin app (including delivery management)

## Architecture
- Native Android UI; no WebView/PWA wrapper.
- Shared Supabase backend with the existing Yaseen Kirana Store website.
- Existing FCM backend integration is preserved; no replacement functions are deployed.
- Release builds are signed using GitHub Actions secrets. Never commit signing keys, passwords, service-role keys, or Firebase service-account credentials.

## Branding
Use the official website logo (`assets/yaseen-kirana-store-logo.svg`) for app branding and launcher icon artwork in both apps.

## Project safety
The legacy Android repository and live website repository are reference-only and must not be modified as part of this rebuild.
