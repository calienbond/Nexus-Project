package com.example.forge

import android.content.Context
import com.example.data.model.ProjectTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class WorkspaceFileNode(
    val relativePath: String,
    val name: String,
    val sizeBytes: Long
)

/**
 * Manages real on-device App Forge project workspaces inside app-private storage (filesDir/workspaces/).
 * Scaffolds complete Android Compose APK-ready Gradle projects (with GitHub Actions APK builder) and live HTML/JS apps.
 */
class WorkspaceManager(private val context: Context) {

    private fun rootDir(): File = File(context.filesDir, "workspaces").apply { mkdirs() }

    fun projectDir(projectId: String): File = File(rootDir(), projectId).apply { mkdirs() }

    suspend fun scaffoldProject(
        projectId: String,
        appName: String,
        packageName: String,
        target: ProjectTarget
    ) = withContext(Dispatchers.IO) {
        val dir = projectDir(projectId)
        when (target) {
            ProjectTarget.WEB_APP -> scaffoldWebApp(dir, appName)
            ProjectTarget.ANDROID_COMPOSE -> scaffoldAndroidComposeApp(dir, appName, packageName)
        }
    }

    suspend fun scaffoldRelativityTimeMachine(projectId: String) = withContext(Dispatchers.IO) {
        val dir = projectDir(projectId)
        RelativityTimeMachineBlueprint.writeTo(dir)
    }

