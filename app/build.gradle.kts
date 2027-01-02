import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
}

abstract class BundleSelfSourceTask : DefaultTask() {
  @get:Internal
  abstract val repoRootDir: DirectoryProperty

  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val sourceInputs: ConfigurableFileCollection

  @get:OutputDirectory
  abstract val outputAssetsDir: DirectoryProperty

  @TaskAction
  fun bundle() {
    val root = repoRootDir.get().asFile
    val outRoot = File(outputAssetsDir.get().asFile, "self_source")
    if (outRoot.exists()) outRoot.deleteRecursively()
    outRoot.mkdirs()

    val manifestEntries = mutableListOf<String>()

    fun copyRelative(relPath: String) {
      val src = File(root, relPath)
      if (!src.exists() || !src.isFile) return
      val dst = File(outRoot, relPath)
      dst.parentFile?.mkdirs()
      src.copyTo(dst, overwrite = true)
      manifestEntries += relPath.replace('\\', '/')
    }

    listOf(
      "ARCHITECTURE_MAP.md",
      "settings.gradle.kts",
      "build.gradle.kts",
      "gradle/libs.versions.toml",
      "gradle/wrapper/gradle-wrapper.properties",
      ".github/workflows/build-apk.yml",
      "app/build.gradle.kts",
      "app/proguard-rules.pro",
      "app/src/main/AndroidManifest.xml"
    ).forEach(::copyRelative)

    listOf(
      "app/src/main/java/com/example",
      "app/src/main/res/values",
      "app/src/main/res/xml"
    ).forEach { dirRel ->
      val dir = File(root, dirRel)
      if (dir.exists()) {
        dir.walkTopDown()
          .filter { it.isFile }
          .forEach { file ->
            val rel = file.relativeTo(root).path.replace('\\', '/')
            copyRelative(rel)
          }
      }
    }

    manifestEntries.sort()
    File(outRoot, "manifest.txt").writeText(manifestEntries.joinToString("\n"), Charsets.UTF_8)
  }
}

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  defaultConfig {
    applicationId = "com.aistudio.localforge.qxmvpk"
    minSdk = 26
    targetSdk = 37
    versionCode = 19
    versionName = "19.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      val enableR8 = project.findProperty("nexus.r8")?.toString()?.equals("true", ignoreCase = true) == true
      isCrunchPngs = false
      isMinifyEnabled = enableR8
      isShrinkResources = enableR8
      ndk {
        // Keep ARM ABIs in release AAB to drop ~150MB of x86/x86_64 native libs
        // (debug builds retain all ABIs for x86_64 emulator previews).
        abiFilters += listOf("arm64-v8a", "armeabi-v7a")
      }
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

androidComponents {
  onVariants { variant ->
    val capName = variant.name.replaceFirstChar { it.uppercase() }
    val rootDir = rootProject.layout.projectDirectory
    val bundleTask = tasks.register<BundleSelfSourceTask>("bundleSelfSource$capName") {
      repoRootDir.set(rootDir)
      sourceInputs.from(
        listOf(
          "ARCHITECTURE_MAP.md",
          "settings.gradle.kts",
          "build.gradle.kts",
          "gradle/libs.versions.toml",
          "gradle/wrapper/gradle-wrapper.properties",
          ".github/workflows/build-apk.yml",
          "app/build.gradle.kts",
          "app/proguard-rules.pro",
          "app/src/main/AndroidManifest.xml"
        ).map { rootDir.file(it) }
      )
      sourceInputs.from(
        listOf(
          "app/src/main/java/com/example",
          "app/src/main/res/values",
          "app/src/main/res/xml"
        ).map { rootDir.dir(it) }
      )
    }
    variant.sources.assets?.addGeneratedSourceDirectory(
      bundleTask,
      BundleSelfSourceTask::outputAssetsDir
    )
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  // implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.llamatik.library)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.stream.webrtc.android)
  implementation(libs.mlkit.text.recognition)
  implementation(libs.mlkit.barcode.scanning)
  implementation(libs.mlkit.image.labeling)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}
