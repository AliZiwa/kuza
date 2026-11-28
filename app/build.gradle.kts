plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Week 5: typed JSON out of the model, parsed by generated serializers, no reflection.
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.kuza.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.kuza.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"

        // Week 4: LiteRT-LM ships native code for these two ABIs only. A 32-bit phone would install
        // the APK and crash on the first reply; better that it cannot install it at all.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures { compose = true }

    // Week 7: Koog's transitive jars (Ktor, Jackson, kotlinx-io) each carry their own licence and
    // index files under META-INF, and the APK may hold only one of each name. This is the usual set.
    // Koog's own Android demo excludes "META-INF/**" wholesale; we do not, because kotlin-reflect
    // (which LiteRT-LM uses) finds its services there. If the build names another duplicate, add it here.
    packaging {
        resources {
            excludes += setOf(
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
                "META-INF/{AL2.0,LGPL2.1}",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/*.md",
                "META-INF/io.netty.versions.properties",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)

    // Week 2: classic on-device ML. No LLM, no network, English only.
    implementation(libs.mlkit.smart.reply)
    implementation(libs.kotlinx.coroutines.play.services)

    // Week 3: the first language model. Gemini Nano is not in the APK; AICore owns it.
    implementation(libs.mlkit.genai.summarization)
    implementation(libs.kotlinx.coroutines.guava)

    // Week 4: the friend becomes a model. Gemma 4 E2B on LiteRT-LM, CPU backend, model file not in the APK.
    implementation(libs.litertlm.android)

    // Week 5: structured output. The decoder holds the model to ReplyShape.SCHEMA; this parses what comes out.
    implementation(libs.kotlinx.serialization.json)

    // Week 7: the friend is a Koog agent. The model is still Gemma on LiteRT-LM; Koog drives it through
    // our own LLMClient (see ml/KoogFriend.kt), not through Koog's beta LiteRT client.
    implementation(libs.koog.agents.core)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