    /**
     * Unpacks LocalForge's own bundled source code and ARCHITECTURE_MAP.md from APK assets
     * into an editable App Forge workspace so local GGUFs can inspect, edit, and export a modified APK project.
     */
    suspend fun scaffoldSelfSourceProject(projectId: String): Int = withContext(Dispatchers.IO) {
        val dir = projectDir(projectId)
        val assets = context.assets
        val manifestText = runCatching {
            assets.open("self_source/manifest.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrDefault("")

        val entries = manifestText.lines().map { it.trim() }.filter { it.isNotBlank() }
        var copied = 0
        entries.forEach { relPath ->
            runCatching {
                val outFile = safeResolve(projectId, relPath)
                outFile.parentFile?.mkdirs()
                assets.open("self_source/$relPath").use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
                copied++
            }
        }
        copied
    }

    suspend fun readSelfArchitectureMap(): String = withContext(Dispatchers.IO) {
        runCatching {
            context.assets.open("self_source/ARCHITECTURE_MAP.md")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
        }.getOrDefault("")
    }

    suspend fun listFiles(projectId: String): List<WorkspaceFileNode> = withContext(Dispatchers.IO) {
        val base = projectDir(projectId)
        if (!base.exists()) return@withContext emptyList()
        base.walkTopDown()
            .filter { it.isFile }
            .map { file ->
                val rel = file.relativeTo(base).path.replace('\\', '/')
                WorkspaceFileNode(
                    relativePath = rel,
                    name = file.name,
                    sizeBytes = file.length()
                )
            }
            .sortedBy { it.relativePath }
            .toList()
    }

    suspend fun readFile(projectId: String, relativePath: String): String = withContext(Dispatchers.IO) {
        val target = safeResolve(projectId, relativePath)
        if (target.exists() && target.isFile) target.readText(Charsets.UTF_8) else ""
    }

    suspend fun writeFile(projectId: String, relativePath: String, content: String) = withContext(Dispatchers.IO) {
        val target = safeResolve(projectId, relativePath)
        target.parentFile?.mkdirs()
        target.writeText(content, Charsets.UTF_8)
    }

    suspend fun deleteFile(projectId: String, relativePath: String) = withContext(Dispatchers.IO) {
        val target = safeResolve(projectId, relativePath)
        if (target.exists() && target.isFile) target.delete()
    }

    suspend fun deleteProjectDir(projectId: String) = withContext(Dispatchers.IO) {
        projectDir(projectId).deleteRecursively()
    }

    suspend fun buildWebPreviewHtml(projectId: String): String = withContext(Dispatchers.IO) {
        val base = projectDir(projectId)
        val indexHtml = File(base, "index.html")
        val stylesCss = File(base, "styles.css")
        val appJs = File(base, "app.js")

        var html = if (indexHtml.exists()) indexHtml.readText() else """
            <!DOCTYPE html>
            <html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"></head>
            <body style="background:#0B0E14;color:#F3F5F8;font-family:sans-serif;padding:24px;">
            <h2>No index.html found</h2><p>Ask your Coder GGUF to generate an index.html file.</p>
            </body></html>
        """.trimIndent()

        if (stylesCss.exists()) {
            val css = stylesCss.readText()
            html = html.replace(Regex("""<link[^>]*href=["']styles\.css["'][^>]*>""", RegexOption.IGNORE_CASE), "")
            html = if (html.contains("</head>", ignoreCase = true)) {
                html.replace("</head>", "<style>\n$css\n</style>\n</head>", ignoreCase = true)
            } else {
                "<style>\n$css\n</style>\n$html"
            }
        }
        if (appJs.exists()) {
            val js = appJs.readText()
            html = html.replace(Regex("""<script[^>]*src=["']app\.js["'][^>]*>\s*</script>""", RegexOption.IGNORE_CASE), "")
            html = if (html.contains("</body>", ignoreCase = true)) {
                html.replace("</body>", "<script>\n$js\n</script>\n</body>", ignoreCase = true)
            } else {
                "$html\n<script>\n$js\n</script>"
            }
        }
        html
    }

    suspend fun exportProjectToZipStream(projectId: String, outputStream: OutputStream) =
        withContext(Dispatchers.IO) {
            val base = projectDir(projectId)
            ZipOutputStream(outputStream).use { zip ->
                base.walkTopDown()
                    .filter { it.isFile }
                    .forEach { file ->
                        val entryName = file.relativeTo(base).path.replace('\\', '/')
                        zip.putNextEntry(ZipEntry(entryName))
                        BufferedInputStream(FileInputStream(file)).use { input ->
                            input.copyTo(zip)
                        }
                        zip.closeEntry()
                    }
            }
        }

    suspend fun exportProjectToCacheZip(projectId: String, projectName: String): File =
        withContext(Dispatchers.IO) {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeName = projectName.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "localforge_app" }
            val zipFile = File(exportDir, "${safeName}.zip")
            FileOutputStream(zipFile).use { fos ->
                exportProjectToZipStream(projectId, fos)
            }
            zipFile
        }

    private fun safeResolve(projectId: String, relativePath: String): File {
        val base = projectDir(projectId).canonicalFile
        val clean = CodeBlockExtractor.sanitizeRelativePath(relativePath)
        val resolved = File(base, clean).canonicalFile
        require(resolved.path.startsWith(base.path)) { "Invalid path traversal" }
        return resolved
    }

    private fun scaffoldWebApp(dir: File, appName: String) {
        File(dir, "index.html").writeText(
            """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>$appName</title>
              <link rel="stylesheet" href="styles.css" />
            </head>
            <body>
              <main class="shell">
                <span class="pill">FORGED ON-DEVICE</span>
                <h1>$appName</h1>
                <p class="sub">Interactive app built locally inside LocalForge. Ask your Coder GGUF to transform this into any tool, game, or dashboard.</p>
                <div class="card">
                  <div class="counter" id="count">0</div>
                  <div class="row">
                    <button class="btn secondary" id="dec">−1</button>
                    <button class="btn primary" id="inc">+1 Forge</button>
                  </div>
                </div>
              </main>
              <script src="app.js"></script>
            </body>
            </html>
            """.trimIndent()
        )
        File(dir, "styles.css").writeText(
            """
            * { box-sizing: border-box; margin: 0; padding: 0; }
            body {
              min-height: 100vh;
              background: radial-gradient(circle at top right, #18263b, #0b0e14 60%);
              color: #f3f5f8;
              font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
              display: flex;
              align-items: center;
              justify-content: center;
              padding: 20px;
            }
            .shell { width: 100%; max-width: 420px; }
            .pill {
              display: inline-block;
              font-size: 11px;
              letter-spacing: 0.14em;
              padding: 6px 10px;
              border-radius: 999px;
              background: rgba(34, 211, 238, 0.14);
              color: #22d3ee;
              border: 1px solid rgba(34, 211, 238, 0.35);
              margin-bottom: 14px;
            }
            h1 { font-size: 28px; margin-bottom: 8px; }
            .sub { color: #9aa6bd; font-size: 14px; line-height: 1.5; margin-bottom: 22px; }
            .card {
              background: rgba(18, 23, 34, 0.9);
              border: 1px solid #242f44;
              border-radius: 18px;
              padding: 24px;
              text-align: center;
            }
            .counter { font-size: 54px; font-weight: 700; color: #ffb020; margin-bottom: 18px; }
            .row { display: flex; gap: 12px; }
            .btn {
              flex: 1;
              border: none;
              border-radius: 12px;
              padding: 14px;
              font-size: 15px;
              font-weight: 600;
              cursor: pointer;
            }
            .primary { background: #22d3ee; color: #081018; }
            .secondary { background: #1e293b; color: #f3f5f8; }
            """.trimIndent()
        )
        File(dir, "app.js").writeText(
            """
            let value = 0;
            const el = document.getElementById('count');
            const render = () => { el.textContent = value; };
            document.getElementById('inc').addEventListener('click', () => {
              value += 1;
              render();
              console.log('Incremented counter to', value);
            });
            document.getElementById('dec').addEventListener('click', () => {
              value -= 1;
              render();
            });
            """.trimIndent()
        )
    }

    private fun scaffoldAndroidComposeApp(dir: File, appName: String, packageName: String) {
        val pkgPath = packageName.replace('.', '/')
        val mainActivityDir = File(dir, "app/src/main/java/$pkgPath").apply { mkdirs() }
        val resValuesDir = File(dir, "app/src/main/res/values").apply { mkdirs() }
        val workflowDir = File(dir, ".github/workflows").apply { mkdirs() }

        File(dir, "settings.gradle.kts").writeText(
            """
            pluginManagement {
                repositories {
                    google()
                    mavenCentral()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                repositories {
                    google()
                    mavenCentral()
                }
            }
            rootProject.name = "${appName.replace("\"", "")}"
            include(":app")
            """.trimIndent()
        )

        File(dir, "build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.application") version "8.7.3" apply false
                id("org.jetbrains.kotlin.android") version "2.0.21" apply false
                id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
            }
            """.trimIndent()
        )

        File(dir, "app/build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.application")
                id("org.jetbrains.kotlin.android")
                id("org.jetbrains.kotlin.plugin.compose")
            }

            android {
                namespace = "$packageName"
                compileSdk = 35

                defaultConfig {
                    applicationId = "$packageName"
                    minSdk = 24
                    targetSdk = 35
                    versionCode = 1
                    versionName = "1.0"
                }

                buildFeatures {
                    compose = true
                }

                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
                kotlinOptions {
                    jvmTarget = "17"
                }
            }

            dependencies {
                implementation(platform("androidx.compose:compose-bom:2024.10.01"))
                implementation("androidx.activity:activity-compose:1.9.3")
                implementation("androidx.compose.material3:material3")
                implementation("androidx.compose.ui:ui")
                implementation("androidx.compose.ui:ui-tooling-preview")
            }
            """.trimIndent()
        )

