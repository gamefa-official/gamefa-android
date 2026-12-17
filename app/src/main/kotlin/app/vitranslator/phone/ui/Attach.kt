package app.vitranslator.phone.ui

import android.app.Activity
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.Gtr
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/**
 * 0.6.18 (owner 2026-12-17: "players can send a picture or a video up to 10 MB too; kept 15 days, to look into the bug,
 * then deleted by itself"): what goes with «پیام به پشتیبانی». Picked with Android's own picker (no permission asked), a
 * copy kept in the cache until it is sent, then sent in pieces (gtr POST /attach): a piece lost on a weak connection is
 * sent again alone. A picture is made a JPEG of at most 2560 px first: smaller, readable everywhere (HEIC is not), and
 * without the place it was taken at. A video goes as it is, so it must be under 10 MB already.
 */
object Attach {
    const val ASK = 41
    const val MAX = 10 * 1024 * 1024
    const val FILES = 3
    private const val PIECE = 190 * 1024

    class Item(val file: File, val video: Boolean, val thumb: Bitmap?) {
        /** gtr's name for it once it is there whole, so a second try of the message does not send it again */
        @Volatile var id: String? = null
        val mb: String get() = "%.1f".format(java.util.Locale.US, maxOf(0.1, file.length() / 1048576.0))
    }

    val items = ArrayList<Item>()

    /** the support message being written (the phone may close the app's screen while the picker is open) */
    var draft = ""
    var note = ""
    var busy = false

