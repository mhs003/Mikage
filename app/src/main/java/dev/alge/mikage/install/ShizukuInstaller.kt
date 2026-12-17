package dev.alge.mikage.install

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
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

    /** How long to wait for the shell service to start. Weak phones take a while to load a second dex. */
    private const val BIND_SECONDS = 30L

    @Volatile private var service: IShellService? = null

    fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean = isRunning() && runCatching {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /**
     * True when Mikage declared Shizuku's shell permission. Shizuku refuses to start a user service
     * for an app that doesn't, however it has been asked, so it is worth telling the user separately
     * from the runtime permission they grant in Shizuku's own prompt.
     */
    fun hasShellPermission(context: Context): Boolean = runCatching {
        context.packageManager.checkPermission(SHELL_PERMISSION, context.packageName) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Whether a silent install can be attempted at all, without starting anything. */
    fun isUsable(context: Context): Boolean = isRunning() && hasShellPermission(context) && hasPermission()

    fun requestPermission() {
        if (isRunning() && !Shizuku.isPreV11()) Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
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
        !hasShellPermission(context) -> "This build doesn't have Shizuku's shell permission. Reinstall Mikage, then restart Shizuku (a reboot does it)."
        !hasPermission() -> "Shizuku is running but Mikage isn't authorised yet."
        else -> null
    }

    private suspend fun bind(context: Context): IShellService {
        problem(context)?.let { throw ServiceUnavailable(it) }
        return withTimeout(BIND_SECONDS * 1000) {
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
                        if (binder == null || !binder.pingBinder()) return
                        val s = IShellService.Stub.asInterface(binder)
                        service = s
                        if (cont.isActive) cont.resume(s)
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        service = null
                    }
                }
                runCatching { Shizuku.bindUserService(args, conn) }
                    .onFailure { cont.resumeWithException(ServiceUnavailable("Shizuku refused the shell service: ${it.message}")) }
            }
        }
    }

    /** The shell service couldn't be started, for a reason [message] explains. */
    class ServiceUnavailable(override val message: String) : Exception(message)

    /** Shizuku's shell permission, declared in the manifest; the server checks it before starting a user service. */
    private const val SHELL_PERMISSION = "moe.shizuku.manager.permission.ADB_SHELL"
}
