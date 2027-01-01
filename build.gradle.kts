import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootExtension
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootPlugin

plugins {
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.vanniktech.maven.publish) apply false
}

plugins.withType<NodeJsRootPlugin> {
    // Mocha 12 breaks Kotlin's reporter. Keep these replacements local to Mocha 11's old ranges.
    val mochaOverrides = mapOf(
        "diff@7" to "^8.0.3",
        "serialize-javascript@6" to "^7.1.4",
        "glob@10" to "^15.0.14",
        "minimatch@9" to "^11.0.25",
    )
    // Kotlin's npm DSL only supports flat overrides, which npm update can ignore in workspaces.
    extensions.getByType<NodeJsRootExtension>().rootPackageJsonTaskProvider.configure {
        inputs.property("mochaOverrides", mochaOverrides)
        doLast {
            val file = rootPackageJsonFile.get().asFile
            val manifest = JsonParser.parseString(file.readText()).asJsonObject
            val gson = GsonBuilder().setPrettyPrinting().create()
            manifest.getAsJsonObject("overrides").add("mocha", gson.toJsonTree(mochaOverrides))
            file.writeText(gson.toJson(manifest))
        }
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
