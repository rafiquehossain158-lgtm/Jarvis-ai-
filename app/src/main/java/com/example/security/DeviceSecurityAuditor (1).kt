package com.example.security

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Read-only audit of this phone's security posture. It never changes a setting, never uploads
 * anything, and only looks at what Android lets a normal app see (on Android 11+ that means
 * launcher apps, which is exactly what the user interacts with).
 */
class DeviceSecurityAuditor(private val context: Context) {

    private val pm: PackageManager = context.packageManager

    fun audit(): SecurityReport {
        val findings = ArrayList<SecurityFinding>()
        guard { checkScreenLock(findings) }
        guard { checkAndroidVersion(findings) }
        guard { checkSecurityPatch(findings) }
        guard { checkEncryption(findings) }
        guard { checkAdbAndDeveloper(findings) }
        guard { checkRootIndicators(findings) }
        guard { checkScreenTimeout(findings) }
        guard { checkAccessibility(findings) }
        guard { checkDeviceAdmins(findings) }
        guard { checkNotificationListeners(findings) }
        guard { checkVpn(findings) }
        val apps = userApps()
        guard { checkApps(apps, findings) }
        return SecurityReport(findings = findings, scannedApps = apps.size)
    }

    private inline fun guard(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
            // One failing check must never break the whole audit.
        }
    }

    // ---------------------------------------------------------------- device checks

    private fun checkScreenLock(out: MutableList<SecurityFinding>) {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return
        out += if (km.isDeviceSecure) {
            SecurityFinding("screen_lock_ok", Severity.INFO)
        } else {
            SecurityFinding("no_screen_lock", Severity.HIGH)
        }
    }

    private fun checkAndroidVersion(out: MutableList<SecurityFinding>) {
        val sdk = Build.VERSION.SDK_INT
        val sev = when {
            sdk < 29 -> Severity.HIGH
            sdk < 31 -> Severity.MEDIUM
            else -> Severity.INFO
        }
        out += SecurityFinding(
            if (sev == Severity.INFO) "os_ok" else "os_old",
            sev,
            listOf(Build.VERSION.RELEASE ?: sdk.toString())
        )
    }

    private fun checkSecurityPatch(out: MutableList<SecurityFinding>) {
        if (Build.VERSION.SDK_INT < 23) return
        val patch = Build.VERSION.SECURITY_PATCH.orEmpty()
        val date = try {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(patch)
        } catch (_: Exception) {
            null
        } ?: return
        val days = ((System.currentTimeMillis() - date.time) / 86_400_000L).toInt()
        val sev = when {
            days > 365 -> Severity.HIGH
            days > 180 -> Severity.MEDIUM
            else -> Severity.INFO
        }
        out += SecurityFinding(
            if (sev == Severity.INFO) "patch_ok" else "patch_old",
            sev,
            listOf(patch, days.toString())
        )
    }

    private fun checkEncryption(out: MutableList<SecurityFinding>) {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return
        val status = dpm.storageEncryptionStatus
        val bad = status == DevicePolicyManager.ENCRYPTION_STATUS_UNSUPPORTED ||
            status == DevicePolicyManager.ENCRYPTION_STATUS_INACTIVE
        out += if (bad) {
            SecurityFinding("no_encryption", Severity.HIGH)
        } else {
            SecurityFinding("encryption_ok", Severity.INFO)
        }
    }

    private fun checkAdbAndDeveloper(out: MutableList<SecurityFinding>) {
        val cr = context.contentResolver
        val adb = Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1
        val dev = Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        out += when {
            adb -> SecurityFinding("adb_on", Severity.MEDIUM)
            dev -> SecurityFinding("dev_options_on", Severity.LOW)
            else -> SecurityFinding("adb_off", Severity.INFO)
        }
    }

    private fun checkRootIndicators(out: MutableList<SecurityFinding>) {
        val paths = listOf(
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/sd/xbin/su",
            "/data/local/xbin/su", "/data/local/bin/su", "/system/app/Superuser.apk",
            "/data/adb/magisk"
        )
        val suFound = paths.any { File(it).exists() }
        val testKeys = (Build.TAGS ?: "").contains("test-keys")
        out += when {
            suFound -> SecurityFinding("root_found", Severity.HIGH)
            testKeys -> SecurityFinding("test_keys", Severity.MEDIUM)
            else -> SecurityFinding("root_none", Severity.INFO)
        }
    }

    private fun checkScreenTimeout(out: MutableList<SecurityFinding>) {
        val ms = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 60_000)
        if (ms > 10 * 60_000) {
            out += SecurityFinding("long_timeout", Severity.LOW, listOf((ms / 60_000).toString()))
        }
    }

    private fun checkAccessibility(out: MutableList<SecurityFinding>) {
        val raw = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val packages = raw.split(':')
            .mapNotNull { it.substringBefore('/').takeIf { p -> p.isNotBlank() } }
            .distinct()
            .filter { it != context.packageName && !isTrustedAccessibility(it) }
        out += if (packages.isEmpty()) {
            SecurityFinding("a11y_ok", Severity.INFO)
        } else {
            SecurityFinding("a11y_third_party", Severity.MEDIUM, packages.map { labelOf(it) }.take(6))
        }
    }

    private fun isTrustedAccessibility(pkg: String): Boolean =
        pkg.startsWith("com.google.android.marvin") ||
            pkg.startsWith("com.google.android.accessibility") ||
            pkg.startsWith("com.android.") ||
            pkg == "com.samsung.accessibility" ||
            pkg == "com.samsung.android.accessibility.talkback"

    private fun checkDeviceAdmins(out: MutableList<SecurityFinding>) {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return
        val admins = dpm.activeAdmins.orEmpty()
            .map { it.packageName }
            .distinct()
            .filter { it != context.packageName }
        if (admins.isNotEmpty()) {
            out += SecurityFinding("device_admins", Severity.LOW, admins.map { labelOf(it) }.take(6))
        }
    }

    private fun checkNotificationListeners(out: MutableList<SecurityFinding>) {
        val raw = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        val packages = raw.split(':')
            .mapNotNull { it.substringBefore('/').takeIf { p -> p.isNotBlank() } }
            .distinct()
            .filter { it != context.packageName && !it.startsWith("com.android.") }
        if (packages.isNotEmpty()) {
            out += SecurityFinding("notif_listeners", Severity.LOW, packages.map { labelOf(it) }.take(6))
        }
    }

    private fun checkVpn(out: MutableList<SecurityFinding>) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return) ?: return
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            out += SecurityFinding("vpn_active", Severity.INFO)
        }
    }

    // ---------------------------------------------------------------- app checks

    @Suppress("DEPRECATION")
    private fun userApps(): List<PackageInfo> {
        val all = try {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getInstalledPackages(
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                )
            } else {
                pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
            }
        } catch (_: Exception) {
            emptyList()
        }
        return all.filter { p ->
            val flags = p.applicationInfo?.flags ?: 0
            p.packageName != context.packageName &&
                (flags and ApplicationInfo.FLAG_SYSTEM) == 0
        }
    }

    private val trustedInstallers = setOf(
        "com.android.vending", "com.sec.android.app.samsungapps", "com.amazon.venezia",
        "com.huawei.appmarket", "com.xiaomi.mipicks", "com.xiaomi.market", "com.heytap.market",
        "com.oppo.market", "com.vivo.appstore", "com.google.android.feedback"
    )

    @Suppress("DEPRECATION")
    private fun installerOf(pkg: String): String? = try {
        if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(pkg).installingPackageName
        } else {
            pm.getInstallerPackageName(pkg)
        }
    } catch (_: Exception) {
        null
    }

    private val sensitivePerms = setOf(
        "android.permission.READ_SMS", "android.permission.RECEIVE_SMS", "android.permission.SEND_SMS",
        "android.permission.READ_CALL_LOG", "android.permission.RECORD_AUDIO", "android.permission.CAMERA",
        "android.permission.READ_CONTACTS", "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION", "android.permission.READ_PHONE_STATE"
    )
    private val smsPerms = setOf(
        "android.permission.READ_SMS", "android.permission.RECEIVE_SMS", "android.permission.SEND_SMS"
    )

    private fun grantedSensitive(p: PackageInfo): Set<String> {
        val names = p.requestedPermissions ?: return emptySet()
        val flags = p.requestedPermissionsFlags ?: return emptySet()
        val granted = HashSet<String>()
        for (i in names.indices) {
            val isGranted = i < flags.size &&
                (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            if (isGranted && names[i] in sensitivePerms) granted += names[i]
        }
        return granted
    }

    private fun checkApps(apps: List<PackageInfo>, out: MutableList<SecurityFinding>) {
        if (apps.isEmpty()) return

        val sideloaded = apps.filter { installerOf(it.packageName) !in trustedInstallers }
        val risky = apps.filter {
            val g = grantedSensitive(it)
            (g.any { perm -> perm in smsPerms } && g.size >= 3) || g.size >= 5
        }
        val sideloadedRisky = sideloaded.filter { s -> risky.any { it.packageName == s.packageName } }
        val overlay = apps.filter {
            it.requestedPermissions?.contains("android.permission.SYSTEM_ALERT_WINDOW") == true
        }

        out += when {
            sideloaded.isEmpty() -> SecurityFinding("sideload_none", Severity.INFO)
            sideloaded.size > 3 -> SecurityFinding(
                "sideloaded", Severity.MEDIUM,
                listOf(sideloaded.size.toString()) + sideloaded.map { labelOf(it.packageName) }.take(5)
            )
            else -> SecurityFinding(
                "sideloaded", Severity.LOW,
                listOf(sideloaded.size.toString()) + sideloaded.map { labelOf(it.packageName) }.take(5)
            )
        }
        if (sideloadedRisky.isNotEmpty()) {
            out += SecurityFinding(
                "sideloaded_risky", Severity.HIGH,
                sideloadedRisky.map { labelOf(it.packageName) }.take(5)
            )
        } else if (risky.isNotEmpty()) {
            out += SecurityFinding("risky_perms", Severity.LOW, risky.map { labelOf(it.packageName) }.take(6))
        }
        if (overlay.isNotEmpty()) {
            out += SecurityFinding(
                "overlay_apps", Severity.LOW,
                listOf(overlay.size.toString()) + overlay.map { labelOf(it.packageName) }.take(4)
            )
        }
    }

    private fun labelOf(pkg: String): String = try {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        pkg
    }
}
