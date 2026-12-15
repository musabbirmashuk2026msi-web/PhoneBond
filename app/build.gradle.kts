import java.net.URI
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val secrets = Properties().apply {
    val secretsFile = rootProject.file("secrets.properties")
    if (secretsFile.exists()) secretsFile.inputStream().use(::load)
}
fun quotedBuildConfig(value: String): String = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""
val supabaseUrl = secrets.getProperty("SUPABASE_URL", "").trim()
val supabaseAnonKey = secrets.getProperty("SUPABASE_ANON_KEY", "").trim()
val supabaseProjectUrl = runCatching { URI(supabaseUrl) }.getOrNull()
val validSupabaseUrl = supabaseProjectUrl?.let { uri ->
    uri.scheme == "https" &&
        uri.userInfo == null &&
        uri.port == -1 &&
        uri.path.orEmpty() in setOf("", "/") &&
        uri.query == null &&
        uri.fragment == null &&
        uri.host?.lowercase()?.matches(Regex("[a-z0-9]{20}\\.supabase\\.co")) == true
} == true
require(validSupabaseUrl) {
    "A valid HTTPS Supabase project URL is required in secrets.properties (SUPABASE_URL)."
}
require(supabaseAnonKey.isNotEmpty() && supabaseAnonKey.none(Char::isWhitespace)) {
    "A nonempty public Supabase anon key is required in secrets.properties (SUPABASE_ANON_KEY)."
}

android {
    namespace = "com.phonebond"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.phonebond"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "SUPABASE_URL", quotedBuildConfig(supabaseUrl))
        buildConfigField("String", "SUPABASE_ANON_KEY", quotedBuildConfig(supabaseAnonKey))
    }

    buildFeatures { buildConfig = true }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.tink.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.sqlite.ktx)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.work.runtime)
    implementation(libs.okhttp)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.zxing)
    implementation(libs.zxing.android.embedded)
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    ksp(libs.androidx.room.compiler)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}

if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}