        File(dir, "app/src/main/AndroidManifest.xml").writeText(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application
                    android:allowBackup="true"
                    android:label="@string/app_name"
                    android:supportsRtl="true"
                    android:theme="@android:style/Theme.Material.NoActionBar">
                    <activity
                        android:name=".MainActivity"
                        android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
            """.trimIndent()
        )

        File(resValuesDir, "strings.xml").writeText(
            """
            <resources>
                <string name="app_name">$appName</string>
            </resources>
            """.trimIndent()
        )

        File(mainActivityDir, "MainActivity.kt").writeText(
            """
            package $packageName

            import android.os.Bundle
            import androidx.activity.ComponentActivity
            import androidx.activity.compose.setContent
            import androidx.activity.enableEdgeToEdge
            import androidx.compose.foundation.layout.*
            import androidx.compose.material3.*
            import androidx.compose.runtime.*
            import androidx.compose.ui.Alignment
            import androidx.compose.ui.Modifier
            import androidx.compose.ui.unit.dp

            class MainActivity : ComponentActivity() {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    enableEdgeToEdge()
                    setContent {
                        MaterialTheme(colorScheme = darkColorScheme()) {
                            Surface(modifier = Modifier.fillMaxSize()) {
                                AppHomeScreen()
                            }
                        }
                    }
                }
            }

            @Composable
            fun AppHomeScreen() {
                var count by remember { mutableIntStateOf(0) }
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("$appName", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(12.dp))
                    Text("Forged on-device with LocalForge GGUF", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = { count++ }) {
                        Text("Tapped ${'$'}count times")
                    }
                }
            }
            """.trimIndent()
        )

        File(workflowDir, "build-apk.yml").writeText(
            """
            name: Build Debug APK
            on:
              push:
              workflow_dispatch:
            jobs:
              build-apk:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@v4
                  - uses: actions/setup-java@v4
                    with:
                      distribution: temurin
                      java-version: 17
                  - uses: gradle/actions/setup-gradle@v4
                    with:
                      gradle-version: 8.10.2
                  - name: Build Debug APK
                    run: gradle assembleDebug
                  - name: Upload APK Artifact
                    uses: actions/upload-artifact@v4
                    with:
                      name: ${appName.lowercase().replace(Regex("[^a-z0-9]"), "-")}-debug-apk
                      path: app/build/outputs/apk/debug/*.apk
            """.trimIndent()
        )
    }
}
