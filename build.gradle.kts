import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootPlugin
import org.jetbrains.kotlin.gradle.targets.js.npm.NpmExtension

plugins {
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.vanniktech.maven.publish) apply false
}

plugins.withType<NodeJsRootPlugin> {
    extensions.configure<NpmExtension>("kotlinNpm") {
        // Mocha 12 breaks Kotlin's reporter. Remove these when Kotlin can use a newer Mocha.
        // Match only the old major versions that Mocha 11 requests.
        override("diff@7", "^8.0.3")
        override("serialize-javascript@6", "^7.1.4")
        override("glob@10", "^14.0.6")
        override("minimatch@9", "^11.0.8")
    }

    // npm tools read the workspace alongside the lock. Only an explicit upgrade writes snapshots.
    val workspace = layout.buildDirectory.dir("js")
    val store = layout.projectDirectory.dir("kotlin-js-store")
    val manifests = fileTree(workspace) {
        include("package.json", "packages/*/package.json")
    }
    val snapshots = manifests.elements.map { files ->
        files.associate { file ->
            val relativePath = file.asFile.relativeTo(workspace.get().asFile).path
            file.asFile to store.file(relativePath).asFile
        }
    }
    tasks.named { it == "kotlinUpgradePackageLock" }.configureEach {
        inputs.files(manifests)
        outputs.files(snapshots.map { it.values })
        doLast {
            snapshots.get().forEach { (source, target) -> source.copyTo(target, overwrite = true) }
        }
    }
}
