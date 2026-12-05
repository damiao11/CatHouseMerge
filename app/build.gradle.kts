plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.example.cathousemerge"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.cathousemerge"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.3.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes {
        create("benchmark") {
            initWith(getByName("release"))
            applicationIdSuffix = ".benchmark"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            isDebuggable = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // SoundPool and MediaPlayer open audio through file descriptors, which needs uncompressed entries.
    androidResources { noCompress += "ogg" }
    sourceSets["main"].assets.directories.add(layout.buildDirectory.dir("generated/game-assets").get().asFile.path)
    sourceSets["main"].res.directories.add(layout.buildDirectory.dir("generated/game-res").get().asFile.path)
}

val prepareGameAssets by tasks.registering(Sync::class) {
    from(rootProject.file("android-assets/rooms")) { into("rooms") }
    from(rootProject.file("android-assets/scenes")) { into("scenes") }
    // Music, ambience and sound effects (docs/15); the manifest and README stay out of the APK.
    from(rootProject.file("android-assets/audio")) {
        include("**/*.ogg")
        into("audio")
    }
    from(rootProject.file("docs/data")) {
        include("*.json")
        into("content")
    }
    into(layout.buildDirectory.dir("generated/game-assets"))
}

val prepareGameResources by tasks.registering(Sync::class) {
    from(rootProject.file("android-assets/drawable")) {
        into("drawable-nodpi")
        // UI-v1 uses the original transparent generators; do not package the old tray variants.
        exclude("gen_*_?_tray.png")
    }
    into(layout.buildDirectory.dir("generated/game-res"))
}

tasks.named("preBuild") { dependsOn(prepareGameAssets, prepareGameResources) }

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2026.02.01"))
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    debugImplementation("androidx.compose.ui:ui-tooling")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.02.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
