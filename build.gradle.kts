plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
// Android plugins are applied per module; when -PcoreOnly=true they are never resolved.
