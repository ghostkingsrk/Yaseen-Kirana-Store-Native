plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose"); id("com.google.gms.google-services") }
val ks=System.getenv("ANDROID_KEYSTORE_PATH")
android {
 namespace="com.yaseen.kirana.customer"; compileSdk=35
 defaultConfig { applicationId="in.yaseenkirana.customer"; minSdk=24; targetSdk=35; versionCode=34; versionName="1.3.3" }
 compileOptions { isCoreLibraryDesugaringEnabled=true; sourceCompatibility=JavaVersion.VERSION_17; targetCompatibility=JavaVersion.VERSION_17 }; kotlinOptions { jvmTarget="17" }; buildFeatures { compose=true }
 if(!ks.isNullOrBlank()) signingConfigs.create("release") { storeFile=file(ks); storePassword=System.getenv("ANDROID_KEYSTORE_PASSWORD"); keyAlias=System.getenv("ANDROID_KEY_ALIAS"); keyPassword=System.getenv("ANDROID_KEY_PASSWORD") }
 buildTypes { getByName("release") { isMinifyEnabled=false; if(!ks.isNullOrBlank()) signingConfig=signingConfigs.getByName("release") } }
}
dependencies {
 coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
 implementation(project(":core")); implementation("androidx.compose.animation:animation"); implementation("androidx.security:security-crypto:1.1.0"); implementation(platform("androidx.compose:compose-bom:2025.03.00"))
 implementation("androidx.activity:activity-compose:1.10.1"); implementation("androidx.fragment:fragment-ktx:1.8.5"); implementation("androidx.biometric:biometric:1.1.0"); implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
 implementation("androidx.compose.ui:ui"); implementation("androidx.compose.ui:ui-tooling-preview")
 implementation("androidx.compose.material3:material3"); implementation("com.google.firebase:firebase-messaging:24.1.1"); implementation("androidx.navigation:navigation-compose:2.8.9"); implementation("io.coil-kt:coil-compose:2.7.0"); implementation("org.osmdroid:osmdroid-android:6.1.20"); implementation("com.google.zxing:core:3.5.3")
 debugImplementation("androidx.compose.ui:ui-tooling")
}
