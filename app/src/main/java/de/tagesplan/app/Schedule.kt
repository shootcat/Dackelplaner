package de.tagesplan.app

import java.util.Locale

data class ActivityIconOption(
    val key: String,
    val label: String,
    val emojiFallback: String,
    val drawableRes: Int
)

data class Reminder(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val title: String,
    val text: String,
    val emoji: String,
    val color: Int,
    val note: String = "",
    val iconKey: String = ""
) {
    val timeLabel: String get() = String.format(Locale.GERMANY, "%02d:%02d", hour, minute)
    val minuteOfDay: Int get() = hour * 60 + minute
    val resolvedIconKey: String get() = iconKey.ifEmpty { Schedule.inferIconKey(emoji, title) }
}

/** Standard-Tagesplan (ohne 15:00) mit eigenen Duotone-Vektor-Icons und warmen Naturtönen. */
object Schedule {
    val HONEY = 0xFFD4963C.toInt()
    val SAGE = 0xFF6B8E6E.toInt()
    val CARAMEL = 0xFFB87447.toInt()
    val OLIVE = 0xFF838A54.toInt()
    val TERRACOTTA = 0xFFC56B4B.toInt()
    val BERRY = 0xFFC9474A.toInt()
    val CLAY = 0xFF9C7860.toInt()

    val palette: List<Pair<String, Int>> = listOf(
        "Karamell" to CARAMEL,
        "Salbei" to SAGE,
        "Honig" to HONEY,
        "Terrakotta" to TERRACOTTA,
        "Oliv" to OLIVE,
        "Geschirr-Rot" to BERRY,
        "Tonbraun" to CLAY
    )

    val iconChoices: List<ActivityIconOption> = listOf(
        ActivityIconOption("breakfast", "Frühstück", "🍳", R.drawable.ic_act_breakfast),
        ActivityIconOption("walk", "Spaziergang", "🐾", R.drawable.ic_act_walk),
        ActivityIconOption("snack", "Snack + Box", "🦴", R.drawable.ic_act_snack),
        ActivityIconOption("play", "Spielzeit", "🧩", R.drawable.ic_act_play),
        ActivityIconOption("dinner", "Abendessen", "🍲", R.drawable.ic_act_dinner),
        ActivityIconOption("cuddle", "Kuscheln", "❤️", R.drawable.ic_act_cuddle),
        ActivityIconOption("treat", "Leckerli", "🦴", R.drawable.ic_act_treat),
        ActivityIconOption("water", "Wasser", "🥣", R.drawable.ic_act_water),
        ActivityIconOption("meds", "Medikament", "💊", R.drawable.ic_act_meds),
        ActivityIconOption("bath", "Pflege", "🛁", R.drawable.ic_act_bath),
        ActivityIconOption("couch", "Ruhezeit", "🛋️", R.drawable.ic_act_couch),
        ActivityIconOption("dog", "Hund", "🐶", R.drawable.ic_act_dog)
    )

    fun iconResFor(key: String): Int = when (key) {
        "breakfast" -> R.drawable.ic_act_breakfast
        "walk" -> R.drawable.ic_act_walk
        "snack" -> R.drawable.ic_act_snack
        "play" -> R.drawable.ic_act_play
        "dinner" -> R.drawable.ic_act_dinner
        "cuddle" -> R.drawable.ic_act_cuddle
        "pee" -> R.drawable.ic_act_pee
        "poop" -> R.drawable.ic_act_poop
        "treat" -> R.drawable.ic_act_treat
        "water" -> R.drawable.ic_act_water
        "meds" -> R.drawable.ic_act_meds
        "bath" -> R.drawable.ic_act_bath
        "couch" -> R.drawable.ic_act_couch
        "dog" -> R.drawable.ic_act_dog
        else -> R.drawable.ic_act_dog
    }

    fun emojiFor(key: String): String =
        iconChoices.firstOrNull { it.key == key }?.emojiFallback ?: "🐾"

    fun inferIconKey(emoji: String, title: String): String {
        val t = title.lowercase(Locale.GERMANY)
        return when {
            emoji == "🍳" || t.contains("frühstück") -> "breakfast"
            emoji == "🐾" || t.contains("spazier") || t.contains("gassi") -> "walk"
            t.contains("box") || t.contains("snack") -> "snack"
            emoji == "🧩" || emoji == "🎾" || t.contains("spiel") -> "play"
            emoji == "🍲" || t.contains("abend") -> "dinner"
            emoji == "❤️" || t.contains("kuschel") -> "cuddle"
            emoji == "🦴" -> "treat"
            emoji == "💧" || emoji == "🥣" || t.contains("wasser") -> "water"
            emoji == "💊" || t.contains("medi") -> "meds"
            emoji == "🛁" || t.contains("bad") || t.contains("pflege") -> "bath"
            emoji == "🛋️" || t.contains("ruhe") -> "couch"
            else -> "dog"
        }
    }

    val defaultItems: List<Reminder> = listOf(
        Reminder(1, 4, 30, "Frühstück", "Zeit fürs Frühstück", "🍳", HONEY, "", "breakfast"),
        Reminder(2, 7, 30, "Spaziergang", "Zeit für den Morgenspaziergang", "🐾", SAGE, "Morgenrunde", "walk"),
        Reminder(3, 8, 30, "Snack + Box", "Snack + Box", "🦴", CARAMEL, "", "snack"),
        Reminder(4, 11, 0, "Spielzeit", "Spielzeit / Intelligenzspiel / Lilo-Zeit", "🧩", OLIVE, "Intelligenzspiel · Lilo-Zeit", "play"),
        Reminder(6, 17, 30, "Spaziergang", "Spaziergang (17:30 bis 18:00)", "🐾", SAGE, "17:30 bis 18:00", "walk"),
        Reminder(7, 19, 30, "Abendessen", "Zeit fürs Abendessen", "🍲", TERRACOTTA, "", "dinner"),
        Reminder(8, 19, 45, "Snack + Box", "Snack + Box", "🦴", CARAMEL, "", "snack"),
        Reminder(9, 20, 0, "Zwangskuscheln", "Zeit fürs Zwangskuscheln", "❤️", BERRY, "", "cuddle")
    ).sortedBy { it.minuteOfDay }
}
