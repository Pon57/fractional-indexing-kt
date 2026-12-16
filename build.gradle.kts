import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootPlugin
import org.jetbrains.kotlin.gradle.targets.js.npm.NpmExtension

plugins {
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.vanniktech.maven.publish) apply false
}

plugins.withType<NodeJsRootPlugin> {
    extensions.configure<NpmExtension>("kotlinNpm") {
        // Mocha 12 breaks Kotlin's reporter. Limit replacements to the ranges used by Mocha 11.
        override("diff@7", "^8.0.3")
        override("serialize-javascript@6", "^7.1.4")
        override("glob@10", "^14.0.6")
        override("minimatch@9", "^11.0.8")
    }

    // Dependabot needs the generated npm workspace next to its lockfile.
    val workspace = layout.buildDirectory.dir("js")
    val store = layout.projectDirectory.dir("kotlin-js-store")
    val manifests = fileTree(workspace) {
        include("package.json", "packages/*/package.json")
    }
    tasks.named { it == "kotlinUpgradePackageLock" }.configureEach {
        // An explicit upgrade must also restore missing or edited snapshots.
        outputs.upToDateWhen { false }
        doLast {
            for (file in manifests) {
                val path = file.relativeTo(workspace.get().asFile).path
                file.copyTo(store.file(path).asFile, overwrite = true)
            }
        }
    }
}
