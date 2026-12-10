package com.example.imageedit.local

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs

/**
 * On-device capability check: RAM class + free storage decide how large a
 * bitmap local editing may touch. Prevents OOM on low-end phones instead of
 * crashing — local edits degrade resolution gracefully.
 */
data class DeviceCapability(
    val totalRamMb: Long,
    val isLowRamDevice: Boolean,
    val freeStorageMb: Long,
    /** Largest bitmap dimension (px) local ops should process. */
    val maxLocalDimension: Int
) {
    fun summary(bn: Boolean): String =
        if (bn)
            "ডিভাইস: RAM ${totalRamMb}MB${if (isLowRamDevice) " (Low RAM)" else ""} · ফ্রি স্টোরেজ ${freeStorageMb}MB · Local এডিট সর্বোচ্চ ${maxLocalDimension}px"
        else
            "Device: RAM ${totalRamMb}MB${if (isLowRamDevice) " (Low RAM)" else ""} · Free storage ${freeStorageMb}MB · Local edits capped at ${maxLocalDimension}px"

    companion object {
        fun detect(context: Context): DeviceCapability {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            var totalMb = 0L
            var lowRam = true
            if (am != null) {
                runCatching { am.getMemoryInfo(memInfo) }
                totalMb = memInfo.totalMem / (1024L * 1024L)
                lowRam = runCatching { am.isLowRamDevice }.getOrDefault(true)
            }
            val freeMb = try {
                val stat = StatFs(context.filesDir.path)
                stat.availableBlocksLong * stat.blockSizeLong / (1024L * 1024L)
            } catch (_: Exception) {
                0L
            }
            // Conservative caps: pixel loops (blur/sharpen/enhance) need headroom.
            val maxDim = when {
                totalMb in 1 until 2048 -> 768
                totalMb in 2048 until 3072 -> 1024
                totalMb in 3072 until 5120 -> 1536
                totalMb >= 5120 -> 2048
                lowRam -> 768
                else -> 1024
            }
            return DeviceCapability(totalMb, lowRam, freeMb, maxDim)
        }
    }
}
