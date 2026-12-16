package com.wtv.canais.ui

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.wtv.canais.data.XtreamClient
import com.wtv.canais.model.QualityTier

data class AdaptivePlayerBundle(
    val player: ExoPlayer,
    val trackSelector: DefaultTrackSelector,
    val bandwidthMeter: DefaultBandwidthMeter
)

object PlayerHelper {
    @OptIn(UnstableApi::class)
    fun buildPlayer(context: Context): ExoPlayer = buildAdaptivePlayer(context).player

    @OptIn(UnstableApi::class)
    fun buildAdaptivePlayer(context: Context): AdaptivePlayerBundle {
        val bandwidthMeter = DefaultBandwidthMeter.Builder(context.applicationContext)
            .setResetOnNetworkTypeChange(true)
            .build()
        val trackSelector = DefaultTrackSelector(context.applicationContext)
        val httpFactory = OkHttpDataSource.Factory(XtreamClient.http)
            .setUserAgent("WTVCanais/2.4.15")
            .setTransferListener(bandwidthMeter)
        val dataSourceFactory = DefaultDataSource.Factory(context.applicationContext, httpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        val player = ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(bandwidthMeter)
            .build()
        return AdaptivePlayerBundle(player, trackSelector, bandwidthMeter)
    }

    @OptIn(UnstableApi::class)
    fun applyQualityConstraint(trackSelector: DefaultTrackSelector?, tier: QualityTier) {
        val selector = trackSelector ?: return
        val params = selector.buildUponParameters()
        if (tier == QualityTier.AUTO) {
            params.clearVideoSizeConstraints()
            params.setMaxVideoBitrate(Int.MAX_VALUE)
        } else {
            params.setMaxVideoSize(tier.maxWidth, tier.maxHeight)
            val maxBitrateBps = when (tier) {
                QualityTier.Q4K -> Int.MAX_VALUE
                QualityTier.FHD -> 12_000_000
                QualityTier.HD -> 5_500_000
                QualityTier.SD -> 2_200_000
                QualityTier.AUTO -> Int.MAX_VALUE
            }
            params.setMaxVideoBitrate(maxBitrateBps)
        }
        selector.setParameters(params)
    }

    fun playUrl(player: ExoPlayer, url: String) {
        val item = MediaItem.fromUri(url)
        player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = true
    }
}
