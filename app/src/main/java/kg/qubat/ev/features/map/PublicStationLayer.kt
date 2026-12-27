package kg.qubat.ev

import android.util.DisplayMetrics
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

private const val PUBLIC_STATION_SOURCE = "qubat-public-station-points"
internal const val PUBLIC_STATION_LAYER = "qubat-public-station-symbols"
internal const val PUBLIC_STATION_ID = "station-id"

internal fun updatePublicStationLayer(style: Style, stations: Collection<Station>, selectedId: String, sprites: MutableSet<String>) {
    val existingSource = style.getSourceAs<GeoJsonSource>(PUBLIC_STATION_SOURCE)
    if (stations.isEmpty() && existingSource == null) return

    // Coordinates and icons share the renderer's camera on every frame.
    val usedSprites = mutableSetOf<String>()
    val features = stations.map { station ->
        val sprite = "qubat-station-${markerStatusKey(station)}"
        usedSprites += sprite
        if (sprites.add(sprite)) {
            val icon = stationMarker(station, false)
            icon.density = DisplayMetrics.DENSITY_XXHIGH
            style.addImage(sprite, icon)
        }
        val selected = station.id == selectedId
        Feature.fromGeometry(Point.fromLngLat(station.point.lon, station.point.lat)).apply {
            addStringProperty(PUBLIC_STATION_ID, station.id)
            addStringProperty("sprite", sprite)
            addNumberProperty("size", if (selected) 0.84f else 1f)
            addNumberProperty("order", if (selected) 1 else 0)
        }
    }
    val collection = FeatureCollection.fromFeatures(features)
    if (existingSource != null) {
        existingSource.setGeoJson(collection)
        (sprites - usedSprites).forEach(style::removeImage)
        sprites.retainAll(usedSprites)
        return
    }
    style.addSource(GeoJsonSource(PUBLIC_STATION_SOURCE, collection))
    style.addLayer(SymbolLayer(PUBLIC_STATION_LAYER, PUBLIC_STATION_SOURCE).withProperties(
        iconImage(get("sprite")),
        iconSize(get("size")),
        symbolSortKey(get("order")),
        iconAllowOverlap(true),
        iconIgnorePlacement(true),
        iconRotationAlignment("viewport"),
        iconPitchAlignment("viewport"),
    ))
}
