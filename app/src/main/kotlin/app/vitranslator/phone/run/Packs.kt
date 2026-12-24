package app.vitranslator.phone.run

import android.content.Context
import org.json.JSONObject

/**
 * 0.6.53 (owner 2026-12-24: "«منبع ترجمه» needs the games' menu too: the offline pack was only GTA's. A game that has one brings
 * its own, one that has none doesn't show it; and by default a pack added later comes to the phone by itself, the player may
 * choose otherwise"): which games have a whole offline pack (gtr's /packs, kept on the phone), and what the player chose.
 */
object Packs {
    /** [mb] to download, [room] on the phone while it is made */
    class Pack(val version: String, val lines: Int, val mb: Int, val room: Int)

    /** what the apps before 0.6.53 knew, until the server has said it once */
    private val FIRST = mapOf("gta6" to Pack("", 458698, 15, 100))

    fun parse(json: String): Map<String, Pack>? = try {
        val g = JSONObject(json).getJSONObject("games")
        g.keys().asSequence().filter { it.matches(Regex("[a-z0-9]{2,24}")) }.associateWith { k ->
            g.getJSONObject(k).let { Pack(it.optString("v"), it.optInt("n"), maxOf(1, it.optInt("mb")), maxOf(10, it.optInt("room"))) }
        }
    } catch (e: Exception) {
        null
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences("gamefa", 0)

    fun all(ctx: Context): Map<String, Pack> = sp(ctx).getString("packs", null)?.let { parse(it) } ?: FIRST

    fun of(ctx: Context, game: String): Pack? = all(ctx)[game]

    fun keep(ctx: Context, json: String): Boolean = (parse(json) != null).also { if (it) sp(ctx).edit().putString("packs", json).apply() }

    private fun key(game: String) = if (game == "gta6") "tr_offline" else "tr_offline_$game"

    /** the player's own choice for this game: true its offline pack, false online only, null none made */
    fun choice(ctx: Context, game: String): Boolean? = sp(ctx).let { if (it.contains(key(game))) it.getBoolean(key(game), false) else null }

    fun choose(ctx: Context, game: String, offline: Boolean) = sp(ctx).edit().putBoolean(key(game), offline).apply()

    /** a game's pack by itself, when there is one (the switch in «منبع ترجمه») */
    fun auto(ctx: Context) = sp(ctx).getBoolean("pack_auto", true)

    fun setAuto(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("pack_auto", on).apply()

    /** is a game's pack to be on this phone? */
    fun wanted(has: Boolean, choice: Boolean?, auto: Boolean): Boolean = has && (choice ?: auto)

    fun wanted(ctx: Context, game: String) = wanted(of(ctx, game) != null, choice(ctx, game), auto(ctx))

    /** may it come by itself now? Never over the SIM's own internet, never while the game is being translated, never into a full phone. */
    fun quietly(metered: Boolean, live: Boolean, freeMb: Int, roomMb: Int): Boolean = !metered && !live && freeMb > roomMb + 500
}
