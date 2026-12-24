package com.example.forge

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exports the bundled offline iOS Companion (both the zero-Xcode Safari web app and the
 * native SwiftUI/Xcode source kit) from app assets so LocalForge can be transferred to
 * an iPhone/iPad offline and communicate back via the shared BFSK Acoustic Air-Link.
 */
object IosCompanionExporter {

    private const val ASSET_ROOT = "ios_companion"
    private const val WEB_APP_ASSET = "$ASSET_ROOT/localforge_ios_companion.html"

    fun listCompanionAssets(context: Context): List<String> {
        val out = mutableListOf<String>()
        fun walk(path: String) {
            val children = context.assets.list(path) ?: return
            if (children.isEmpty()) {
                out.add(path)
            } else {
                children.forEach { child -> walk("$path/$child") }
            }
        }
        walk(ASSET_ROOT)
        return out.sorted()
    }

    fun exportWebAppFile(context: Context): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val outFile = File(dir, "localforge_ios_companion.html")
        context.assets.open(WEB_APP_ASSET).use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output)
            }
        }
        return outFile
    }

    fun exportSwiftUiKitZip(context: Context): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val zipFile = File(dir, "LocalForgeIOS_Kit.zip")
        val assets = listCompanionAssets(context)
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            assets.forEach { assetPath ->
                val entryName = assetPath.removePrefix("$ASSET_ROOT/")
                zos.putNextEntry(ZipEntry(entryName))
                context.assets.open(assetPath).use { input ->
                    input.copyTo(zos)
                }
                zos.closeEntry()
            }
        }
        return zipFile
    }

    fun shareWebApp(context: Context): Result<File> = runCatching {
        val file = exportWebAppFile(context)
        launchShareIntent(context, file, "text/html", "Share LocalForge iOS Web App")
        file
    }

    fun shareSwiftUiKit(context: Context): Result<File> = runCatching {
        val file = exportSwiftUiKitZip(context)
        launchShareIntent(context, file, "application/zip", "Share LocalForge iOS SwiftUI Kit")
        file
    }

    private fun launchShareIntent(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
