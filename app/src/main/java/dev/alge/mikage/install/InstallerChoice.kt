package dev.alge.mikage.install

import android.net.Uri

/**
 * The installer settings, kept as one string in [dev.alge.mikage.data.Settings.installer]:
 *
 * - `""` — Android's own prompt (the default, and what every older version did)
 * - `shizuku` — Shizuku, no prompt
 * - `other:<package>` — an installer app on the phone
 */
object InstallerChoice {
    const val SYSTEM = ""
    const val SHIZUKU = "shizuku"
    private const val OTHER = "other:"

    /** The stored value as a form the settings screen can show, without guessing at installed apps. */
    fun id(packageName: String): String = OTHER + packageName

    fun packageOf(stored: String): String? = stored.takeIf { it.startsWith(OTHER) }?.removePrefix(OTHER)?.takeIf { it.isNotEmpty() }

    /** Whether [stored] means Shizuku. */
    fun isShizuku(stored: String): Boolean = stored == SHIZUKU

    /**
     * True when the APK can be handed to another app. Android only lets a content:// URI cross an app
     * boundary, and only when the receiver may read it.
     */
    fun canShare(uri: Uri): Boolean = uri.scheme == "content"
}
