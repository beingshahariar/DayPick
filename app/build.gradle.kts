plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
val signingKeys = listOf("DAYPICK_KEYSTORE", "DAYPICK_STORE_PASSWORD", "DAYPICK_KEY_ALIAS", "DAYPICK_KEY_PASSWORD")
val releaseValues = signingKeys.associateWith { providers.environmentVariable(it).orNull }
android {
    namespace = "com.daypick.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "com.daypick.app"
        minSdk = 36
        targetSdk = 37
        versionCode = 14
        versionName = "1.0.12"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        if (releaseValues.values.all { !it.isNullOrBlank() }) {
            create("production") {
                storeFile = file(releaseValues.getValue("DAYPICK_KEYSTORE")!!)
                storePassword = releaseValues["DAYPICK_STORE_PASSWORD"]
                keyAlias = releaseValues["DAYPICK_KEY_ALIAS"]
                keyPassword = releaseValues["DAYPICK_KEY_PASSWORD"]
            }
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".shadeqa"
            versionNameSuffix = "-shade-qa"
        }
        release { signingConfig = signingConfigs.findByName("production") }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
ksp { arg("room.schemaLocation", "${projectDir}/schemas") }

dependencies {
    implementation("com.materialkolor:material-color-utilities:2.1.1")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.room:room-runtime:2.8.3")
    implementation("androidx.room:room-ktx:2.8.3")
    ksp("androidx.room:room-compiler:2.8.3")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("androidx.core:core-splashscreen:1.0.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:1.8.2")
}

