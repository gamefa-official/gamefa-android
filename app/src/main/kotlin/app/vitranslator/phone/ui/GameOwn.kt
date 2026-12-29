package app.vitranslator.phone.ui

/**
 * 0.6.59 (owner 2026-12-25: "with Red Dead Redemption chosen, the voice of the phone's messages and such mean nothing; each game its
 * own menu, opened when it is chosen; GTA VI's options must not come for God of War"): what each game has, in words, and whether
 * it is the one with switches of its own. The same words in Gamefa PC (ui/gamefa-games.js) and on the iPhone (GameOwn.swift).
 */
internal object GameOwn {
    /** GTA VI alone has more than its subtitles read by switches: its phone, its menus, its people of the street */
    fun switches(game: String) = game == "gta6"

    /** its subtitles never say who speaks */
    fun nameless(game: String) = game == "witcher3" || game == "eldenring"

    /** what becomes Persian */
    fun reads(game: String): String = when (game) {
        "gta6" -> "زیرنویس گفت‌وگوها، پیامک‌ها، هدف مأموریت و راهنمای بازی؛ منوها و اعلان‌ها اگر روشنشان کنید."
        "witcher3" -> "زیرنویس گفت‌وگوها، جواب‌هایی که گرالت انتخاب می‌کند، داستان مأموریت‌ها، دفترچه (شخصیت‌ها، هیولاها، کتاب‌ها)، نامه‌ها و یادداشت‌ها."
        "rdr2" -> "زیرنویس گفت‌وگوها و نوشتهٔ مأموریت پایین صفحه."
        "re9" -> "زیرنویس گفت‌وگوها، پرونده‌ها، تابلوها، یادداشت‌ها و توضیح وسیله‌ها."
        "other" -> "زیرنویس انگلیسی پایین تصویر، در هر بازی دیگری؛ با ترجمهٔ سادهٔ خود گوشی."
        else -> "زیرنویس گفت‌وگوها."
    }

    /** how its dub sounds */
    fun voice(game: String): String =
        if (game == "other") "ندارد؛ فقط زیرنویس نشان داده می‌شود."
        else if (nameless(game)) "یک صدای ثابت برای همه؛ زیرنویس این بازی نام گوینده ندارد."
        else "هر شخصیت با صدای خودش، وقتی نام گوینده کنار زیرنویس باشد؛ بدون نام، اگر از متن بازی معلوم باشد با صدای خودش، وگرنه با یک صدای ثابت."

    /** what has to be on in the game itself */
    fun setup(game: String): String = when (game) {
        "gta6" -> "زیرنویس انگلیسی و نام گوینده روشن باشند: Settings › Language › Speaker Names."
        "other" -> "زبان متن بازی English و زیرنویس (Subtitles) روشن باشد. اگر زیرنویس بازی پایین تصویر نیست، جای آن را در «ناحیه‌های خواندن» عوض کنید."
        "witcher3", "eldenring" -> "زیرنویس انگلیسی روشن باشد."
        "rdr2" -> "Settings › Display: «Subtitles» و «Subtitles Speaker Name» روشن باشند؛ بازی گزینه‌ای برای اندازهٔ زیرنویس ندارد، ولی اندازهٔ فارسی را در «ظاهر زیرنویس» عوض کنید."
        "kcd2" -> "Settings › Game Settings: گزینهٔ «Dialogue and cutscene subtitles» و «Speaker name» روشن باشند. «Speaker name» از اول خاموش است."
        "crimson" -> "زیرنویس انگلیسی روشن باشد؛ نام گوینده خودش می‌آید."
        "pbz" -> "زبان متن را English بگذارید (صدا و متن جدا تنظیم می‌شوند) و زیرنویس روشن باشد."
        else -> "زیرنویس انگلیسی و نام گوینده (Speaker Names) روشن باشند."
    }

    fun rows(game: String): List<Pair<String, String>> =
        listOf("فارسی می‌شود" to reads(game), "دوبله" to voice(game), "در تنظیمات خود بازی" to setup(game)).filter { game != "other" || it.first != "دوبله" }
}
