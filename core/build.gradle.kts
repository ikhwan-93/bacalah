plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.sqldelight)
    alias(libs.plugins.skie)
}

kotlin {
    jvm()
    android { namespace = "app.bacalah.core"; compileSdk = 36; minSdk = 28 }
    iosArm64()
    iosSimulatorArm64()
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            implementation(libs.sqldelight.coroutines)
            implementation(libs.multiplatform.settings)
            implementation(libs.okio)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.multiplatform.settings.test)
            implementation(libs.ktor.client.mock)
            implementation(libs.okio.fakefilesystem)
        }
        jvmMain.dependencies { implementation(libs.ktor.client.okhttp); implementation(libs.sqldelight.sqlite.driver) }
        androidMain.dependencies { implementation(libs.ktor.client.okhttp); implementation(libs.sqldelight.android.driver) }
        iosMain.dependencies { implementation(libs.ktor.client.darwin); implementation(libs.sqldelight.native.driver) }
    }

    targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
        binaries.framework {
            baseName = "Core"
            isStatic = true
        }
    }
    }
}

dependencies {
    constraints {
        "androidMainImplementation"("com.squareup.okhttp3:okhttp") {
            version { strictly("5.4.0") }
            because("OkHttp 5.5.x requires compileSdk 37; core's Android target compiles against SDK 36")
        }
    }
}

sqldelight {
    databases { create("BacalahDatabase") { packageName = "app.bacalah.core.db" } }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("bacalah.smoke", (project.findProperty("smoke") as String?) ?: "false")
}
