plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android { namespace="in.yaseenkirana.core"; compileSdk=35; defaultConfig { minSdk=24 }; compileOptions { sourceCompatibility=JavaVersion.VERSION_17; targetCompatibility=JavaVersion.VERSION_17 }; kotlinOptions { jvmTarget="17" } }
dependencies { implementation("com.squareup.okhttp3:okhttp:4.12.0"); implementation("com.google.firebase:firebase-messaging:24.1.1") }
