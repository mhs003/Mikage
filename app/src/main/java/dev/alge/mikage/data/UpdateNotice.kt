package dev.alge.mikage.data

/**
 * When the background check pings about a new Mikage version: only with the update check on,
 * only when Mikage isn't set to download updates itself, and only once per version.
 */
object UpdateNotice {
    fun shouldNotify(checkUpdates: Boolean, installInApp: Boolean, latest: String?, notified: String?): Boolean =
        checkUpdates && !installInApp && latest != null && latest != notified
}
