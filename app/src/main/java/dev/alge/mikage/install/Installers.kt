package dev.alge.mikage.install

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * The installers Android can hand an APK to. Mikage always builds clones itself, but how a built
 * APK reaches the phone is the phone's own choice: Android's installer, or an installer app that
 * can open APK files.
 */
/** An app that can install APKs from a file, found by asking Android who opens .apk files. */
data class InstallerApp(val packageName: String, val label: String) {
    /** What is stored in settings for this one. */
    val id: String get() = InstallerChoice.id(packageName)
}

/**
 * Finds installer apps and hands APKs to them. It only ever *offers* a file to the app the user
 * picked; that app still checks the APK, and Android still checks it.
 */
object Installers {
    /** The type installer apps advertise for "I can install this APK". */
    private const val APK_MIME = "application/vnd.android.package-archive"

    /** The app-op behind "allow installing unknown apps". */
    private const val OPSTR_INSTALL = "android:request_install_packages"

    /** Matches the FileProvider authority in the manifest. */
    private const val AUTHORITY_SUFFIX = ".install"

    /**
     * Every app on the phone that can install an APK, sorted by name. Two reasons an app shows up
     * here: it says it handles APKs (`queryIntentActivities`), or it is a file manager/store with an
     * explicit install screen (`install-packages`). Both are what Android calls installers.
     */
    fun all(context: Context): List<InstallerApp> {
        val pm = context.packageManager
        val found = LinkedHashMap<String, InstallerApp>()
        fun add(packageName: String?) {
            if (packageName == null || packageName == context.packageName || packageName in found) return
            // Android only lets an app install what it was built to install, so this is the real test:
            // a file manager or a chat app that merely opens APKs never asks for this.
            if (!canInstall(context, packageName)) return
            val info = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull() ?: return
            found[packageName] = InstallerApp(packageName, pm.getApplicationLabel(info).toString())
        }
        val probe = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("file:///mikage.apk"), APK_MIME)
        }
        pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY).forEach { add(it.activityInfo?.packageName) }
        // The intent Android uses when it asks "who should install packages?", which the app stores use.
        pm.queryIntentActivities(Intent("android.intent.action.INSTALL_PACKAGE"), 0).forEach { add(it.activityInfo?.packageName) }
        return found.values.sortedBy { it.label.lowercase() }
    }

    /**
     * Whether [packageName] is allowed to install apps. Android's record of the permission itself is
     * unhelpful here (it reads ungranted even for installers that work), so the app-op behind it is
     * asked instead: that is what the "allow installing unknown apps" switch actually sets.
     */
    private fun canInstall(context: Context, packageName: String): Boolean = runCatching {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val uid = context.packageManager.getApplicationInfo(packageName, 0).uid
        val mode = ops.unsafeCheckOpNoThrow(OPSTR_INSTALL, uid, packageName)
        mode == AppOpsManager.MODE_ALLOWED || (mode == AppOpsManager.MODE_DEFAULT &&
            context.packageManager.checkPermission(android.Manifest.permission.REQUEST_INSTALL_PACKAGES, packageName) == PackageManager.PERMISSION_GRANTED)
    }.getOrDefault(false)

    /** The stored choice as an app, if it is one that is still installed. */
    fun chosen(context: Context): InstallerApp? = InstallerChoice.packageOf(stored(context))
        ?.let { pkg -> all(context).firstOrNull { it.packageName == pkg } }

    fun stored(context: Context): String = dev.alge.mikage.data.Settings(context).installer

    /**
     * Opens [app]'s install screen with Mikage's APKs. A split set goes together, the same way
     * Android's own prompt takes it. Returns what went wrong, or null when the app was opened.
     */
    fun handOff(context: Context, app: InstallerApp, apks: List<File>): String? = runCatching {
        require(apks.isNotEmpty()) { "Nothing to install" }
        // Its own provider, so the other app never gets access to anything else in Mikage's storage.
        val uris = apks.map { FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, it) }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setPackage(app.packageName)
            if (uris.size == 1) {
                setDataAndType(uris[0], APK_MIME)
            } else {
                setDataAndType(uris[0], APK_MIME)
                clipData = android.content.ClipData.newRawUri(apks[0].name, uris[0]).apply {
                    uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) }
                }
            }
            // NEW_TASK: the build runs from a view model, not from an activity.
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        null
    }.exceptionOrNull()?.let { it.message ?: "That installer didn't open" }
}
