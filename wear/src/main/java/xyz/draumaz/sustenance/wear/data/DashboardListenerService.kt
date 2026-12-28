package xyz.draumaz.sustenance.wear.data

import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService
import androidx.wear.tiles.TileService
import xyz.draumaz.sustenance.wear.tile.MacroTileService
import xyz.draumaz.sustenance.wear.tile.FastingTileService

/**
 * Woken by Play services when the phone publishes a new snapshot, even with the app closed,
 * so the tile re-renders straight away instead of waiting for its freshness interval.
 */
class DashboardListenerService : WearableListenerService() {
    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val updater = TileService.getUpdater(this)
        val paths = dataEvents.map { it.dataItem.uri.path }
        if (DashboardStore.PATH_DASHBOARD in paths) updater.requestUpdate(MacroTileService::class.java)
        if (DashboardStore.PATH_FASTING in paths) updater.requestUpdate(FastingTileService::class.java)
    }
}
