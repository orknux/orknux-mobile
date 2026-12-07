package io.mszymanski.orknux.mobile.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Android 17 drops, without a word, an app's connections to the local network unless it holds
 * ACCESS_LOCAL_NETWORK - a runtime permission. A self-hosted server is very often on that network, so the app asks for
 * it before the first connection to such an address, and says what is wrong when it is refused.
 */
object LocalNetwork {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    /** The release that started enforcing it, for an app that targets it. */
    private const val ENFORCED_FROM = 37

    const val REFUSED =
        "Orknux may not reach your local network, so it cannot reach a server on it. " +
            "Allow Nearby devices under Settings, Apps, Orknux, Permissions: Android files the local network under it."

    const val MAYBE_REFUSED =
        "If the server is on your local network, Orknux needs your permission to reach it."

    fun applies(): Boolean = Build.VERSION.SDK_INT >= ENFORCED_FROM

    fun granted(context: Context): Boolean =
        !applies() || ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Whether connecting to [base] needs the permission this phone has not given yet. */
    suspend fun mustAsk(context: Context, base: String): Boolean {
        if (granted(context)) return false
        val host = runCatching { Uri.parse(base).host }.getOrNull() ?: return false
        return isLocal(host)
    }

    /** A name that resolves to an address on the local network, or a `.local` one, which only the local network answers. */
    suspend fun isLocal(host: String): Boolean {
        if (host.endsWith(".local", ignoreCase = true)) return true
        val addresses = withContext(Dispatchers.IO) { runCatching { InetAddress.getAllByName(host).toList() }.getOrDefault(emptyList()) }
        return addresses.any(::isLocalAddress)
    }

    /**
     * The private and link-local ranges, IPv4 and IPv6 alike. The phone's own loopback is not the local network:
     * `localhost` through `adb reverse` was never blocked.
     */
    fun isLocalAddress(address: InetAddress): Boolean = when (address) {
        is Inet4Address -> address.isSiteLocalAddress || address.isLinkLocalAddress
        is Inet6Address -> address.isLinkLocalAddress || address.isSiteLocalAddress || (address.address[0].toInt() and 0xFE) == 0xFC
        else -> false
    }

    /** The app's page in Settings, where a permission refused for good is given after all. */
    fun openSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
