plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose") }
val mapsKey = providers.gradleProperty("MAPS_API_KEY").orElse(providers.environmentVariable("MAPS_API_KEY")).orElse("")
val standaloneMap = providers.gradleProperty("qubatStandaloneMap").map(String::toBoolean).orElse(false).get()
val previewMap = standaloneMap && providers.gradleProperty("qubatPreview").orNull == "true"
android {
    namespace = "kg.qubat.ev"
    compileSdk = 35
    defaultConfig {
        applicationId = if (previewMap) "kg.qubat.ev.map.sparkcheck" else if (standaloneMap) "kg.qubat.ev.map" else "kg.qubat.ev"
        manifestPlaceholders["appLabel"] = if (previewMap) "QUBAT EV 1.17.9" else if (standaloneMap) "QUBAT EV Карта" else "QUBAT EV"
        manifestPlaceholders["chargeScheme"] = if (previewMap) "qubatev-map-test" else if (standaloneMap) "qubatev-map" else "qubatev"
        minSdk = 26
        targetSdk = 35
        versionCode = 45
        versionName = "1.17.9"
        manifestPlaceholders["mapsApiKey"] = mapsKey.get()
        buildConfigField("boolean", "MAPS_CONFIGURED", mapsKey.get().isNotBlank().toString())
        testInstrumentationRunner = "kg.qubat.ev.QubatAndroidTestRunner"
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"),"proguard-rules.pro")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = true }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.maplibre.gl:android-sdk:11.11.0")
    implementation("com.google.maps.android:maps-compose:6.4.1")
    implementation("com.google.android.gms:play-services-maps:19.0.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
