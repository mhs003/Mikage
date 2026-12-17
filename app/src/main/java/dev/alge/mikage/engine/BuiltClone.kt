package dev.alge.mikage.engine

import android.content.Context
import dev.alge.mikage.data.CloneConfig
import java.io.File

/**
 * Keeps the most recent build of each clone, so a clone that was uninstalled can be put back without
 * building it again. One folder per clone, holding exactly the APKs that build produced.
 */
object BuiltClone {
    /** Where a clone's last build waits: `files/built/<clone id>/`. */
    fun dir(context: Context, config: CloneConfig): File = File(File(context.filesDir, "built"), config.id)

    /** The APKs of the last build, in install order (base first), or empty when there isn't one. */
    fun apks(context: Context, config: CloneConfig): List<File> =
        dir(context, config).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".apk") && it.length() > 0 }
            ?.sortedBy { it.name }
            .orEmpty()

    fun exists(context: Context, config: CloneConfig): Boolean = apks(context, config).isNotEmpty()

    /** Replaces what was kept with [apks] — the newest build — and returns whether it worked. */
    fun save(context: Context, config: CloneConfig, apks: List<File>): Boolean = runCatching {
        val target = dir(context, config)
        target.deleteRecursively()
        target.mkdirs()
        apks.forEachIndexed { i, apk ->
            // Numbered, so a split set keeps the order it was built in.
            apk.copyTo(File(target, "%02d-${apk.name}".format(i)), overwrite = true)
        }
        true
    }.getOrDefault(false)

    fun delete(context: Context, config: CloneConfig) {
        dir(context, config).deleteRecursively()
    }
}
