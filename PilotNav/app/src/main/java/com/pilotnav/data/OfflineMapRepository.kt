package com.pilotnav.data

import android.content.Context
import com.pilotnav.model.GeoPoint
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

data class OfflineDownloadProgress(
    val message: String,
    val completedTiles: Long = 0,
    val totalResources: Long = 0,
    val completedBytes: Long = 0,
    val isComplete: Boolean = false,
    val failed: Boolean = false
)

class OfflineMapRepository(context: Context) {
    private val appContext = context.applicationContext
    private val manager = OfflineManager.getInstance(appContext)

    fun downloadAround(point: GeoPoint, onProgress: (OfflineDownloadProgress) -> Unit) {
        // OpenFreeMap allows user-started offline downloads up to 3,000 tiles / 50 MB.
        // PilotNav deliberately uses a smaller 900-tile ceiling and a small area.
        manager.setOfflineMapboxTileCountLimit(900L)

        val radiusDegrees = 0.012
        val bounds = LatLngBounds.Builder()
            .include(LatLng(point.latitude - radiusDegrees, point.longitude - radiusDegrees))
            .include(LatLng(point.latitude + radiusDegrees, point.longitude + radiusDegrees))
            .build()
        val definition = OfflineTilePyramidRegionDefinition(
            "https://tiles.openfreemap.org/styles/liberty",
            bounds,
            10.0,
            16.0,
            1.0f
        )
        val metadata = ("PilotNav-" + System.currentTimeMillis()).toByteArray()

        onProgress(OfflineDownloadProgress("Harita bölgesi hazırlanıyor..."))
        manager.createOfflineRegion(definition, metadata, object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                    override fun onStatusChanged(status: OfflineRegionStatus) {
                        if (status.completedResourceSize > 50L * 1024L * 1024L) {
                            offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                            offlineRegion.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                                override fun onDelete() {
                                    onProgress(OfflineDownloadProgress(
                                        "Bölge 50 MB sınırını aştı; indirme iptal edildi.",
                                        completedTiles = status.completedTileCount,
                                        completedBytes = status.completedResourceSize,
                                        failed = true
                                    ))
                                }
                                override fun onError(error: String) {
                                    onProgress(OfflineDownloadProgress(
                                        "İndirme sınırı aşıldı. Temizleme hatası: " + error,
                                        failed = true
                                    ))
                                }
                            })
                            return
                        }

                        val percent = if (status.requiredResourceCount > 0) {
                            (status.completedResourceCount * 100L / status.requiredResourceCount).coerceIn(0, 100)
                        } else 0L
                        if (status.isComplete) {
                            offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                            onProgress(OfflineDownloadProgress(
                                "Harita çevrimdışı kullanıma hazır.",
                                status.completedTileCount,
                                status.requiredResourceCount,
                                status.completedResourceSize,
                                isComplete = true
                            ))
                        } else {
                            onProgress(OfflineDownloadProgress(
                                "Harita indiriliyor: " + percent + "%",
                                status.completedTileCount,
                                status.requiredResourceCount,
                                status.completedResourceSize
                            ))
                        }
                    }

                    override fun onError(error: OfflineRegionError) {
                        onProgress(OfflineDownloadProgress("Harita indirme hatası: " + error.message, failed = true))
                    }

                    override fun mapboxTileCountLimitExceeded(limit: Long) {
                        offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        onProgress(OfflineDownloadProgress(
                            "Harita indirme güvenlik sınırına ulaştı (" + limit + " tile).",
                            failed = true
                        ))
                    }
                })
                offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
            }

            override fun onError(error: String) {
                onProgress(OfflineDownloadProgress("Çevrimdışı harita başlatılamadı: " + error, failed = true))
            }
        })
    }
}
