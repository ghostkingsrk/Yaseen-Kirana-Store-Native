plugins {
 id("com.android.library")
 id("org.jetbrains.kotlin.android")
 id("org.jetbrains.kotlin.plugin.compose")
}
android {
 namespace="com.yaseen.kirana.core"
 compileSdk=35
 defaultConfig { minSdk=24 }
 compileOptions { sourceCompatibility=JavaVersion.VERSION_17; targetCompatibility=JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget="17" }
 buildFeatures { compose=true }
}
dependencies {
 implementation(platform("androidx.compose:compose-bom:2025.03.00"))
 implementation("androidx.compose.ui:ui")
 implementation("androidx.compose.animation:animation")
 implementation("androidx.compose.material3:material3")
 implementation("com.squareup.okhttp3:okhttp:4.12.0")
 implementation("com.google.firebase:firebase-messaging:24.1.1")
 implementation("androidx.security:security-crypto:1.1.0")
 implementation("androidx.core:core-ktx:1.15.0")
 testImplementation("junit:junit:4.13.2")
}
