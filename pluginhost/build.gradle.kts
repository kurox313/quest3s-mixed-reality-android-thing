import com.android.build.api.variant.LibraryAndroidComponentsExtension
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "io.github.kurox313.roomtop.pluginhost"
    compileSdk = 34

    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        // Unit tests read the real plugin folders in ../plugins and ../community.
        unitTests.all { it.workingDir = projectDir }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.webkit)
    testImplementation(libs.junit)
    // Android's org.json is only a stub in local unit tests; use the real one there.
    testImplementation("org.json:json:20240303")
}

/**
 * Packs the built-in plugins and the plugin SDK from ../plugins into the APK's assets
 * (assets/spatial-plugins/...), so they are edited in one place and tested with the same tools
 * community plugins use.
 */
abstract class PackPluginAssets @Inject constructor(private val fs: FileSystemOperations) : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val pluginsDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun pack() {
        val src = pluginsDir.get().asFile
        fs.sync {
            into(outputDir.get().asFile.resolve("spatial-plugins"))
            from(src.resolve("sdk")) {
                include("spatial-plugin.js", "spatial-ui.css")
                into("sdk")
            }
            from(src.resolve("builtin")) { into("builtin") }
            from(src.resolve("system")) { into("system") }
            exclude("**/dist/**", "**/.*", "**/*.zip", "**/*.md")
        }
    }
}

val packPluginAssets = tasks.register<PackPluginAssets>("packPluginAssets") {
    pluginsDir.set(rootProject.layout.projectDirectory.dir("plugins"))
}

extensions.getByType<LibraryAndroidComponentsExtension>().onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(packPluginAssets, PackPluginAssets::outputDir)
}
