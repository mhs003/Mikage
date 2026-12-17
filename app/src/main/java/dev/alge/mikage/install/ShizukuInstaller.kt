package dev.alge.mikage.install

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import dev.alge.mikage.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Silent installs through Shizuku (https://shizuku.rikka.app) when it is running and permitted. */
object ShizukuInstaller {
    const val PERMISSION_REQUEST_CODE = 4711

    /**
     * How long to wait for the shell service. Shizuku gives up on a service that hasn't started after
     * 30s, so waiting much longer only makes the failure slower to appear.
     */
    private const val BIND_SECONDS = 32L

    private const val TAG = "MikageShizuku"

    @Volatile private var service: IShellService? = null

    fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    /**
     * Whether Shizuku should let Mikage through. Android's own record of Shizuku's runtime permission
     * can disagree with Shizuku's, since Shizuku also keeps its own list of allowed apps, so a Mikage
     * that has asked and been told yes is taken at its word: if the server still says no, its refusal
     * is reported instead of being guessed at here.
     */
    fun hasPermission(): Boolean {
        if (!isRunning()) return false
        val state = runCatching {
            when {
                Shizuku.isPreV11() -> null
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> true
                // Never asked: the prompt was never shown, so this says nothing about Shizuku's own list.
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_DENIED -> asked
                else -> null
            }
        }.getOrNull()
        return !denied && (state ?: asked)
    }

    /** Set once Mikage has asked Shizuku, so a later "denied" from Android isn't read as a refusal. */
    private var asked = false

    /** Set when Shizuku itself said no to a request; until then, only the server can refuse. */
    @Volatile private var denied = false

    /** Whether a silent install can be attempted at all, without starting anything. */
    fun isUsable(context: Context): Boolean = isRunning() && hasPermission()

    fun requestPermission() {
        if (!isRunning() || Shizuku.isPreV11()) return
        asked = true
        runCatching { Shizuku.requestPermission(PERMISSION_REQUEST_CODE) }
    }

    /** Called when Shizuku reports its answer to our request. */
    fun onPermissionResult(granted: Boolean) {
        asked = true
        if (!granted) denied = true
    }

    suspend fun install(context: Context, apks: List<File>): InstallResult = withContext(Dispatchers.IO) {
        val svc = try {
            shell(context)
        } catch (e: ServiceUnavailable) {
            return@withContext InstallResult(false, e.message ?: "Shizuku is not available")
        }
        val fds = apks.map { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        try {
            val out = svc.installApks(fds, apks.map { it.length() }.toLongArray())
            InstallResult(out.contains("Success"), if (out.contains("Success")) "Installed via Shizuku" else out)
        } finally {
            fds.forEach { runCatching { it.close() } }
        }
    }

    /** Grants one special-access app-op (see ShellService's allowlist) to [packageName]. */
    suspend fun allowAppOp(context: Context, packageName: String, op: String): Boolean = withContext(Dispatchers.IO) {
        val svc = service?.takeIf { it.asBinder().pingBinder() } ?: bind(context)
        svc.allowAppOp(packageName, op).startsWith("Success")
    }

    /** Runs one fixed device setting (see [DeviceSettings]). Null when it worked, else the reason. */
    suspend fun runDeviceSetting(context: Context, id: String): String? = withContext(Dispatchers.IO) {
        val svc = try {
            shell(context)
        } catch (e: ServiceUnavailable) {
            return@withContext e.message
        }
        val out = runCatching { svc.deviceSetting(id) }.getOrElse { return@withContext (it.message ?: "Shizuku refused") }
        if (out == "Success") null else out.removePrefix("Failure:").trim()
    }

    /**
     * Starts [component] (`package/.Activity`), waits [seconds] and reports whether it is still alive,
     * with the filtered log. See [IShellService.testLaunch] for the output format.
     */
    suspend fun testLaunch(context: Context, component: String, seconds: Int = 6): String = withContext(Dispatchers.IO) {
        val svc = shell(context)
        svc.testLaunch(component, seconds)
    }

    /** The shell service for other features, like Spaces. Throws [ServiceUnavailable] when it can't be reached. */
    suspend fun shell(context: Context): IShellService = withContext(Dispatchers.IO) {
        service?.takeIf { it.asBinder().pingBinder() } ?: bind(context)
    }

    /** Why the shell service can't be used, in words a user can act on, or null when it can. */
    fun problem(context: Context): String? = when {
        !isRunning() -> "Shizuku isn't running."
        !hasPermission() -> "Shizuku is running but Mikage isn't authorised yet. Tap Authorize, or allow Mikage in Shizuku's own app list."
        else -> null
    }

    private suspend fun bind(context: Context): IShellService {
        problem(context)?.let { throw ServiceUnavailable(it) }
        val started = System.currentTimeMillis()
        return try {
            withTimeout(BIND_SECONDS * 1000) { awaitService(context, started) }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            Log.w(TAG, "No shell service after ${BIND_SECONDS}s (uid=${context.applicationInfo.uid})")
            // Without a record of its own, Shizuku shows its prompt ("Allow Mikage to use Shizuku?")
            // rather than starting anything, so this is the user's turn, not a fault.
            throw ServiceUnavailable(
                "Shizuku has Mikage at the top of its list, but the shell service never starts. Run Shizuku with wireless debugging again (it writes a record of allowed apps in the old format), or reboot and start it that way.",
            )
        }
    }

    private suspend fun awaitService(context: Context, started: Long): IShellService =
        suspendCancellableCoroutine { cont ->
            // The version changes whenever the service's code does, so a service left running by an
            // older build is replaced instead of being confused with the current one.
            val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, ShellService::class.java.name))
                .daemon(false)
                .processNameSuffix("shell")
                .debuggable(BuildConfig.DEBUG)
                .version(BuildConfig.VERSION_CODE)
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    Log.i(TAG, "Shell service connected in ${System.currentTimeMillis() - started}ms")
                    if (binder == null || !binder.pingBinder()) return
                    val s = IShellService.Stub.asInterface(binder)
                    service = s
                    if (cont.isActive) cont.resume(s)
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    Log.w(TAG, "Shell service went away")
                    service = null
                }
            }
            // Logged, since Shizuku's refusal never reaches the UI any other way.
            runCatching { Shizuku.bindUserService(args, conn) }
                .onSuccess {
                    // Shizuku keeps its answer in its own record and delivers it through the callback,
                    // so the answer to this request arrives at MainViewModel's permission listener.
                    Log.i(TAG, "Asked Shizuku for the shell service (uid=${context.applicationInfo.uid}, v=${BuildConfig.VERSION_CODE})")
                }
                .onFailure {
                    Log.w(TAG, "Shizuku refused the shell service", it)
                    cont.resumeWithException(ServiceUnavailable(refused(it)))
                }
        }

    /**
     * Shizuku's own reason for refusing, in words a user can act on. Its binder calls report a refusal
     * as a SecurityException whose message says which permission it wanted.
     */
    private fun refused(t: Throwable): String {
        val message = t.message.orEmpty()
        denied = t is SecurityException || message.contains("permission", ignoreCase = true)
        if (t is SecurityException) {
            val wanted = message.substringAfter("requires ", "").trim().takeIf { it.isNotEmpty() }
            return "Shizuku refused to start the shell service" + (wanted?.let { " (needs $it). Allow Mikage in Shizuku, then try again." } ?: ".")
        }
        return "Shizuku couldn't start the shell service: ${message.ifEmpty { t.javaClass.simpleName }}"
    }

    /**
     * The shell service couldn't be started, for a reason [message] explains.
     */
    class ServiceUnavailable(override val message: String) : Exception(message)

}
