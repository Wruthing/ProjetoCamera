plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "br.com.projetocamera.studio"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig { minSdk = 34 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        optIn.add("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
        optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
    }
}

dependencies {
    api(project(":probe"))
    api(project(":core-ui"))
    api(project(":gallery"))
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.media3.exoplayer)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
