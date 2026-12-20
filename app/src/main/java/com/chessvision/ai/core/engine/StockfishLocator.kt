package com.chessvision.ai.core.engine

import android.content.Context
import java.io.File

/**
 * Finds a runnable Stockfish binary.
 *
 * The engine ships inside the APK as a native library (jniLibs/arm64-v8a/libstockfish.so) because
 * Android only allows executing files from the app's native library directory. If that binary is
 * missing, a copy unpacked into internal storage is tried as a fallback.
 */
object StockfishLocator {

    fun locate(context: Context): File? {
        // nativeLibraryDir is null when there is no native library directory at all (the JVM test
        // runner is one such environment), and File(null) is a NullPointerException.
        val nativeDir = context.applicationInfo.nativeLibraryDir?.let { File(it) }
        val candidates = listOfNotNull(
            nativeDir?.let { File(it, "libstockfish.so") },
            nativeDir?.let { File(it, "libstockfish_exec.so") },
            File(context.filesDir, "stockfish"),
        )
        for (file in candidates) {
            if (file.exists() && file.canExecute()) return file
        }
        return candidates.firstOrNull { it.exists() }
    }

    /** Unpacks an asset copy when the packaged native library is absent. */
    fun installFromAssets(context: Context, assetName: String = "stockfish"): File? {
        return try {
            val target = File(context.filesDir, "stockfish")
            if (!target.exists()) {
                context.assets.open(assetName).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
            target.setExecutable(true)
            if (target.exists()) target else null
        } catch (_: Exception) {
            null
        }
    }

    fun describe(context: Context): String {
        val file = locate(context)
        return if (file == null) {
            "Stockfish binary not found in ${context.applicationInfo.nativeLibraryDir}"
        } else {
            "Stockfish at ${file.absolutePath} (${file.length()} bytes)"
        }
    }
}
