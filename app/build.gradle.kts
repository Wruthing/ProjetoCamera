plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.baselineprofile)
}

// Version: VERSION holds the milestone (2.1.0...). CI passes 2.1.0-build.N+hash on ordinary pushes
// and the plain number on v* tags (D21). Local builds read git for the hash and the branch.
val baseVersion = rootProject.file("VERSION").readText().trim()
fun git(vararg args: String): String? = runCatching {
    providers.exec { commandLine("git", *args); isIgnoreExitValue = true }.standardOutput.asText.get().trim().ifEmpty { null }
}.getOrNull()
val gitHash = providers.gradleProperty("gitHash").orNull ?: git("rev-parse", "--short=7", "HEAD") ?: "desconhecido"
val gitBranch = providers.gradleProperty("gitBranch").orNull ?: git("rev-parse", "--abbrev-ref", "HEAD") ?: "desconhecido"
val buildDate = providers.gradleProperty("buildDate").orElse("local").get()
val appVersion = providers.gradleProperty("appVersion").orElse("$baseVersion-local+$gitHash").get()
val appVersionCode = providers.gradleProperty("appVersionCode").orElse("1").get().toInt()

android {
    namespace = "br.com.projetocamera.app"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig {
        applicationId = "br.com.projetocamera"
        minSdk = 34
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GIT_HASH", "\"$gitHash\"")
        buildConfigField("String", "GIT_BRANCH", "\"$gitBranch\"")
        buildConfigField("String", "BUILD_DATE", "\"$buildDate\"")
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs {
        // CI-generated key (cached in GitHub Actions, never committed). Falls back to the debug key.
        val store = System.getenv("SIGNING_STORE_FILE")
        if (store != null && file(store).exists()) {
            create("ci") {
                storeFile = file(store)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("ci") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources {
            // not used at runtime (no kotlin-reflect, no coroutines debug); the licenses of every
            // component are in assets/licencas and in Mais > Sobre (P1.1, D22)
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/**", "/kotlin/**", "/DebugProbesKt.bin",
                "/META-INF/*.version", "/META-INF/*.kotlin_module", "/META-INF/androidx/**/LICENSE.txt",
            )
        }
    }
    lint {
        abortOnError = true
        // P5.3: every warning of every module (checkDependencies) breaks the build
        warningsAsErrors = true
        checkDependencies = true
        disable += setOf(
            // versions are chosen on purpose and recorded in D10 / D22; Dependabot proposes updates
            "GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi",
            // style suggestions (KTX extension functions), not correctness, performance or accessibility
            "UseKtx",
            // minSdk 34: the platform ExifInterface is current; the AndroidX copy would add a dependency for nothing
            "ExifInterface",
            // the app targets the Galaxy S25 Ultra (arm64-v8a only, abiFilters); there is no ChromeOS build
            "ChromeOsAbiSupport",
        )
    }
}
baselineProfile {
    // generated on the CI emulator by the "perfil" job (D22) and committed to src/release/generated
    automaticGenerationDuringBuild = false
    saveInSrc = true
    dexLayoutOptimization = true
}
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        optIn.add("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
        optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
    }
}

dependencies {
    implementation(project(":studio"))
    implementation(project(":photo"))
    implementation(project(":probe"))
    implementation(project(":core-ui"))
    implementation(project(":gallery"))
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
