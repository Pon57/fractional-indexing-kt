import org.gradle.kotlin.dsl.android
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.targets.js.npm.tasks.KotlinPackageJsonTask
import org.jetbrains.kotlin.gradle.ExperimentalJsTestDsl
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.vanniktech.maven.publish)
}

group = "dev.pon"
val versionFile = rootProject.file("VERSION")
version = versionFile.readText().trim()

// A version bump must regenerate the npm workspaces even in a warm checkout.
tasks.withType<KotlinPackageJsonTask>().configureEach {
    inputs.file(versionFile)
}

val runPerformanceTests = providers.gradleProperty("runPerformanceTests")
    .map { it.toBooleanStrict() }
    .getOrElse(false)

dependencyLocking {
    lockAllConfigurations()
    lockMode.set(LockMode.STRICT)
}

// Kotlin creates this metadata lookup only on macOS. It references this project itself,
// so locking it would add a host-specific empty entry without pinning any module.
configurations.named { it == "swiftPMDependenciesForLockFilesMetadataClasspath" }.configureEach {
    resolutionStrategy.deactivateDependencyLocking()
}

kotlin {
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation()
    explicitApi()
    jvmToolchain(libs.versions.jvmToolchain.get().toInt())

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.fromTarget(libs.versions.jvmTarget.get()))
        }
        testRuns.named("test") {
            executionTask.configure {
                useJUnitPlatform()
                if (!runPerformanceTests) {
                    filter {
                        excludeTestsMatching(
                            "dev.pon.fractionalindexing.FractionalIndexGeneratorPerformanceRegressionTest",
                        )
                    }
                }
            }
        }
    }

    android {
        namespace = "dev.pon.fractionalindexing"
        compileSdk = libs.versions.androidCompileSdk.get().toInt()
        minSdk = libs.versions.androidMinSdk.get().toInt()

        compilations.configureEach {
            compileTaskProvider.configure {
                compilerOptions {
                    jvmTarget.set(JvmTarget.fromTarget(libs.versions.jvmTarget.get()))
                }
            }
        }
        withHostTestBuilder {}
    }
    iosArm64()
    iosSimulatorArm64()
    macosArm64()
    js {
        nodejs {
            testTask {
                useMocha {
                    // Growth snapshots run tens of thousands of operations in one functional test.
                    timeout = "30s"
                }
            }
        }
        browser {
            @OptIn(ExperimentalJsTestDsl::class)
            test {
                chromium()
            }
        }
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        nodejs()
    }

    sourceSets.all {
        languageSettings.optIn("kotlin.ExperimentalUnsignedTypes")
    }

    sourceSets {
        commonMain.dependencies {}
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.kotest.framework.engine)
            implementation(libs.kotest.property)
        }
        jvmTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

mavenPublishing {
    publishToMavenCentral()
    signAllPublications()
    coordinates(group.toString(), "fractional-indexing", version.toString())

    pom {
        name = "Fractional Indexing"
        description = "A Kotlin Multiplatform library for generating sortable keys for user-defined ordering with minimal reindexing."
        inceptionYear = "2026"
        url = "https://github.com/Pon57/fractional-indexing-kt"
        licenses {
            license {
                name = "Apache License, Version 2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0"
                distribution = "repo"
            }
        }
        developers {
            developer {
                id = "Pon57"
                name = "Pon"
                url = "https://github.com/Pon57"
            }
        }
        scm {
            url = "https://github.com/Pon57/fractional-indexing-kt"
            connection = "scm:git:https://github.com/Pon57/fractional-indexing-kt.git"
            developerConnection = "scm:git:ssh://git@github.com/Pon57/fractional-indexing-kt.git"
        }
    }
}
