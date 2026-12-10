package de.tagesplan.app

import java.util.Locale

data class Reminder(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val title: String,
    val text: String,
    val emoji: String,
    val color: Int,
    val note: String = ""
) {
    val timeLabel: String get() = String.format(Locale.GERMANY, "%02d:%02d", hour, minute)
    val minuteOfDay: Int get() = hour * 60 + minute
}

/** Standard-Tagesplan (ohne den fehlerhaften 15:00-Termin) in warmen Dackel- und Naturtönen. */
object Schedule {
    val HONEY = 0xFFD4963C.toInt()
    val SAGE = 0xFF6B8E6E.toInt()
    val CARAMEL = 0xFFB87447.toInt()
    val OLIVE = 0xFF838A54.toInt()
    val TERRACOTTA = 0xFFC56B4B.toInt()
    val BERRY = 0xFFB4656C.toInt()
    val CLAY = 0xFF9C7860.toInt()

    val palette: List<Pair<String, Int>> = listOf(
        "Karamell" to CARAMEL,
        "Salbei" to SAGE,
        "Honig" to HONEY,
        "Terrakotta" to TERRACOTTA,
        "Oliv" to OLIVE,
        "Altrosa" to BERRY,
        "Tonbraun" to CLAY
    )

    val emojiChoices: List<String> = listOf(
        "🐾", "🍳", "🦴", "🧩", "🍲", "❤️", "💧", "💊", "🛁", "🎾", "🛋️", "🐶"
    )

    val defaultItems: List<Reminder> = listOf(
        Reminder(1, 4, 30, "Frühstück", "Zeit fürs Frühstück", "🍳", HONEY),
        Reminder(2, 7, 30, "Spaziergang", "Zeit für den Morgenspaziergang", "🐾", SAGE, "Morgenrunde"),
        Reminder(3, 8, 30, "Snack + Box", "Snack + Box", "🦴", CARAMEL),
        Reminder(4, 11, 0, "Spielzeit", "Spielzeit / Intelligenzspiel / Lilo-Zeit", "🧩", OLIVE, "Intelligenzspiel · Lilo-Zeit"),
        Reminder(6, 17, 30, "Spaziergang", "Spaziergang (17:30 bis 18:00)", "🐾", SAGE, "17:30 bis 18:00"),
        Reminder(7, 19, 30, "Abendessen", "Zeit fürs Abendessen", "🍲", TERRACOTTA),
        Reminder(8, 19, 45, "Snack + Box", "Snack + Box", "🦴", CARAMEL),
        Reminder(9, 20, 0, "Zwangskuscheln", "Zeit fürs Zwangskuscheln", "❤️", BERRY)
    ).sortedBy { it.minuteOfDay }
}
