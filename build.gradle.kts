plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    // Week 5: the serialization compiler plugin, applied in :app.
    alias(libs.plugins.kotlin.serialization) apply false
}
