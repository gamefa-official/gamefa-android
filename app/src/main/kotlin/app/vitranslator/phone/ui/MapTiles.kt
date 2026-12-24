package app.vitranslator.phone.ui

/** Which kept map tiles are from before their repair on the server (view.tv of the map's data.json, seconds) */
object MapTiles {
    private val TV = Regex("\"tv\":\\s*(\\d{9,11})\\b")

    fun at(data: ByteArray): Long = TV.find(String(data, 0, minOf(data.size, 4000), Charsets.UTF_8))?.groupValues?.get(1)?.toLongOrNull()?.times(1000) ?: 0

    fun stale(kept: Long, repaired: Long) = kept in 1 until repaired
}
