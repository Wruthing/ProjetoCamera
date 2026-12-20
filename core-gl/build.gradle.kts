plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "br.com.projetocamera.gl"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig { minSdk = 34 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    api(project(":core-color"))
    testImplementation(libs.junit)
}
