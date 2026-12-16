package com.wtv.canais.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.wtv.canais.model.QualityTier
import java.util.Locale

data class NetworkStatusSnapshot(
    val transportLabel: String,
    val estimatedMbps: Double,
    val isMetered: Boolean,
    val isCellular: Boolean,
    val recommendedTier: QualityTier
) {
    fun formattedSummary(): String {
        val speedText = if (estimatedMbps >= 10.0) {
            String.format(Locale.getDefault(), "%.0f Mbps", estimatedMbps)
        } else {
            String.format(Locale.getDefault(), "%.1f Mbps", estimatedMbps)
        }
        return "$transportLabel · ~$speedText"
    }
}

class NetworkQualityMonitor(context: Context) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun evaluate(playerMeasuredBps: Long = -1L): NetworkStatusSnapshot {
        val activeNetwork = connectivityManager.activeNetwork
        val caps = if (activeNetwork != null) connectivityManager.getNetworkCapabilities(activeNetwork) else null

        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return NetworkStatusSnapshot(
                transportLabel = "Sem rede",
                estimatedMbps = 0.0,
                isMetered = true,
                isCellular = false,
                recommendedTier = QualityTier.SD
            )
        }

        val isEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

        val transportLabel = when {
            isEthernet -> "Cabo"
            isWifi -> "Wi-Fi"
            isCellular -> "Rede Móvel"
            else -> "Internet"
        }

        // System-reported downstream capacity in Mbps
        val linkDownMbps = caps.linkDownstreamBandwidthKbps
            .takeIf { it > 0 }
            ?.div(1000.0)
            ?: when {
                isEthernet -> 50.0
                isWifi -> 25.0
                isCellular -> 8.0
                else -> 10.0
            }

        // Prefer real measured ExoPlayer throughput once segments have downloaded
        val playerMbps = if (playerMeasuredBps > 0L) playerMeasuredBps / 1_000_000.0 else -1.0
        val effectiveMbps = if (playerMbps > 0.2) {
            // Blend real throughput heavily (75%) with link estimate (25%) for stability
            (playerMbps * 0.75) + (minOf(linkDownMbps, playerMbps * 2.0) * 0.25)
        } else {
            linkDownMbps
        }

        val recommended = recommendTierFor(
            mbps = effectiveMbps,
            isCellular = isCellular,
            isMetered = isMetered
        )

        return NetworkStatusSnapshot(
            transportLabel = transportLabel,
            estimatedMbps = effectiveMbps.coerceAtLeast(0.0),
            isMetered = isMetered,
            isCellular = isCellular,
            recommendedTier = recommended
        )
    }

    fun recommendTierFor(mbps: Double, isCellular: Boolean, isMetered: Boolean): QualityTier {
        return when {
            // Avoid jumping straight to 4K on metered cellular unless manually picked
            mbps >= QualityTier.Q4K.minBandwidthMbps && !(isCellular && isMetered) -> QualityTier.Q4K
            mbps >= QualityTier.FHD.minBandwidthMbps -> QualityTier.FHD
            mbps >= QualityTier.HD.minBandwidthMbps -> QualityTier.HD
            else -> QualityTier.SD
        }
    }

    fun stepDown(current: QualityTier): QualityTier? {
        return when (current) {
            QualityTier.Q4K -> QualityTier.FHD
            QualityTier.FHD -> QualityTier.HD
            QualityTier.HD -> QualityTier.SD
            QualityTier.SD, QualityTier.AUTO -> null
        }
    }

    fun stepUp(current: QualityTier): QualityTier? {
        return when (current) {
            QualityTier.SD -> QualityTier.HD
            QualityTier.HD -> QualityTier.FHD
            QualityTier.FHD -> QualityTier.Q4K
            QualityTier.Q4K, QualityTier.AUTO -> null
        }
    }
}
