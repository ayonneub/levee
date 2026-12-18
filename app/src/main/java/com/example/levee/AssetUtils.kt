package com.example.levee

import android.content.Context
import java.io.File

object AssetUtils {
    /**
     * Copies an asset to internal storage (once) and returns its absolute path.
     * The copy is refreshed whenever the app is reinstalled/updated, so replacing
     * a model file in assets/ never leaves a stale old copy behind.
     */
    fun assetFilePath(context: Context, assetName: String): String {
        val dir = File(context.filesDir, "models").apply { mkdirs() }
        val file = File(dir, assetName)

        val installTime = context.packageManager
            .getPackageInfo(context.packageName, 0).lastUpdateTime

        if (file.exists() && file.length() > 0 && file.lastModified() >= installTime) {
            return file.absolutePath
        }

        // Remove leftovers from the old flat layout to free space.
        File(context.filesDir, assetName).delete()

        val tmp = File(dir, "$assetName.tmp")
        context.assets.open(assetName).use { input ->
            tmp.outputStream().use { output -> input.copyTo(output, 1 shl 16) }
        }
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
        return file.absolutePath
    }
}