    /** the panel on the screen now draws itself again */
    var changed: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())

    fun pick(act: Activity) {
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*")).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            @Suppress("DEPRECATION")
            act.startActivityForResult(i, ASK)
        } catch (e: Exception) {
            note = "برنامه‌ای برای انتخاب عکس روی این دستگاه پیدا نشد."
            changed?.invoke()
        }
    }

    fun picked(ctx: Context, resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) return
        val uris = data.clipData?.let { c -> (0 until c.itemCount).mapNotNull { c.getItemAt(it).uri } } ?: listOfNotNull(data.data)
        if (uris.isEmpty()) return
        busy = true
        note = "در حال آماده کردن…"
        changed?.invoke()
        val app = ctx.applicationContext
        val room = FILES - items.size
        Thread {
            var said = if (uris.size > room) "حداکثر ${fa(FILES)} عکس یا ویدیو با هر پیام." else ""
            val got = ArrayList<Item>()
            for (u in uris.take(room)) {
                try {
                    got.add(take(app, u))
                } catch (e: Refused) {
                    said = e.message ?: ""
                } catch (e: Throwable) {
                    // (a broken file, or a picture too large for a weak phone's memory)
                    android.util.Log.w("gfa-attach", "pick", e)
                    said = "این فایل باز نشد؛ یک عکس یا ویدیوی دیگر انتخاب کنید."
                }
            }
            main.post {
                items.addAll(got)
                busy = false
                note = said
                changed?.invoke()
            }
        }.start()
    }

    private fun fa(x: Any) = x.toString().map { if (it in '0'..'9') '۰' + (it - '0') else if (it == '.') '٫' else it }.joinToString("")

    class Refused(m: String) : Exception(m)

    private fun dir(ctx: Context) = File(ctx.cacheDir, "attach").apply { mkdirs() }

    internal fun take(ctx: Context, u: Uri): Item {
        val cr = ctx.contentResolver
        val mime = cr.getType(u) ?: ""
        val video = mime.startsWith("video/")
        if (!video && !mime.startsWith("image/")) throw Refused("فقط عکس یا ویدیو می‌شود فرستاد.")
        val f = File(dir(ctx), "a" + System.nanoTime())
        if (video) {
            val big = "این ویدیو بیشتر از ۱۰ مگابایت است. با ویرایش گالری کوتاهش کنید (چند ثانیه از همان لحظهٔ مشکل کافی است) یا کیفیت فیلم‌برداری را روی 720p بگذارید."
            if (sizeOf(cr, u) > MAX) throw Refused(big)
            (cr.openInputStream(u) ?: throw Refused("این ویدیو باز نشد.")).use { i ->
                f.outputStream().use { o ->
                    val b = ByteArray(65536)
                    var n = 0L
                    while (true) {
                        val r = i.read(b)
                        if (r < 0) break
                        n += r
                        if (n > MAX) {
                            f.delete()
                            throw Refused(big)
                        }
                        o.write(b, 0, r)
                    }
                }
            }
            val t = try {
                val r = android.media.MediaMetadataRetriever()
                try {
                    r.setDataSource(f.path)
                    r.getFrameAtTime(0)?.let { small(it, 320) }
                } finally {
                    r.release()
                }
            } catch (e: Exception) {
                null
            }
            return Item(f, true, t)
        }
        val bmp = picture(cr, u) ?: throw Refused("این عکس باز نشد؛ از آن اسکرین‌شات بگیرید و همان را بفرستید.")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return Item(f, false, small(bmp, 320))
    }

    private fun sizeOf(cr: ContentResolver, u: Uri): Long = try {
        cr.query(u, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L } ?: 0L
    } catch (e: Exception) {
        0L
    }

    private fun small(b: Bitmap, max: Int): Bitmap {
        val s = max / maxOf(b.width, b.height).toFloat()
        return if (s >= 1f) b else Bitmap.createScaledBitmap(b, maxOf(1, (b.width * s).toInt()), maxOf(1, (b.height * s).toInt()), true)
    }

    /** the picture upright, at most 2560 px */
    private fun picture(cr: ContentResolver, u: Uri): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var n = 1
        while (maxOf(o.outWidth, o.outHeight) / (n * 2) >= 2560) n *= 2
        val b = cr.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = n }) } ?: return null
        val s = small(b, 2560)
        val turn = try {
            cr.openInputStream(u)?.use {
                when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                    3 -> 180f
                    6 -> 90f
                    8 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (e: Exception) {
            0f
        }
        return if (turn == 0f) s else Bitmap.createBitmap(s, 0, 0, s.width, s.height, Matrix().apply { postRotate(turn) }, true)
    }

    fun remove(i: Item) {
        items.remove(i)
        i.file.delete()
        note = ""
        changed?.invoke()
    }

    /** the message went: nothing is kept on the phone */
    fun clear() {
        for (i in items) i.file.delete()
        items.clear()
        draft = ""
        note = ""
        changed?.invoke()
    }

    /** files left from a message that was never sent, on the app's start */
    fun tidy(ctx: Context) {
        File(ctx.cacheDir, "attach").listFiles()?.forEach { f -> if (items.none { it.file == f }) f.delete() }
    }

    /** Every file to gtr; null when all are there (their ids in [items]), else what to tell the player. Blocking. */
    fun sendAll(key: String, say: (String) -> Unit): String? {
        val all = ArrayList(items)
        for ((n, i) in all.withIndex()) {
            if (i.id != null) continue
            val what = (if (i.video) "ویدیو" else "عکس") + if (all.size > 1) " ${fa(n + 1)} از ${fa(all.size)}" else ""
            val err = try {
                send(i, key) { p -> say("در حال فرستادن $what: ${fa(p)}٪") }
            } catch (e: java.io.IOException) {
                "این $what دیگر روی گوشی پیدا نشد؛ آن را حذف و دوباره انتخاب کنید."
            }
            if (err != null) return err
        }
        return null
    }

    internal fun send(i: Item, key: String, pct: (Int) -> Unit): String? {
        val size = i.file.length()
        var id = ""
        var at = 0L
        var tries = 0
        val b = ByteArray(PIECE)
        RandomAccessFile(i.file, "r").use { f ->
            while (true) {
                pct((at * 100 / maxOf(1L, size)).toInt())
                f.seek(at)
                val n = f.read(b, 0, minOf(PIECE.toLong(), size - at).toInt())
                if (n <= 0) return "فایل کامل خوانده نشد؛ آن را حذف و دوباره انتخاب کنید."
                var code = 0
                var j: JSONObject? = null
                try {
                    val c = URL("${Gtr.url}/attach?key=$key&size=$size&at=$at" + if (id.isEmpty()) "" else "&id=$id").openConnection() as HttpURLConnection
                    try {
                        c.requestMethod = "POST"
                        c.doOutput = true
                        c.setFixedLengthStreamingMode(n)
                        c.connectTimeout = 15000
                        c.readTimeout = 30000
                        c.setRequestProperty("Content-Type", "application/octet-stream")
                        c.outputStream.use { it.write(b, 0, n) }
                        code = c.responseCode
                        val s = if (code < 400) c.inputStream else c.errorStream
                        j = s?.bufferedReader()?.use { JSONObject(it.readText()) }
                    } finally {
                        c.disconnect()
                    }
                } catch (e: Exception) {
                    // (no connection, or an answer that is not gtr's: tried again below)
                }
                if ((code == 200 || code == 409) && j != null) {
                    if (code == 200) tries = 0 else tries++
                    id = j.optString("id")
                    at = j.optLong("got")
                    if (j.optBoolean("done")) {
                        i.id = id
                        return null
                    }
                    if (tries > 6) return "فرستاده نشد؛ دوباره «ارسال» را بزنید."
                    continue
                }
                // (gtr's own refusal, in Persian: too big, not a picture, the day's limit; 404 = start again)
                if (code in listOf(403, 413, 415, 429, 507) && j?.optString("error").orEmpty().any { it in 'آ'..'ی' }) return j!!.optString("error")
                if (code == 404 && id.isNotEmpty()) {
                    id = ""
                    at = 0
                }
                if (++tries > 6) return "عکس یا ویدیو فرستاده نشد؛ اینترنت را بررسی کنید و دوباره «ارسال» را بزنید. پیام و فایل همین‌جا می‌مانند."
                Gtr.failed()
                Thread.sleep(1000L * tries)
            }
        }
    }

    /** «افزودن عکس یا ویدیو», what was picked (each with its ✕) and the limits in a line */
    fun view(act: Activity, k: Kit): View {
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        fun draw() {
            col.removeAllViews()
            col.addView(TextView(act).apply {
                text = if (busy) "در حال آماده کردن…" else "📎 افزودن عکس یا ویدیو"
                textSize = 14f
                setTextColor(k.text)
                gravity = Gravity.CENTER
                background = k.round(k.panel, 14, k.line, 1)
                setPadding(k.dp(16), k.dp(10), k.dp(16), k.dp(10))
                alpha = if (items.size >= FILES || busy) 0.5f else 1f
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
                setOnClickListener { if (!busy && items.size < FILES) pick(act) }
            })
            if (items.isNotEmpty()) {
                val row = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    setPadding(0, k.dp(8), 0, 0)
                }
                for (i in items.toList()) {
                    row.addView(LinearLayout(act).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        background = k.round(k.panel, 12, k.line, 1)
                        setPadding(k.dp(6), k.dp(6), k.dp(6), k.dp(4))
                        addView(ImageView(act).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            if (i.thumb != null) setImageBitmap(i.thumb) else setBackgroundColor(android.graphics.Color.BLACK)
                            contentDescription = if (i.video) "ویدیو" else "عکس"
                        }, LinearLayout.LayoutParams(-1, k.dp(64)))
                        addView(k.muted((if (i.video) "ویدیو · " else "عکس · ") + fa(i.mb) + " مگ", small = true).apply { gravity = Gravity.CENTER })
                        addView(k.text("✕ حذف", k.base - 1f, k.text).apply {
                            gravity = Gravity.CENTER
                            setPadding(k.dp(8), k.dp(6), k.dp(8), k.dp(6))
                            setOnClickListener { if (!busy) remove(i) }
                        })
                    }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = k.dp(4); marginEnd = k.dp(4) })
                }
                col.addView(row)
            }
            if (note.isNotEmpty()) col.addView(k.text(note, k.base - 1f, k.text, k.bold).apply { gravity = Gravity.CENTER; setPadding(0, k.dp(6), 0, 0) })
            col.addView(k.muted("اختیاری: تا ${fa(FILES)} عکس یا ویدیو، هر کدام حداکثر ۱۰ مگابایت. فقط برای بررسی مشکل دیده می‌شوند و بعد از ۱۵ روز خودکار پاک می‌شوند.", small = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, k.dp(6), 0, 0)
            })
        }
        changed = { draw() }
        draw()
        return col
    }
}
