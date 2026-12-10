package de.tagesplan.app

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var content: LinearLayout
    private lateinit var navBar: LinearLayout
    private lateinit var fabAdd: TextView

    private var currentTab = 0 // 0 = Heute, 1 = Hund & Timer, 2 = Verlauf
    private var lastProgress = 0f
    private var animateId = -1

    private var tailAnimator: ValueAnimator? = null
    private var timerTimeText: TextView? = null
    private var timerSubText: TextView? = null
    private var timerRingView: ProgressRing? = null

    private val handler = Handler(Looper.getMainLooper())

    private val minuteTicker = object : Runnable {
        override fun run() {
            if (currentTab == 0) render()
            handler.postDelayed(this, 60_000L)
        }
    }

    private val timerTicker = object : Runnable {
        override fun run() {
            if (currentTab == 1 && Prefs.timerRunning(this@MainActivity)) {
                updateTimerVisuals()
                handler.postDelayed(this, 500L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.ensureInitialized(this)
        Notifier.createChannel(this)
        if (!Notifier.hasPermission(this) && Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(col(R.color.bg))
        }

        val bodyFrame = FrameLayout(this)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(96))
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(col(R.color.bg))
            addView(content)
        }
        bodyFrame.addView(scroll, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))

        // Schwebender "+ Termin"-Button für Tab 1
        fabAdd = tv("+ Termin", 14.5f, Color.WHITE, true).apply {
            setPadding(dp(20), dp(13), dp(20), dp(13))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(col(R.color.header_start), col(R.color.header_end))
            ).apply { cornerRadius = dpf(26f) }
            foreground = ripple(Color.WHITE, dpf(26f))
            elevation = dpf(6f)
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                showEditReminderDialog(null)
            }
        }
        bodyFrame.addView(fabAdd, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            marginEnd = dp(18)
            bottomMargin = dp(16)
        })

        root.addView(bodyFrame, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        // Trennlinie & warme Beige-Navigationsleiste
        val divider = View(this).apply { setBackgroundColor(col(R.color.outline)) }
        root.addView(divider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)))

        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(col(R.color.nav_bg))
            setPadding(dp(12), dp(8), dp(12), dp(10))
        }
        root.addView(navBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        AlarmScheduler.scheduleAll(this)
        render()
        handler.removeCallbacks(minuteTicker)
        handler.postDelayed(minuteTicker, 60_000L)
        restartTimerTickerIfNeeded()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(minuteTicker)
        handler.removeCallbacks(timerTicker)
        tailAnimator?.cancel()
        tailAnimator = null
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    // ---------- Design-Helfer ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float) = v * resources.displayMetrics.density
    private fun col(id: Int) = getColor(id)
    private fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)

    private fun tv(
        text: String,
        size: Float,
        color: Int,
        bold: Boolean = false,
        serif: Boolean = false
    ) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        typeface = when {
            serif && bold -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            serif -> Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            bold -> Typeface.create("sans-serif-medium", Typeface.BOLD)
            else -> Typeface.create("sans-serif", Typeface.NORMAL)
        }
    }

    private fun lp(bottom: Int = 0) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(bottom) }

    private fun ripple(color: Int, radius: Float): RippleDrawable {
        val mask = GradientDrawable().apply { cornerRadius = radius; setColor(Color.WHITE) }
        return RippleDrawable(ColorStateList.valueOf(alpha(color, 0x30)), null, mask)
    }

    private fun cardBox(bgColor: Int = col(R.color.card), strokeColor: Int = col(R.color.outline), radiusDp: Float = 22f): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dpf(radiusDp)
            setColor(bgColor)
            setStroke(dp(1), strokeColor)
        }
    }

    private fun sectionTitle(label: String): TextView =
        tv(label.uppercase(Locale.GERMANY), 11.5f, col(R.color.subtext), bold = true).apply {
            letterSpacing = 0.14f
            setPadding(dp(6), dp(14), dp(6), dp(8))
        }

    // ---------- Navigation ----------
    private fun renderNavBar() {
        navBar.removeAllViews()
        val tabs = listOf(
            Triple(0, "🐾", "Heute"),
            Triple(1, "⏱️", "Hund & Timer"),
            Triple(2, "📊", "Verlauf")
        )
        tabs.forEach { (idx, emoji, label) ->
            val selected = currentTab == idx
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = GradientDrawable().apply {
                    cornerRadius = dpf(20f)
                    setColor(if (selected) col(R.color.accent_soft) else Color.TRANSPARENT)
                }
                foreground = ripple(col(R.color.accent), dpf(20f))
                setOnClickListener {
                    if (currentTab != idx) {
                        it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        currentTab = idx
                        render()
                    }
                }
            }
            item.addView(tv(emoji, 15f, col(R.color.text)))
            item.addView(tv(label, 13f, if (selected) col(R.color.text) else col(R.color.subtext), bold = selected).apply {
                setPadding(dp(5), 0, 0, 0)
            })
            navBar.addView(item, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            })
        }
    }

    // ---------- Haupt-Render ----------
    private fun render() {
        tailAnimator?.cancel()
        tailAnimator = null
        timerTimeText = null
        timerSubText = null
        timerRingView = null

        renderNavBar()
        fabAdd.visibility = if (currentTab == 0) View.VISIBLE else View.GONE
        content.setPadding(dp(16), dp(12), dp(16), if (currentTab == 0) dp(94) else dp(28))
        content.removeAllViews()

        when (currentTab) {
            0 -> renderTodayTab()
            1 -> renderDogAndTimerTab()
            2 -> renderHistoryAndSettingsTab()
        }
        animateId = -1
        restartTimerTickerIfNeeded()
    }

    // =========================================================================
    // TAB 1: HEUTE (Tagesplan + Dackel-Header + Schnell-Tracker)
    // =========================================================================
    private fun renderTodayTab() {
        val reminders = Prefs.getReminders(this)
        val validIds = reminders.map { it.id }.toSet()
        val doneMap = Prefs.doneTodayMap(this).filterKeys { it in validIds }
        val doneIds = doneMap.keys
        val now = LocalTime.now()
        val nowMin = now.hour * 60 + now.minute
        val next = reminders.firstOrNull { it.id !in doneIds && it.minuteOfDay >= nowMin - 15 }

        content.addView(heroHeader(doneIds.size, reminders.size), lp(12))
        next?.let { content.addView(nextSpotlightCard(it, nowMin), lp(12)) }
        content.addView(quickTrackerRow(), lp(10))
        warnings()?.let { content.addView(it, lp(10)) }

        if (reminders.isEmpty()) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(20), dp(28), dp(20), dp(28))
                background = cardBox()
            }
            empty.addView(tv("🐾 Noch keine Termine geplant", 16f, col(R.color.text), true))
            empty.addView(tv("Tippe unten rechts auf + Termin, um deinen Dackel-Alltag anzulegen.", 13.5f, col(R.color.subtext)).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            })
            content.addView(empty, lp(12))
        } else {
            var lastSection = ""
            reminders.forEach { r ->
                val sec = when {
                    r.hour < 12 -> "Vormittag"
                    r.hour < 17 -> "Nachmittag"
                    else -> "Abend"
                }
                if (sec != lastSection) {
                    content.addView(sectionTitle(sec))
                    lastSection = sec
                }
                content.addView(
                    reminderCard(
                        r = r,
                        done = r.id in doneIds,
                        doneTime = doneMap[r.id]?.takeIf { it.isNotEmpty() },
                        isNext = r == next,
                        past = r.minuteOfDay < nowMin
                    ),
                    lp(10)
                )
            }
        }

        content.addView(
            tv(
                "Kreis antippen = direkt abhaken · Karte antippen = schlummern & bearbeiten\nHaken und Schnell-Tracker starten um Mitternacht frisch",
                12f, col(R.color.subtext)
            ).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(14), dp(8), dp(8))
            }
        )
    }

    private fun heroHeader(done: Int, total: Int): View {
        val dog = Prefs.getDogProfile(this)
        val allDone = total > 0 && done == total

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(18), dp(16))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(col(R.color.header_start), col(R.color.header_mid), col(R.color.header_end))
            ).apply { cornerRadius = dpf(28f) }
            elevation = dpf(4f)
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val hour = LocalTime.now().hour
        val greeting = when {
            hour < 11 -> "Guten Morgen ☀️"
            hour < 18 -> "Schönen Tag 🌤️"
            else -> "Gemütlichen Abend 🌙"
        }
        val date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN))
        val cream = 0xFFFFFBF4.toInt()
        val softCream = 0xE2FFF5E4.toInt()

        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(tv(greeting, 13f, softCream, bold = true))
        textCol.addView(tv(getString(R.string.app_name), 27f, cream, bold = true, serif = true).apply {
            setPadding(0, dp(2), 0, dp(2))
        })
        val subtitle = if (dog.name != "Unser Dackel" && dog.name.isNotBlank()) {
            "🐾 ${dog.name} · $date"
        } else {
            date
        }
        textCol.addView(tv(subtitle, 13f, softCream))

        val pct = if (total == 0) 0 else (100 * done / total)
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val statusPill = tv(
            if (allDone) "Alles geschafft 🎉" else "$done von $total · $pct%",
            12.5f, cream, bold = true
        ).apply {
            setPadding(dp(11), dp(5), dp(11), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(0x33FFF8EE)
            }
        }
        statusRow.addView(statusPill)

        val shareBtn = tv("📤 Teilen", 12f, cream, bold = true).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(0x26FFF8EE)
            }
            foreground = ripple(Color.WHITE, dpf(14f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                shareFamilyUpdate()
            }
        }
        statusRow.addView(shareBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        textCol.addView(statusRow)

        topRow.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val dackel = DackelIllustrationView(this).apply {
            celebrate = allDone
            contentDescription = "Dackel Illustration"
        }
        topRow.addView(dackel, LinearLayout.LayoutParams(dp(98), dp(90)))

        tailAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (allDone) 1200L else 2200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { dackel.tailPhase = it.animatedValue as Float }
            start()
        }

        box.addView(topRow)

        // Dackel-Fortschrittspfad unten im Header
        val track = DackelProgressTrackView(this)
        val target = if (total == 0) 0f else done.toFloat() / total
        track.progress = lastProgress
        if (target != lastProgress) {
            ValueAnimator.ofFloat(lastProgress, target).apply {
                duration = 550
                interpolator = DecelerateInterpolator()
                addUpdateListener { track.progress = it.animatedValue as Float }
                start()
            }
        }
        lastProgress = target
        box.addView(track, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(22)
        ).apply { topMargin = dp(10) })

        return box
    }

    private fun nextSpotlightCard(next: Reminder, nowMin: Int): View {
        val diff = next.minuteOfDay - nowMin
        val countdown = when {
            diff <= 0 -> "Jetzt fällig"
            diff < 60 -> "in $diff Min."
            else -> {
                val h = diff / 60
                val m = diff % 60
                if (m == 0) "in $h Std." else "in $h Std. $m Min."
            }
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(12), dp(12))
            background = cardBox(col(R.color.accent_soft), alpha(next.color, 0x66), 20f)
        }

        card.addView(tv(next.emoji, 21f, col(R.color.text)).apply {
            setPadding(0, 0, dp(10), 0)
        })

        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mid.addView(tv("ALS NÄCHSTES · $countdown", 11f, col(R.color.accent), bold = true).apply {
            letterSpacing = 0.08f
        })
        mid.addView(tv("${next.timeLabel} · ${next.title}", 15.5f, col(R.color.text), bold = true))
        card.addView(mid, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val snoozeChip = tv("+15m", 12.5f, col(R.color.text), bold = true).apply {
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = cardBox(col(R.color.card), col(R.color.outline), 14f)
            foreground = ripple(col(R.color.accent), dpf(14f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                snoozeReminder(next, 15)
            }
        }
        card.addView(snoozeChip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) })

        val doneChip = tv("✓", 14f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(next.color)
            }
            foreground = ripple(Color.WHITE, dpf(14f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                Prefs.setDone(this@MainActivity, next.id, true)
                AlarmScheduler.cancelSnoozeById(this@MainActivity, next.id)
                getSystemService(NotificationManager::class.java).cancel(next.id)
                animateId = next.id
                render()
            }
        }
        card.addView(doneChip)

        return card
    }

    private fun quickTrackerRow(): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(7))
        }
        headerRow.addView(tv("DACKEL-SCHNELLLEISTE", 11.5f, col(R.color.subtext), true).apply {
            letterSpacing = 0.14f
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(tv("Tippen +1 · Halten -1", 11f, col(R.color.subtext)))
        wrap.addView(headerRow)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val items = listOf(
            Triple("pee", "💧", "Pipi"),
            Triple("poop", "💩", "Häufchen"),
            Triple("treat", "🦴", "Leckerli"),
            Triple("water", "🥣", "Wasser")
        )

        items.forEachIndexed { index, (key, emoji, label) ->
            val state = Prefs.getTracker(this, key)
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(6), dp(10), dp(6), dp(10))
                background = cardBox(col(R.color.card), col(R.color.outline), 18f)
                foreground = ripple(col(R.color.accent), dpf(18f))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    Prefs.incrementTracker(this@MainActivity, key, label, emoji)
                    render()
                }
                setOnLongClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    if (state.count > 0) {
                        Prefs.decrementTracker(this@MainActivity, key)
                        Toast.makeText(this@MainActivity, "$label um 1 reduziert", Toast.LENGTH_SHORT).show()
                        render()
                    }
                    true
                }
            }
            tile.addView(tv(emoji, 19f, col(R.color.text)))
            tile.addView(tv(label, 11.5f, col(R.color.text), bold = true).apply {
                setPadding(0, dp(3), 0, dp(1))
            })
            val sub = if (state.count > 0) {
                if (state.lastTime.isNotEmpty()) "${state.count}× · ${state.lastTime}" else "${state.count}×"
            } else {
                "0×"
            }
            tile.addView(tv(sub, 10.5f, if (state.count > 0) col(R.color.accent) else col(R.color.subtext), bold = state.count > 0))

            row.addView(tile, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (index > 0) marginStart = dp(7)
            })
        }
        wrap.addView(row)
        return wrap
    }

    private fun reminderCard(
        r: Reminder,
        done: Boolean,
        doneTime: String?,
        isNext: Boolean,
        past: Boolean
    ): View {
        val enabled = Prefs.isEnabled(this, r.id)
        val radius = dpf(22f)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(13), dp(12), dp(13))
            background = GradientDrawable().apply {
                cornerRadius = radius
                setColor(if (done) col(R.color.card_done) else col(R.color.card))
                setStroke(if (isNext) dp(2) else dp(1), if (isNext) r.color else col(R.color.outline))
            }
            foreground = ripple(r.color, radius)
            elevation = if (done) 0f else dpf(1.5f)
            isClickable = true
            isFocusable = true
        }

        val icon = TextView(this).apply {
            text = r.emoji
            textSize = 21f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(alpha(r.color, 0x26))
            }
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(48), dp(48)))

        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), 0, dp(6), 0)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(tv(r.timeLabel, 13.5f, r.color, bold = true))

        val badge: TextView? = when {
            done && doneTime != null -> tv("✓ $doneTime", 10.5f, col(R.color.sage), bold = true).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dpf(10f)
                    setColor(alpha(col(R.color.sage), 0x24))
                }
            }
            done -> tv("erledigt", 10.5f, col(R.color.subtext)).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dpf(10f)
                    setColor(col(R.color.chip))
                }
            }
            isNext -> tv("ALS NÄCHSTES", 9.5f, Color.WHITE, bold = true).apply {
                background = GradientDrawable().apply { cornerRadius = dpf(10f); setColor(r.color) }
            }
            past -> tv("offen", 10.5f, col(R.color.subtext)).apply {
                background = GradientDrawable().apply { cornerRadius = dpf(10f); setColor(col(R.color.chip)) }
            }
            else -> null
        }
        badge?.let {
            it.setPadding(dp(8), dp(2), dp(8), dp(2))
            top.addView(it, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(7) })
        }
        middle.addView(top)

        val title = tv(r.title, 16.5f, col(R.color.text), bold = true)
        if (done) title.paintFlags = title.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        middle.addView(title)
        if (r.note.isNotEmpty()) {
            middle.addView(tv(r.note, 12.5f, col(R.color.subtext)))
        }
        row.addView(middle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val bell = TextView(this).apply {
            text = if (enabled) "🔔" else "🔕"
            textSize = 17f
            alpha = if (enabled) 0.9f else 0.35f
            gravity = Gravity.CENTER
            contentDescription = if (enabled) "Erinnerung ausschalten" else "Erinnerung einschalten"
            background = ripple(col(R.color.subtext), dpf(20f))
            setOnClickListener {
                toggleReminderEnabled(r)
            }
        }
        row.addView(bell, LinearLayout.LayoutParams(dp(38), dp(40)))

        val checkContainer = FrameLayout(this).apply {
            background = ripple(r.color, dpf(22f))
            isClickable = true
            isFocusable = true
        }
        val check = CheckView(this).apply {
            checked = done
            color = r.color
            outlineColor = col(R.color.outline)
        }
        checkContainer.addView(check, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
        row.addView(checkContainer, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginStart = dp(2) })

        if (done) {
            middle.alpha = 0.62f
            icon.alpha = 0.65f
        }
        if (animateId == r.id) {
            check.scaleX = 0.5f
            check.scaleY = 0.5f
            check.animate().scaleX(1f).scaleY(1f).setDuration(280)
                .setInterpolator(OvershootInterpolator(2.4f)).start()
        }

        // Direktes Abhaken über den Kreis
        checkContainer.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            toggleReminderDone(r, !done)
        }

        // Karte antippen öffnet das Aktionsmenü (Schlummern, Bearbeiten, Löschen)
        row.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            showReminderActionsDialog(r, done)
        }
        return row
    }

    private fun toggleReminderDone(r: Reminder, makeDone: Boolean) {
        Prefs.setDone(this, r.id, makeDone)
        if (makeDone) {
            AlarmScheduler.cancelSnoozeById(this, r.id)
            getSystemService(NotificationManager::class.java).cancel(r.id)
        }
        animateId = r.id
        render()
    }

    private fun toggleReminderEnabled(r: Reminder) {
        val nowOn = !Prefs.isEnabled(this, r.id)
        Prefs.setEnabled(this, r.id, nowOn)
        if (nowOn) AlarmScheduler.schedule(this, r) else AlarmScheduler.cancelById(this, r.id)
        Toast.makeText(
            this,
            if (nowOn) "Erinnerung ${r.timeLabel} eingeschaltet" else "Erinnerung ${r.timeLabel} stumm",
            Toast.LENGTH_SHORT
        ).show()
        render()
    }

    private fun snoozeReminder(r: Reminder, minutes: Int) {
        AlarmScheduler.scheduleSnooze(this, r, minutes)
        Prefs.addLog(this, "⏰", "${r.title} um $minutes Min. verschoben")
        Toast.makeText(this, "Erinnere nochmal in $minutes Min.", Toast.LENGTH_SHORT).show()
        render()
    }

    private fun warnings(): View? {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        if (!Notifier.hasPermission(this)) {
            items += "⚠️  Benachrichtigungen erlauben" to { openNotificationSettings() }
        }
        if (Build.VERSION.SDK_INT >= 31 &&
            !getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        ) {
            items += "⏰  Exakte Alarme erlauben" to {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        if (!getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
            items += "🔋  Akku-Optimierung ausschalten (empfohlen)" to {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            }
        }
        if (items.isEmpty()) return null

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = cardBox(col(R.color.warn_bg), alpha(col(R.color.warn_text), 0x35), 20f)
        }
        box.addView(tv("Damit die Erinnerungen pünktlich kommen, einfach antippen:", 12.5f, col(R.color.warn_text)).apply {
            setPadding(0, 0, 0, dp(4))
        })
        items.forEach { (label, action) ->
            box.addView(tv(label, 14.5f, col(R.color.warn_text), bold = true).apply {
                setPadding(0, dp(7), 0, dp(7))
                background = ripple(col(R.color.warn_text), dpf(8f))
                setOnClickListener { action() }
            })
        }
        return box
    }

    // =========================================================================
    // TAB 2: HUND & TIMER (Gassi-/Spiel-Timer + Pinnwand + Steckbrief)
    // =========================================================================
    private fun renderDogAndTimerTab() {
        content.addView(tv("Hund & Familie", 24f, col(R.color.text), bold = true, serif = true).apply {
            setPadding(dp(4), dp(4), 0, dp(2))
        })
        content.addView(tv("Gassi-Timer, gemeinsame Notizen und Steckbrief", 13.5f, col(R.color.subtext)).apply {
            setPadding(dp(4), 0, 0, dp(14))
        })

        content.addView(timerCard(), lp(14))
        content.addView(pinboardCard(), lp(14))
        content.addView(dogProfileCard(), lp(10))
    }

    private fun timerCard(): View {
        val running = Prefs.timerRunning(this)
        val targetMin = Prefs.timerTargetMinutes(this)
        val label = Prefs.timerLabel(this)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = cardBox()
            elevation = dpf(1.5f)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(tv("⏱️ Gassi- & Spiel-Timer", 17f, col(R.color.text), bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(tv(if (running) "Läuft" else "Bereit", 12f,
            if (running) col(R.color.sage) else col(R.color.subtext), bold = true).apply {
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dpf(12f)
                setColor(if (running) alpha(col(R.color.sage), 0x26) else col(R.color.chip))
            }
        })
        card.addView(headerRow, lp(12))

        // Preset-Auswahl
        val presetScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val presets = listOf(
            Pair(0, "Freie Stoppuhr"),
            Pair(10, "10 Min. Spielzeit"),
            Pair(20, "20 Min. Runde"),
            Pair(30, "30 Min. Gassi")
        )
        presets.forEachIndexed { i, (mins, presetLabel) ->
            val selected = targetMin == mins && (label == presetLabel || (mins == 0 && label == "Spaziergang"))
            val chip = tv(presetLabel, 12.5f, if (selected) Color.WHITE else col(R.color.text), bold = selected).apply {
                setPadding(dp(12), dp(7), dp(12), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dpf(16f)
                    setColor(if (selected) col(R.color.accent) else col(R.color.bg_soft))
                }
                foreground = ripple(col(R.color.accent), dpf(16f))
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    Prefs.setTimerPreset(this@MainActivity, mins, if (mins == 0) "Spaziergang" else presetLabel)
                    render()
                }
            }
            presetRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { if (i > 0) marginStart = dp(8) })
        }
        presetScroll.addView(presetRow)
        card.addView(presetScroll, lp(16))

        // Runder Timer-Ring
        val ringFrame = FrameLayout(this)
        val ring = ProgressRing(this).apply {
            trackColor = col(R.color.bg_soft)
            ringColor = if (targetMin == 10) col(R.color.honey) else col(R.color.sage)
        }
        timerRingView = ring
        ringFrame.addView(ring, FrameLayout.LayoutParams(dp(168), dp(168), Gravity.CENTER))

        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val tText = tv("00:00", 30f, col(R.color.text), bold = true).apply {
            gravity = Gravity.CENTER
        }
        val sText = tv(label, 12f, col(R.color.subtext)).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, 0)
        }
        timerTimeText = tText
        timerSubText = sText
        centerCol.addView(tText)
        centerCol.addView(sText)
        ringFrame.addView(centerCol, FrameLayout.LayoutParams(dp(140), dp(140), Gravity.CENTER))
        card.addView(ringFrame, LinearLayout.LayoutParams(dp(168), dp(168)).apply { bottomMargin = dp(16) })

        updateTimerVisuals()

        // Steuer-Buttons
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val startPause = tv(if (running) "⏸ Pause" else "▶ Start", 14f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(11), dp(22), dp(11))
            background = GradientDrawable().apply {
                cornerRadius = dpf(20f)
                setColor(if (running) col(R.color.terracotta) else col(R.color.sage))
            }
            foreground = ripple(Color.WHITE, dpf(20f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                if (Prefs.timerRunning(this@MainActivity)) {
                    Prefs.pauseTimer(this@MainActivity)
                } else {
                    Prefs.startTimer(this@MainActivity, targetMin, label)
                }
                render()
            }
        }
        btnRow.addView(startPause)

        val saveBtn = tv("💾 Loggen", 13.5f, col(R.color.text), bold = true).apply {
            setPadding(dp(15), dp(11), dp(15), dp(11))
            background = cardBox(col(R.color.bg_soft), col(R.color.outline), 20f)
            foreground = ripple(col(R.color.accent), dpf(20f))
            setOnClickListener {
                val secs = (Prefs.elapsedTimerMs(this@MainActivity) / 1000L).toInt()
                if (secs < 10) {
                    Toast.makeText(this@MainActivity, "Timer erst kurz laufen lassen", Toast.LENGTH_SHORT).show()
                } else {
                    val mins = (secs + 30) / 60
                    val dur = if (mins < 1) "$secs Sek." else "$mins Min."
                    Prefs.addLog(this@MainActivity, "⏱️", "$label: $dur")
                    Prefs.resetTimer(this@MainActivity)
                    Toast.makeText(this@MainActivity, "Im Protokoll gespeichert ($dur)", Toast.LENGTH_SHORT).show()
                    render()
                }
            }
        }
        btnRow.addView(saveBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })

        val resetBtn = tv("↺", 16f, col(R.color.subtext), bold = true).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = cardBox(col(R.color.card), col(R.color.outline), 20f)
            foreground = ripple(col(R.color.subtext), dpf(20f))
            setOnClickListener {
                Prefs.resetTimer(this@MainActivity)
                render()
            }
        }
        btnRow.addView(resetBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })

        card.addView(btnRow)
        return card
    }

    private fun updateTimerVisuals() {
        val elapsedMs = Prefs.elapsedTimerMs(this)
        val totalSec = (elapsedMs / 1000L).toInt()
        val targetMin = Prefs.timerTargetMinutes(this)
        val label = Prefs.timerLabel(this)

        if (targetMin > 0) {
            val targetSec = targetMin * 60
            val rem = (targetSec - totalSec).coerceAtLeast(0)
            val m = rem / 60
            val s = rem % 60
            timerTimeText?.text = String.format(Locale.GERMANY, "%02d:%02d", m, s)
            timerSubText?.text = if (rem == 0 && totalSec >= targetSec) "Geschafft! 🎉" else label
            timerRingView?.progress = (totalSec.toFloat() / targetSec.toFloat()).coerceIn(0f, 1f)
        } else {
            val m = totalSec / 60
            val s = totalSec % 60
            timerTimeText?.text = String.format(Locale.GERMANY, "%02d:%02d", m, s)
            timerSubText?.text = label
            timerRingView?.progress = ((totalSec % 60) / 60f)
        }
    }

    private fun restartTimerTickerIfNeeded() {
        handler.removeCallbacks(timerTicker)
        if (currentTab == 1 && Prefs.timerRunning(this)) {
            handler.postDelayed(timerTicker, 500L)
        }
    }

    private fun pinboardCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        card.addView(tv("📌 Familien-Pinnwand", 17f, col(R.color.text), bold = true))
        card.addView(tv("Futter, Medikamente, Zeckenschutz oder kurze Infos für alle", 12.5f, col(R.color.subtext)).apply {
            setPadding(0, dp(2), 0, dp(12))
        })

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val input = EditText(this).apply {
            hint = "Neue Notiz (z. B. Futter reicht bis Fr.)"
            setHintTextColor(col(R.color.subtext))
            setTextColor(col(R.color.text))
            textSize = 14f
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
            setSingleLine(true)
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val addBtn = tv("+", 20f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(6), dp(16), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(col(R.color.accent))
            }
            foreground = ripple(Color.WHITE, dpf(14f))
            setOnClickListener {
                val txt = input.text.toString().trim()
                if (txt.isNotEmpty()) {
                    Prefs.addNote(this@MainActivity, txt)
                    render()
                }
            }
        }
        inputRow.addView(addBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        card.addView(inputRow, lp(12))

        val notes = Prefs.getNotes(this)
        if (notes.isEmpty()) {
            card.addView(tv("Noch keine Notizen angepinnt.", 13f, col(R.color.subtext)).apply {
                setPadding(dp(4), dp(4), 0, dp(2))
            })
        } else {
            notes.forEach { note ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(9), dp(8), dp(9))
                    background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
                    setOnClickListener {
                        Prefs.toggleNote(this@MainActivity, note.id)
                        render()
                    }
                }
                row.addView(tv(if (note.done) "☑" else "☐", 17f, if (note.done) col(R.color.sage) else col(R.color.accent)).apply {
                    setPadding(0, 0, dp(10), 0)
                })
                val txtCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val noteTv = tv(note.text, 14f, col(R.color.text), bold = !note.done)
                if (note.done) {
                    noteTv.paintFlags = noteTv.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                    noteTv.alpha = 0.55f
                }
                txtCol.addView(noteTv)
                if (note.createdDate.isNotEmpty()) {
                    txtCol.addView(tv(note.createdDate, 11f, col(R.color.subtext)))
                }
                row.addView(txtCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

                val del = tv("✕", 14f, col(R.color.subtext), bold = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    setOnClickListener {
                        Prefs.deleteNote(this@MainActivity, note.id)
                        render()
                    }
                }
                row.addView(del)
                card.addView(row, lp(8))
            }
        }
        return card
    }

    private fun dogProfileCard(): View {
        val dog = Prefs.getDogProfile(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(tv("🐶 Dackel-Steckbrief", 17f, col(R.color.text), bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(tv("Bearbeiten", 12.5f, col(R.color.accent), bold = true).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dpf(12f)
                setColor(col(R.color.accent_soft))
            }
            foreground = ripple(col(R.color.accent), dpf(12f))
            setOnClickListener { showDogProfileDialog() }
        })
        card.addView(top, lp(10))

        card.addView(tv("Name: ${dog.name}", 14.5f, col(R.color.text), bold = true))
        val weightTxt = if (dog.weight.isNotEmpty()) "Gewicht: ${dog.weight}" else "Gewicht: noch nicht hinterlegt"
        card.addView(tv(weightTxt, 13.5f, col(R.color.subtext)).apply { setPadding(0, dp(4), 0, 0) })
        val infoTxt = if (dog.info.isNotEmpty()) "Infos / Tierarzt: ${dog.info}" else "Infos / Tierarzt: antippen zum Ergänzen"
        card.addView(tv(infoTxt, 13.5f, col(R.color.subtext)).apply { setPadding(0, dp(4), 0, 0) })
        return card
    }

    // =========================================================================
    // TAB 3: VERLAUF & EINSTELLUNGEN
    // =========================================================================
    private fun renderHistoryAndSettingsTab() {
        content.addView(tv("Verlauf & Einstellungen", 24f, col(R.color.text), bold = true, serif = true).apply {
            setPadding(dp(4), dp(4), 0, dp(2))
        })
        content.addView(tv("Wochenüberblick, Tagesprotokoll und App-Werkzeuge", 13.5f, col(R.color.subtext)).apply {
            setPadding(dp(4), 0, 0, dp(14))
        })

        // 7-Tage-Chart Karte
        val stats = Prefs.last7Days(this)
        val streak = Prefs.currentStreak(this)
        val weekCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        val weekTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weekTop.addView(tv("📅 Letzte 7 Tage", 17f, col(R.color.text), bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        weekTop.addView(tv(
            if (streak > 0) "🔥 $streak Tage im Takt" else "🐾 Starte deine Serie",
            12f, col(R.color.accent), bold = true
        ).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(col(R.color.accent_soft))
            }
        })
        weekCard.addView(weekTop, lp(10))

        val chart = WeekChartView(this).apply {
            this.stats = stats
            trackColor = col(R.color.bg_soft)
            sageColor = col(R.color.sage)
            caramelColor = col(R.color.header_start)
            textColor = col(R.color.text)
            subtextColor = col(R.color.subtext)
        }
        weekCard.addView(chart, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(156)
        ))
        content.addView(weekCard, lp(14))

        // Heutiges Protokoll
        val logCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        val logTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        logTop.addView(tv("📝 Heutiges Protokoll", 17f, col(R.color.text), bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        logTop.addView(tv("📤 Teilen", 12.5f, col(R.color.accent), bold = true).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dpf(12f)
                setColor(col(R.color.accent_soft))
            }
            foreground = ripple(col(R.color.accent), dpf(12f))
            setOnClickListener { shareFamilyUpdate() }
        })
        logCard.addView(logTop, lp(10))

        val logs = Prefs.getTodayLog(this)
        if (logs.isEmpty()) {
            logCard.addView(tv("Heute wurden noch keine Aktivitäten protokolliert.", 13.5f, col(R.color.subtext)))
        } else {
            logs.take(15).forEach { entry ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(5), 0, dp(5))
                }
                row.addView(tv(entry.time, 12.5f, col(R.color.subtext), bold = true).apply {
                    setPadding(0, 0, dp(10), 0)
                })
                row.addView(tv(entry.emoji, 15f, col(R.color.text)).apply {
                    setPadding(0, 0, dp(8), 0)
                })
                row.addView(tv(entry.text, 13.5f, col(R.color.text)),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                logCard.addView(row)
            }
        }
        content.addView(logCard, lp(14))

        // Einstellungen & Werkzeuge
        val settingsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        settingsCard.addView(tv("⚙️ Werkzeuge & Einstellungen", 17f, col(R.color.text), bold = true), lp(10))

        settingsCard.addView(actionRow("🔔", "Test-Benachrichtigung senden", "Prüft Ton, Vibration und Buttons") {
            Notifier.show(
                this,
                Reminder(999, 0, 0, "Test-Erinnerung", "So melden sich deine Dackel-Termine!", "🐾", Schedule.CARAMEL),
                withActions = false
            )
            Toast.makeText(this, "Test-Benachrichtigung gesendet", Toast.LENGTH_SHORT).show()
        }, lp(8))

        settingsCard.addView(actionRow("⚙️", "System-Benachrichtigungen", "Ton und Kanal in Android anpassen") {
            openNotificationSettings()
        }, lp(8))

        settingsCard.addView(actionRow("🔄", "Heutige Haken zurücksetzen", "Setzt alle heutigen Erledigungen auf offen") {
            AlertDialog.Builder(this)
                .setTitle("Heutige Haken zurücksetzen?")
                .setMessage("Alle heutigen Häkchen werden wieder geöffnet.")
                .setPositiveButton("Zurücksetzen") { _, _ ->
                    Prefs.resetTodayDone(this)
                    render()
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        }, lp(8))

        settingsCard.addView(actionRow("📋", "Standardplan wiederherstellen", "Lädt die 8 Standardtermine (ohne 15:00)") {
            AlertDialog.Builder(this)
                .setTitle("Standardplan wiederherstellen?")
                .setMessage("Deine eigenen Terminänderungen werden durch den Standardplan ersetzt.")
                .setPositiveButton("Wiederherstellen") { _, _ ->
                    Prefs.resetDefaultSchedule(this)
                    Toast.makeText(this, "Standardplan wiederhergestellt", Toast.LENGTH_SHORT).show()
                    render()
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        })

        content.addView(settingsCard, lp(8))
    }

    private fun actionRow(emoji: String, title: String, subtitle: String, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = cardBox(col(R.color.bg), col(R.color.outline), 15f)
            foreground = ripple(col(R.color.accent), dpf(15f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
        }
        row.addView(tv(emoji, 18f, col(R.color.text)).apply { setPadding(0, 0, dp(12), 0) })
        val colBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        colBox.addView(tv(title, 14.5f, col(R.color.text), bold = true))
        colBox.addView(tv(subtitle, 12f, col(R.color.subtext)))
        row.addView(colBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(tv("›", 20f, col(R.color.subtext)))
        return row
    }

    // =========================================================================
    // DIALOGE (Aktionsmenü, Termin bearbeiten/erstellen, Steckbrief)
    // =========================================================================
    private fun showReminderActionsDialog(r: Reminder, done: Boolean) {
        val enabled = Prefs.isEnabled(this, r.id)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dpf(24f)
                setColor(col(R.color.card))
            }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(tv(r.emoji, 24f, col(R.color.text)).apply { setPadding(0, 0, dp(10), 0) })
        val hCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        hCol.addView(tv(r.title, 18f, col(R.color.text), bold = true))
        hCol.addView(tv("${r.timeLabel} Uhr" + if (r.note.isNotEmpty()) " · ${r.note}" else "", 13f, col(R.color.subtext)))
        header.addView(hCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        container.addView(header, lp(14))

        val dialog = AlertDialog.Builder(this).setView(container).create()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })

        fun addOption(icon: String, label: String, textColor: Int = col(R.color.text), onTap: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
                foreground = ripple(col(R.color.accent), dpf(14f))
                setOnClickListener {
                    dialog.dismiss()
                    onTap()
                }
            }
            row.addView(tv(icon, 16f, textColor).apply { setPadding(0, 0, dp(10), 0) })
            row.addView(tv(label, 14.5f, textColor, bold = true))
            container.addView(row, lp(8))
        }

        addOption(if (done) "↩️" else "✅", if (done) "Wieder als offen markieren" else "Als erledigt abhaken") {
            toggleReminderDone(r, !done)
        }

        // Schnelle Schlummer-Leiste (+15 / +30 / +60 Min.)
        val snoozeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf(15 to "+15 Min.", 30 to "+30 Min.", 60 to "+1 Std.").forEachIndexed { idx, (mins, lbl) ->
            val btn = tv("⏰ $lbl", 12.5f, col(R.color.text), bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), dp(10))
                background = cardBox(col(R.color.accent_soft), col(R.color.outline), 14f)
                foreground = ripple(col(R.color.accent), dpf(14f))
                setOnClickListener {
                    dialog.dismiss()
                    snoozeReminder(r, mins)
                }
            }
            snoozeRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) marginStart = dp(6)
            })
        }
        container.addView(snoozeRow, lp(8))

        addOption("✏️", "Uhrzeit & Details bearbeiten") {
            showEditReminderDialog(r)
        }

        addOption(if (enabled) "🔕" else "🔔", if (enabled) "Erinnerung stummschalten" else "Erinnerung wieder einschalten") {
            toggleReminderEnabled(r)
        }

        addOption("🗑️", "Termin löschen", col(R.color.danger)) {
            AlertDialog.Builder(this)
                .setTitle("Termin löschen?")
                .setMessage("„${r.title}“ (${r.timeLabel}) wird dauerhaft aus dem Tagesplan entfernt.")
                .setPositiveButton("Löschen") { _, _ ->
                    Prefs.deleteReminder(this, r.id)
                    render()
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        }

        dialog.show()
    }

    private fun showEditReminderDialog(existing: Reminder?) {
        var selHour = existing?.hour ?: 12
        var selMin = existing?.minute ?: 0
        var selEmoji = existing?.emoji ?: "🐾"
        var selColor = existing?.color ?: Schedule.CARAMEL

        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dpf(24f)
                setColor(col(R.color.card))
            }
        }
        scroll.addView(box)

        box.addView(tv(if (existing == null) "Neuer Termin" else "Termin bearbeiten", 20f, col(R.color.text), bold = true, serif = true), lp(14))

        // Uhrzeit-Button
        val timeBtn = tv(
            "🕒 Uhrzeit: ${String.format(Locale.GERMANY, "%02d:%02d", selHour, selMin)} Uhr  (antippen)",
            15f, col(R.color.text), bold = true
        ).apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = cardBox(col(R.color.accent_soft), col(R.color.outline), 14f)
            setOnClickListener {
                TimePickerDialog(this@MainActivity, { _, h, m ->
                    selHour = h
                    selMin = m
                    text = "🕒 Uhrzeit: ${String.format(Locale.GERMANY, "%02d:%02d", selHour, selMin)} Uhr  (antippen)"
                }, selHour, selMin, true).show()
            }
        }
        box.addView(timeBtn, lp(12))

        // Titel
        box.addView(tv("TITEL", 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(4)) })
        val titleInput = EditText(this).apply {
            setText(existing?.title ?: "")
            hint = "z. B. Abendrunde, Medikament, Spielen"
            setHintTextColor(col(R.color.subtext))
            setTextColor(col(R.color.text))
            textSize = 15f
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
            setSingleLine(true)
        }
        box.addView(titleInput, lp(12))

        // Notiz
        box.addView(tv("KURZE NOTIZ (OPTIONAL)", 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(4)) })
        val noteInput = EditText(this).apply {
            setText(existing?.note ?: "")
            hint = "z. B. 20 Min. oder mit Intelligenzspiel"
            setHintTextColor(col(R.color.subtext))
            setTextColor(col(R.color.text))
            textSize = 14f
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
            setSingleLine(true)
        }
        box.addView(noteInput, lp(14))

        // Emoji-Auswahl
        box.addView(tv("SYMBOL", 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(6)) })
        val emojiViews = mutableListOf<Pair<String, TextView>>()
        val emojiScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val emojiRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun refreshEmojiSelection() {
            emojiViews.forEach { (e, v) ->
                v.background = GradientDrawable().apply {
                    cornerRadius = dpf(14f)
                    setColor(if (e == selEmoji) col(R.color.accent_soft) else col(R.color.bg))
                    setStroke(if (e == selEmoji) dp(2) else dp(1), if (e == selEmoji) selColor else col(R.color.outline))
                }
            }
        }
        Schedule.emojiChoices.forEach { e ->
            val v = tv(e, 20f, col(R.color.text)).apply {
                gravity = Gravity.CENTER
                setOnClickListener {
                    selEmoji = e
                    refreshEmojiSelection()
                }
            }
            emojiViews += e to v
            emojiRow.addView(v, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(6) })
        }
        emojiScroll.addView(emojiRow)
        box.addView(emojiScroll, lp(14))

        // Farb-Auswahl
        box.addView(tv("FARBE", 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(6)) })
        val colorViews = mutableListOf<Pair<Int, View>>()
        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun refreshColorSelection() {
            colorViews.forEach { (c, v) ->
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    if (c == selColor) setStroke(dp(3), col(R.color.text))
                }
            }
            refreshEmojiSelection()
        }
        Schedule.palette.forEach { (_, c) ->
            val dot = View(this).apply {
                setOnClickListener {
                    selColor = c
                    refreshColorSelection()
                }
            }
            colorViews += c to dot
            colorRow.addView(dot, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(9) })
        }
        refreshColorSelection()
        box.addView(colorRow, lp(18))

        val dialog = AlertDialog.Builder(this).setView(scroll).create()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancelBtn = tv("Abbrechen", 14f, col(R.color.subtext), bold = true).apply {
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { dialog.dismiss() }
        }
        val saveBtn = tv("Speichern", 14.5f, Color.WHITE, bold = true).apply {
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(col(R.color.accent))
            }
            setOnClickListener {
                val cleanTitle = titleInput.text.toString().trim()
                if (cleanTitle.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Bitte einen Titel eingeben", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val cleanNote = noteInput.text.toString().trim()
                val newReminder = Reminder(
                    id = existing?.id ?: Prefs.nextReminderId(this@MainActivity),
                    hour = selHour,
                    minute = selMin,
                    title = cleanTitle,
                    text = if (cleanNote.isNotEmpty()) "$cleanTitle ($cleanNote)" else "Zeit für: $cleanTitle",
                    emoji = selEmoji,
                    color = selColor,
                    note = cleanNote
                )
                Prefs.upsertReminder(this@MainActivity, newReminder)
                dialog.dismiss()
                render()
            }
        }
        btnRow.addView(cancelBtn)
        btnRow.addView(saveBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        box.addView(btnRow)

        dialog.show()
    }

    private fun showDogProfileDialog() {
        val current = Prefs.getDogProfile(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dpf(24f)
                setColor(col(R.color.card))
            }
        }
        box.addView(tv("Dackel-Steckbrief", 20f, col(R.color.text), bold = true, serif = true), lp(14))

        fun field(label: String, value: String, hintText: String, multiLine: Boolean = false): EditText {
            box.addView(tv(label, 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(4)) })
            return EditText(this).apply {
                setText(value)
                hint = hintText
                setHintTextColor(col(R.color.subtext))
                setTextColor(col(R.color.text))
                textSize = 14.5f
                setPadding(dp(13), dp(10), dp(13), dp(10))
                background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
                if (multiLine) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    minLines = 2
                } else {
                    setSingleLine(true)
                }
            }.also { box.addView(it, lp(12)) }
        }

        val nameIn = field("NAME DES HUNDES", if (current.name == "Unser Dackel") "" else current.name, "z. B. Lilo")
        val weightIn = field("GEWICHT", current.weight, "z. B. 7,8 kg")
        val infoIn = field("TIERARZT & BESONDERHEITEN", current.info, "z. B. Praxis Dr. ..., Futtermenge, Allergien", multiLine = true)

        val dialog = AlertDialog.Builder(this).setView(box).create()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        btnRow.addView(tv("Abbrechen", 14f, col(R.color.subtext), bold = true).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { dialog.dismiss() }
        })
        btnRow.addView(tv("Speichern", 14.5f, Color.WHITE, bold = true).apply {
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(col(R.color.accent))
            }
            setOnClickListener {
                Prefs.saveDogProfile(
                    this@MainActivity,
                    DogProfile(nameIn.text.toString(), weightIn.text.toString(), infoIn.text.toString())
                )
                dialog.dismiss()
                render()
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        box.addView(btnRow)
        dialog.show()
    }

    // =========================================================================
    // TEILEN & SYSTEM-HELFER
    // =========================================================================
    private fun shareFamilyUpdate() {
        val dog = Prefs.getDogProfile(this)
        val reminders = Prefs.getReminders(this)
        val doneMap = Prefs.doneTodayMap(this)
        val doneList = reminders.filter { it.id in doneMap }
        val openList = reminders.filter { it.id !in doneMap }
        val date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d. MMM", Locale.GERMAN))

        val pee = Prefs.getTracker(this, "pee")
        val poop = Prefs.getTracker(this, "poop")
        val treat = Prefs.getTracker(this, "treat")
        val water = Prefs.getTracker(this, "water")

        val text = buildString {
            appendLine("🐾 ${dog.name} Update ($date)")
            appendLine("✅ Erledigt: ${doneList.size}/${reminders.size}")
            if (doneList.isNotEmpty()) {
                val details = doneList.joinToString(", ") { r ->
                    val t = doneMap[r.id]?.takeIf { it.isNotEmpty() }
                    if (t != null) "${r.title} ($t)" else r.title
                }
                appendLine("   $details")
            }
            if (openList.isNotEmpty()) {
                val next = openList.first()
                appendLine("⏳ Als Nächstes: ${next.timeLabel} ${next.title}")
            }
            append("💧 Pipi: ${pee.count}×")
            if (pee.lastTime.isNotEmpty()) append(" (${pee.lastTime})")
            append(" · 💩 Häufchen: ${poop.count}×")
            if (poop.lastTime.isNotEmpty()) append(" (${poop.lastTime})")
            append(" · 🦴 Leckerlis: ${treat.count}×")
            if (water.count > 0) append(" · 🥣 Wasser: ${water.lastTime}")
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(shareIntent, "Familien-Update teilen"))
    }

    private fun openNotificationSettings() {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        )
    }
}package de.tagesplan.app

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var content: LinearLayout
    private lateinit var navBar: LinearLayout
    private lateinit var fabAdd: TextView

    private var currentTab = 0 // 0 = Heute, 1 = Hund & Timer, 2 = Verlauf
    private var lastProgress = 0f
    private var animateId = -1

    private var tailAnimator: ValueAnimator? = null
    private var timerTimeText: TextView? = null
    private var timerSubText: TextView? = null
    private var timerRingView: ProgressRing? = null

    private val handler = Handler(Looper.getMainLooper())

    private val minuteTicker = object : Runnable {
        override fun run() {
            if (currentTab == 0) render()
            handler.postDelayed(this, 60_000L)
        }
    }

    private val timerTicker = object : Runnable {
        override fun run() {
            if (currentTab == 1 && Prefs.timerRunning(this@MainActivity)) {
                updateTimerVisuals()
                handler.postDelayed(this, 500L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.ensureInitialized(this)
        Notifier.createChannel(this)
        if (!Notifier.hasPermission(this) && Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(col(R.color.bg))
        }

        val bodyFrame = FrameLayout(this)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(96))
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(col(R.color.bg))
            addView(content)
        }
        bodyFrame.addView(scroll, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))

        // Schwebender "+ Termin"-Button für Tab 1
        fabAdd = tv("+ Termin", 14.5f, Color.WHITE, true).apply {
            setPadding(dp(20), dp(13), dp(20), dp(13))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(col(R.color.header_start), col(R.color.header_end))
            ).apply { cornerRadius = dpf(26f) }
            foreground = ripple(Color.WHITE, dpf(26f))
            elevation = dpf(6f)
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                showEditReminderDialog(null)
            }
        }
        bodyFrame.addView(fabAdd, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            marginEnd = dp(18)
            bottomMargin = dp(16)
        })

        root.addView(bodyFrame, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        // Trennlinie & warme Beige-Navigationsleiste
        val divider = View(this).apply { setBackgroundColor(col(R.color.outline)) }
        root.addView(divider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)))

        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(col(R.color.nav_bg))
            setPadding(dp(12), dp(8), dp(12), dp(10))
        }
        root.addView(navBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        AlarmScheduler.scheduleAll(this)
        render()
        handler.removeCallbacks(minuteTicker)
        handler.postDelayed(minuteTicker, 60_000L)
        restartTimerTickerIfNeeded()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(minuteTicker)
        handler.removeCallbacks(timerTicker)
        tailAnimator?.cancel()
        tailAnimator = null
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    // ---------- Design-Helfer ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float) = v * resources.displayMetrics.density
    private fun col(id: Int) = getColor(id)
    private fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)

    private fun tv(
        text: String,
        size: Float,
        color: Int,
        bold: Boolean = false,
        serif: Boolean = false
    ) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        typeface = when {
            serif && bold -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            serif -> Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            bold -> Typeface.create("sans-serif-medium", Typeface.BOLD)
            else -> Typeface.create("sans-serif", Typeface.NORMAL)
        }
    }

    private fun lp(bottom: Int = 0) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(bottom) }

    private fun ripple(color: Int, radius: Float): RippleDrawable {
        val mask = GradientDrawable().apply { cornerRadius = radius; setColor(Color.WHITE) }
        return RippleDrawable(ColorStateList.valueOf(alpha(color, 0x30)), null, mask)
    }

    private fun cardBox(bgColor: Int = col(R.color.card), strokeColor: Int = col(R.color.outline), radiusDp: Float = 22f): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dpf(radiusDp)
            setColor(bgColor)
            setStroke(dp(1), strokeColor)
        }
    }

    private fun sectionTitle(label: String): TextView =
        tv(label.uppercase(Locale.GERMANY), 11.5f, col(R.color.subtext), bold = true).apply {
            letterSpacing = 0.14f
            setPadding(dp(6), dp(14), dp(6), dp(8))
        }

    // ---------- Navigation ----------
    private fun renderNavBar() {
        navBar.removeAllViews()
        val tabs = listOf(
            Triple(0, "🐾", "Heute"),
            Triple(1, "⏱️", "Hund & Timer"),
            Triple(2, "📊", "Verlauf")
        )
        tabs.forEach { (idx, emoji, label) ->
            val selected = currentTab == idx
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = GradientDrawable().apply {
                    cornerRadius = dpf(20f)
                    setColor(if (selected) col(R.color.accent_soft) else Color.TRANSPARENT)
                }
                foreground = ripple(col(R.color.accent), dpf(20f))
                setOnClickListener {
                    if (currentTab != idx) {
                        it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        currentTab = idx
                        render()
                    }
                }
            }
            item.addView(tv(emoji, 15f, col(R.color.text)))
            item.addView(tv(label, 13f, if (selected) col(R.color.text) else col(R.color.subtext), bold = selected).apply {
                setPadding(dp(5), 0, 0, 0)
            })
            navBar.addView(item, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            })
        }
    }

    // ---------- Haupt-Render ----------
    private fun render() {
        tailAnimator?.cancel()
        tailAnimator = null
        timerTimeText = null
        timerSubText = null
        timerRingView = null

        renderNavBar()
        fabAdd.visibility = if (currentTab == 0) View.VISIBLE else View.GONE
        content.setPadding(dp(16), dp(12), dp(16), if (currentTab == 0) dp(94) else dp(28))
        content.removeAllViews()

        when (currentTab) {
            0 -> renderTodayTab()
            1 -> renderDogAndTimerTab()
            2 -> renderHistoryAndSettingsTab()
        }
        animateId = -1
        restartTimerTickerIfNeeded()
    }

    // =========================================================================
    // TAB 1: HEUTE (Tagesplan + Dackel-Header + Schnell-Tracker)
    // =========================================================================
    private fun renderTodayTab() {
        val reminders = Prefs.getReminders(this)
        val validIds = reminders.map { it.id }.toSet()
        val doneMap = Prefs.doneTodayMap(this).filterKeys { it in validIds }
        val doneIds = doneMap.keys
        val now = LocalTime.now()
        val nowMin = now.hour * 60 + now.minute
        val next = reminders.firstOrNull { it.id !in doneIds && it.minuteOfDay >= nowMin - 15 }

        content.addView(heroHeader(doneIds.size, reminders.size), lp(12))
        next?.let { content.addView(nextSpotlightCard(it, nowMin), lp(12)) }
        content.addView(quickTrackerRow(), lp(10))
        warnings()?.let { content.addView(it, lp(10)) }

        if (reminders.isEmpty()) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(20), dp(28), dp(20), dp(28))
                background = cardBox()
            }
            empty.addView(tv("🐾 Noch keine Termine geplant", 16f, col(R.color.text), true))
            empty.addView(tv("Tippe unten rechts auf + Termin, um deinen Dackel-Alltag anzulegen.", 13.5f, col(R.color.subtext)).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            })
            content.addView(empty, lp(12))
        } else {
            var lastSection = ""
            reminders.forEach { r ->
                val sec = when {
                    r.hour < 12 -> "Vormittag"
                    r.hour < 17 -> "Nachmittag"
                    else -> "Abend"
                }
                if (sec != lastSection) {
                    content.addView(sectionTitle(sec))
                    lastSection = sec
                }
                content.addView(
                    reminderCard(
                        r = r,
                        done = r.id in doneIds,
                        doneTime = doneMap[r.id]?.takeIf { it.isNotEmpty() },
                        isNext = r == next,
                        past = r.minuteOfDay < nowMin
                    ),
                    lp(10)
                )
            }
        }

        content.addView(
            tv(
                "Kreis antippen = direkt abhaken · Karte antippen = schlummern & bearbeiten\nHaken und Schnell-Tracker starten um Mitternacht frisch",
                12f, col(R.color.subtext)
            ).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(14), dp(8), dp(8))
            }
        )
    }

    private fun heroHeader(done: Int, total: Int): View {
        val dog = Prefs.getDogProfile(this)
        val allDone = total > 0 && done == total

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(18), dp(16))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(col(R.color.header_start), col(R.color.header_mid), col(R.color.header_end))
            ).apply { cornerRadius = dpf(28f) }
            elevation = dpf(4f)
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val hour = LocalTime.now().hour
        val greeting = when {
            hour < 11 -> "Guten Morgen ☀️"
            hour < 18 -> "Schönen Tag 🌤️"
            else -> "Gemütlichen Abend 🌙"
        }
        val date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN))
        val cream = 0xFFFFFBF4.toInt()
        val softCream = 0xE2FFF5E4.toInt()

        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(tv(greeting, 13f, softCream, bold = true))
        textCol.addView(tv(getString(R.string.app_name), 27f, cream, bold = true, serif = true).apply {
            setPadding(0, dp(2), 0, dp(2))
        })
        val subtitle = if (dog.name != "Unser Dackel" && dog.name.isNotBlank()) {
            "🐾 ${dog.name} · $date"
        } else {
            date
        }
        textCol.addView(tv(subtitle, 13f, softCream))

        val pct = if (total == 0) 0 else (100 * done / total)
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val statusPill = tv(
            if (allDone) "Alles geschafft 🎉" else "$done von $total · $pct%",
            12.5f, cream, bold = true
        ).apply {
            setPadding(dp(11), dp(5), dp(11), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(0x33FFF8EE)
            }
        }
        statusRow.addView(statusPill)

        val shareBtn = tv("📤 Teilen", 12f, cream, bold = true).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(0x26FFF8EE)
            }
            foreground = ripple(Color.WHITE, dpf(14f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                shareFamilyUpdate()
            }
        }
        statusRow.addView(shareBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        textCol.addView(statusRow)

        topRow.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val dackel = DackelIllustrationView(this).apply {
            celebrate = allDone
            contentDescription = "Dackel Illustration"
        }
        topRow.addView(dackel, LinearLayout.LayoutParams(dp(98), dp(90)))

        tailAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (allDone) 1200L else 2200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { dackel.tailPhase = it.animatedValue as Float }
            start()
        }

        box.addView(topRow)

        // Dackel-Fortschrittspfad unten im Header
        val track = DackelProgressTrackView(this)
        val target = if (total == 0) 0f else done.toFloat() / total
        track.progress = lastProgress
        if (target != lastProgress) {
            ValueAnimator.ofFloat(lastProgress, target).apply {
                duration = 550
                interpolator = DecelerateInterpolator()
                addUpdateListener { track.progress = it.animatedValue as Float }
                start()
            }
        }
        lastProgress = target
        box.addView(track, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(22)
        ).apply { topMargin = dp(10) })

        return box
    }

    private fun nextSpotlightCard(next: Reminder, nowMin: Int): View {
        val diff = next.minuteOfDay - nowMin
        val countdown = when {
            diff <= 0 -> "Jetzt fällig"
            diff < 60 -> "in $diff Min."
            else -> {
                val h = diff / 60
                val m = diff % 60
                if (m == 0) "in $h Std." else "in $h Std. $m Min."
            }
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(12), dp(12))
            background = cardBox(col(R.color.accent_soft), alpha(next.color, 0x66), 20f)
        }

        card.addView(tv(next.emoji, 21f, col(R.color.text)).apply {
            setPadding(0, 0, dp(10), 0)
        })

        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mid.addView(tv("ALS NÄCHSTES · $countdown", 11f, col(R.color.accent), bold = true).apply {
            letterSpacing = 0.08f
        })
        mid.addView(tv("${next.timeLabel} · ${next.title}", 15.5f, col(R.color.text), bold = true))
        card.addView(mid, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val snoozeChip = tv("+15m", 12.5f, col(R.color.text), bold = true).apply {
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = cardBox(col(R.color.card), col(R.color.outline), 14f)
            foreground = ripple(col(R.color.accent), dpf(14f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                snoozeReminder(next, 15)
            }
        }
        card.addView(snoozeChip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) })

        val doneChip = tv("✓", 14f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(next.color)
            }
            foreground = ripple(Color.WHITE, dpf(14f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                Prefs.setDone(this@MainActivity, next.id, true)
                AlarmScheduler.cancelSnoozeById(this@MainActivity, next.id)
                getSystemService(NotificationManager::class.java).cancel(next.id)
                animateId = next.id
                render()
            }
        }
        card.addView(doneChip)

        return card
    }

    private fun quickTrackerRow(): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(7))
        }
        headerRow.addView(tv("DACKEL-SCHNELLLEISTE", 11.5f, col(R.color.subtext), true).apply {
            letterSpacing = 0.14f
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(tv("Tippen +1 · Halten -1", 11f, col(R.color.subtext)))
        wrap.addView(headerRow)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val items = listOf(
            Triple("pee", "💧", "Pipi"),
            Triple("poop", "💩", "Häufchen"),
            Triple("treat", "🦴", "Leckerli"),
            Triple("water", "🥣", "Wasser")
        )

        items.forEachIndexed { index, (key, emoji, label) ->
            val state = Prefs.getTracker(this, key)
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(6), dp(10), dp(6), dp(10))
                background = cardBox(col(R.color.card), col(R.color.outline), 18f)
                foreground = ripple(col(R.color.accent), dpf(18f))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    Prefs.incrementTracker(this@MainActivity, key, label, emoji)
                    render()
                }
                setOnLongClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    if (state.count > 0) {
                        Prefs.decrementTracker(this@MainActivity, key)
                        Toast.makeText(this@MainActivity, "$label um 1 reduziert", Toast.LENGTH_SHORT).show()
                        render()
                    }
                    true
                }
            }
            tile.addView(tv(emoji, 19f, col(R.color.text)))
            tile.addView(tv(label, 11.5f, col(R.color.text), bold = true).apply {
                setPadding(0, dp(3), 0, dp(1))
            })
            val sub = if (state.count > 0) {
                if (state.lastTime.isNotEmpty()) "${state.count}× · ${state.lastTime}" else "${state.count}×"
            } else {
                "0×"
            }
            tile.addView(tv(sub, 10.5f, if (state.count > 0) col(R.color.accent) else col(R.color.subtext), bold = state.count > 0))

            row.addView(tile, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (index > 0) marginStart = dp(7)
            })
        }
        wrap.addView(row)
        return wrap
    }

    private fun reminderCard(
        r: Reminder,
        done: Boolean,
        doneTime: String?,
        isNext: Boolean,
        past: Boolean
    ): View {
        val enabled = Prefs.isEnabled(this, r.id)
        val radius = dpf(22f)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(13), dp(12), dp(13))
            background = GradientDrawable().apply {
                cornerRadius = radius
                setColor(if (done) col(R.color.card_done) else col(R.color.card))
                setStroke(if (isNext) dp(2) else dp(1), if (isNext) r.color else col(R.color.outline))
            }
            foreground = ripple(r.color, radius)
            elevation = if (done) 0f else dpf(1.5f)
            isClickable = true
            isFocusable = true
        }

        val icon = TextView(this).apply {
            text = r.emoji
            textSize = 21f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(alpha(r.color, 0x26))
            }
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(48), dp(48)))

        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), 0, dp(6), 0)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(tv(r.timeLabel, 13.5f, r.color, bold = true))

        val badge: TextView? = when {
            done && doneTime != null -> tv("✓ $doneTime", 10.5f, col(R.color.sage), bold = true).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dpf(10f)
                    setColor(alpha(col(R.color.sage), 0x24))
                }
            }
            done -> tv("erledigt", 10.5f, col(R.color.subtext)).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dpf(10f)
                    setColor(col(R.color.chip))
                }
            }
            isNext -> tv("ALS NÄCHSTES", 9.5f, Color.WHITE, bold = true).apply {
                background = GradientDrawable().apply { cornerRadius = dpf(10f); setColor(r.color) }
            }
            past -> tv("offen", 10.5f, col(R.color.subtext)).apply {
                background = GradientDrawable().apply { cornerRadius = dpf(10f); setColor(col(R.color.chip)) }
            }
            else -> null
        }
        badge?.let {
            it.setPadding(dp(8), dp(2), dp(8), dp(2))
            top.addView(it, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(7) })
        }
        middle.addView(top)

        val title = tv(r.title, 16.5f, col(R.color.text), bold = true)
        if (done) title.paintFlags = title.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        middle.addView(title)
        if (r.note.isNotEmpty()) {
            middle.addView(tv(r.note, 12.5f, col(R.color.subtext)))
        }
        row.addView(middle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val bell = TextView(this).apply {
            text = if (enabled) "🔔" else "🔕"
            textSize = 17f
            alpha = if (enabled) 0.9f else 0.35f
            gravity = Gravity.CENTER
            contentDescription = if (enabled) "Erinnerung ausschalten" else "Erinnerung einschalten"
            background = ripple(col(R.color.subtext), dpf(20f))
            setOnClickListener {
                toggleReminderEnabled(r)
            }
        }
        row.addView(bell, LinearLayout.LayoutParams(dp(38), dp(40)))

        val checkContainer = FrameLayout(this).apply {
            background = ripple(r.color, dpf(22f))
            isClickable = true
            isFocusable = true
        }
        val check = CheckView(this).apply {
            checked = done
            color = r.color
            outlineColor = col(R.color.outline)
        }
        checkContainer.addView(check, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
        row.addView(checkContainer, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginStart = dp(2) })

        if (done) {
            middle.alpha = 0.62f
            icon.alpha = 0.65f
        }
        if (animateId == r.id) {
            check.scaleX = 0.5f
            check.scaleY = 0.5f
            check.animate().scaleX(1f).scaleY(1f).setDuration(280)
                .setInterpolator(OvershootInterpolator(2.4f)).start()
        }

        // Direktes Abhaken über den Kreis
        checkContainer.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            toggleReminderDone(r, !done)
        }

        // Karte antippen öffnet das Aktionsmenü (Schlummern, Bearbeiten, Löschen)
        row.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            showReminderActionsDialog(r, done)
        }
        return row
    }

    private fun toggleReminderDone(r: Reminder, makeDone: Boolean) {
        Prefs.setDone(this, r.id, makeDone)
        if (makeDone) {
            AlarmScheduler.cancelSnoozeById(this, r.id)
            getSystemService(NotificationManager::class.java).cancel(r.id)
        }
        animateId = r.id
        render()
    }

    private fun toggleReminderEnabled(r: Reminder) {
        val nowOn = !Prefs.isEnabled(this, r.id)
        Prefs.setEnabled(this, r.id, nowOn)
        if (nowOn) AlarmScheduler.schedule(this, r) else AlarmScheduler.cancelById(this, r.id)
        Toast.makeText(
            this,
            if (nowOn) "Erinnerung ${r.timeLabel} eingeschaltet" else "Erinnerung ${r.timeLabel} stumm",
            Toast.LENGTH_SHORT
        ).show()
        render()
    }

    private fun snoozeReminder(r: Reminder, minutes: Int) {
        AlarmScheduler.scheduleSnooze(this, r, minutes)
        Prefs.addLog(this, "⏰", "${r.title} um $minutes Min. verschoben")
        Toast.makeText(this, "Erinnere nochmal in $minutes Min.", Toast.LENGTH_SHORT).show()
        render()
    }

    private fun warnings(): View? {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        if (!Notifier.hasPermission(this)) {
            items += "⚠️  Benachrichtigungen erlauben" to { openNotificationSettings() }
        }
        if (Build.VERSION.SDK_INT >= 31 &&
            !getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        ) {
            items += "⏰  Exakte Alarme erlauben" to {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        if (!getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
            items += "🔋  Akku-Optimierung ausschalten (empfohlen)" to {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            }
        }
        if (items.isEmpty()) return null

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = cardBox(col(R.color.warn_bg), alpha(col(R.color.warn_text), 0x35), 20f)
        }
        box.addView(tv("Damit die Erinnerungen pünktlich kommen, einfach antippen:", 12.5f, col(R.color.warn_text)).apply {
            setPadding(0, 0, 0, dp(4))
        })
        items.forEach { (label, action) ->
            box.addView(tv(label, 14.5f, col(R.color.warn_text), bold = true).apply {
                setPadding(0, dp(7), 0, dp(7))
                background = ripple(col(R.color.warn_text), dpf(8f))
                setOnClickListener { action() }
            })
        }
        return box
    }

    // =========================================================================
    // TAB 2: HUND & TIMER (Gassi-/Spiel-Timer + Pinnwand + Steckbrief)
    // =========================================================================
    private fun renderDogAndTimerTab() {
        content.addView(tv("Hund & Familie", 24f, col(R.color.text), bold = true, serif = true).apply {
            setPadding(dp(4), dp(4), 0, dp(2))
        })
        content.addView(tv("Gassi-Timer, gemeinsame Notizen und Steckbrief", 13.5f, col(R.color.subtext)).apply {
            setPadding(dp(4), 0, 0, dp(14))
        })

        content.addView(timerCard(), lp(14))
        content.addView(pinboardCard(), lp(14))
        content.addView(dogProfileCard(), lp(10))
    }

    private fun timerCard(): View {
        val running = Prefs.timerRunning(this)
        val targetMin = Prefs.timerTargetMinutes(this)
        val label = Prefs.timerLabel(this)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = cardBox()
            elevation = dpf(1.5f)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(tv("⏱️ Gassi- & Spiel-Timer", 17f, col(R.color.text), bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(tv(if (running) "Läuft" else "Bereit", 12f,
            if (running) col(R.color.sage) else col(R.color.subtext), bold = true).apply {
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dpf(12f)
                setColor(if (running) alpha(col(R.color.sage), 0x26) else col(R.color.chip))
            }
        })
        card.addView(headerRow, lp(12))

        // Preset-Auswahl
        val presetScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val presets = listOf(
            Pair(0, "Freie Stoppuhr"),
            Pair(10, "10 Min. Spielzeit"),
            Pair(20, "20 Min. Runde"),
            Pair(30, "30 Min. Gassi")
        )
        presets.forEachIndexed { i, (mins, presetLabel) ->
            val selected = targetMin == mins && (label == presetLabel || (mins == 0 && label == "Spaziergang"))
            val chip = tv(presetLabel, 12.5f, if (selected) Color.WHITE else col(R.color.text), bold = selected).apply {
                setPadding(dp(12), dp(7), dp(12), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dpf(16f)
                    setColor(if (selected) col(R.color.accent) else col(R.color.bg_soft))
                }
                foreground = ripple(col(R.color.accent), dpf(16f))
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    Prefs.setTimerPreset(this@MainActivity, mins, if (mins == 0) "Spaziergang" else presetLabel)
                    render()
                }
            }
            presetRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { if (i > 0) marginStart = dp(8) })
        }
        presetScroll.addView(presetRow)
        card.addView(presetScroll, lp(16))

        // Runder Timer-Ring
        val ringFrame = FrameLayout(this)
        val ring = ProgressRing(this).apply {
            trackColor = col(R.color.bg_soft)
            ringColor = if (targetMin == 10) col(R.color.honey) else col(R.color.sage)
        }
        timerRingView = ring
        ringFrame.addView(ring, FrameLayout.LayoutParams(dp(168), dp(168), Gravity.CENTER))

        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val tText = tv("00:00", 30f, col(R.color.text), bold = true).apply {
            gravity = Gravity.CENTER
        }
        val sText = tv(label, 12f, col(R.color.subtext)).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, 0)
        }
        timerTimeText = tText
        timerSubText = sText
        centerCol.addView(tText)
        centerCol.addView(sText)
        ringFrame.addView(centerCol, FrameLayout.LayoutParams(dp(140), dp(140), Gravity.CENTER))
        card.addView(ringFrame, LinearLayout.LayoutParams(dp(168), dp(168)).apply { bottomMargin = dp(16) })

        updateTimerVisuals()

        // Steuer-Buttons
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val startPause = tv(if (running) "⏸ Pause" else "▶ Start", 14f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(11), dp(22), dp(11))
            background = GradientDrawable().apply {
                cornerRadius = dpf(20f)
                setColor(if (running) col(R.color.terracotta) else col(R.color.sage))
            }
            foreground = ripple(Color.WHITE, dpf(20f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                if (Prefs.timerRunning(this@MainActivity)) {
                    Prefs.pauseTimer(this@MainActivity)
                } else {
                    Prefs.startTimer(this@MainActivity, targetMin, label)
                }
                render()
            }
        }
        btnRow.addView(startPause)

        val saveBtn = tv("💾 Loggen", 13.5f, col(R.color.text), bold = true).apply {
            setPadding(dp(15), dp(11), dp(15), dp(11))
            background = cardBox(col(R.color.bg_soft), col(R.color.outline), 20f)
            foreground = ripple(col(R.color.accent), dpf(20f))
            setOnClickListener {
                val secs = (Prefs.elapsedTimerMs(this@MainActivity) / 1000L).toInt()
                if (secs < 10) {
                    Toast.makeText(this@MainActivity, "Timer erst kurz laufen lassen", Toast.LENGTH_SHORT).show()
                } else {
                    val mins = (secs + 30) / 60
                    val dur = if (mins < 1) "$secs Sek." else "$mins Min."
                    Prefs.addLog(this@MainActivity, "⏱️", "$label: $dur")
                    Prefs.resetTimer(this@MainActivity)
                    Toast.makeText(this@MainActivity, "Im Protokoll gespeichert ($dur)", Toast.LENGTH_SHORT).show()
                    render()
                }
            }
        }
        btnRow.addView(saveBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })

        val resetBtn = tv("↺", 16f, col(R.color.subtext), bold = true).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = cardBox(col(R.color.card), col(R.color.outline), 20f)
            foreground = ripple(col(R.color.subtext), dpf(20f))
            setOnClickListener {
                Prefs.resetTimer(this@MainActivity)
                render()
            }
        }
        btnRow.addView(resetBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })

        card.addView(btnRow)
        return card
    }

    private fun updateTimerVisuals() {
        val elapsedMs = Prefs.elapsedTimerMs(this)
        val totalSec = (elapsedMs / 1000L).toInt()
        val targetMin = Prefs.timerTargetMinutes(this)
        val label = Prefs.timerLabel(this)

        if (targetMin > 0) {
            val targetSec = targetMin * 60
            val rem = (targetSec - totalSec).coerceAtLeast(0)
            val m = rem / 60
            val s = rem % 60
            timerTimeText?.text = String.format(Locale.GERMANY, "%02d:%02d", m, s)
            timerSubText?.text = if (rem == 0 && totalSec >= targetSec) "Geschafft! 🎉" else label
            timerRingView?.progress = (totalSec.toFloat() / targetSec.toFloat()).coerceIn(0f, 1f)
        } else {
            val m = totalSec / 60
            val s = totalSec % 60
            timerTimeText?.text = String.format(Locale.GERMANY, "%02d:%02d", m, s)
            timerSubText?.text = label
            timerRingView?.progress = ((totalSec % 60) / 60f)
        }
    }

    private fun restartTimerTickerIfNeeded() {
        handler.removeCallbacks(timerTicker)
        if (currentTab == 1 && Prefs.timerRunning(this)) {
            handler.postDelayed(timerTicker, 500L)
        }
    }

    private fun pinboardCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        card.addView(tv("📌 Familien-Pinnwand", 17f, col(R.color.text), bold = true))
        card.addView(tv("Futter, Medikamente, Zeckenschutz oder kurze Infos für alle", 12.5f, col(R.color.subtext)).apply {
            setPadding(0, dp(2), 0, dp(12))
        })

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val input = EditText(this).apply {
            hint = "Neue Notiz (z. B. Futter reicht bis Fr.)"
            setHintTextColor(col(R.color.subtext))
            setTextColor(col(R.color.text))
            textSize = 14f
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
            setSingleLine(true)
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val addBtn = tv("+", 20f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(6), dp(16), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(col(R.color.accent))
            }
            foreground = ripple(Color.WHITE, dpf(14f))
            setOnClickListener {
                val txt = input.text.toString().trim()
                if (txt.isNotEmpty()) {
                    Prefs.addNote(this@MainActivity, txt)
                    render()
                }
            }
        }
        inputRow.addView(addBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        card.addView(inputRow, lp(12))

        val notes = Prefs.getNotes(this)
        if (notes.isEmpty()) {
            card.addView(tv("Noch keine Notizen angepinnt.", 13f, col(R.color.subtext)).apply {
                setPadding(dp(4), dp(4), 0, dp(2))
            })
        } else {
            notes.forEach { note ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(9), dp(8), dp(9))
                    background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
                    setOnClickListener {
                        Prefs.toggleNote(this@MainActivity, note.id)
                        render()
                    }
                }
                row.addView(tv(if (note.done) "☑" else "☐", 17f, if (note.done) col(R.color.sage) else col(R.color.accent)).apply {
                    setPadding(0, 0, dp(10), 0)
                })
                val txtCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val noteTv = tv(note.text, 14f, col(R.color.text), bold = !note.done)
                if (note.done) {
                    noteTv.paintFlags = noteTv.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                    noteTv.alpha = 0.55f
                }
                txtCol.addView(noteTv)
                if (note.createdDate.isNotEmpty()) {
                    txtCol.addView(tv(note.createdDate, 11f, col(R.color.subtext)))
                }
                row.addView(txtCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

                val del = tv("✕", 14f, col(R.color.subtext), bold = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    setOnClickListener {
                        Prefs.deleteNote(this@MainActivity, note.id)
                        render()
                    }
                }
                row.addView(del)
                card.addView(row, lp(8))
            }
        }
        return card
    }

    private fun dogProfileCard(): View {
        val dog = Prefs.getDogProfile(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(tv("🐶 Dackel-Steckbrief", 17f, col(R.color.text), bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(tv("Bearbeiten", 12.5f, col(R.color.accent), bold = true).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dpf(12f)
                setColor(col(R.color.accent_soft))
            }
            foreground = ripple(col(R.color.accent), dpf(12f))
            setOnClickListener { showDogProfileDialog() }
        })
        card.addView(top, lp(10))

        card.addView(tv("Name: ${dog.name}", 14.5f, col(R.color.text), bold = true))
        val weightTxt = if (dog.weight.isNotEmpty()) "Gewicht: ${dog.weight}" else "Gewicht: noch nicht hinterlegt"
        card.addView(tv(weightTxt, 13.5f, col(R.color.subtext)).apply { setPadding(0, dp(4), 0, 0) })
        val infoTxt = if (dog.info.isNotEmpty()) "Infos / Tierarzt: ${dog.info}" else "Infos / Tierarzt: antippen zum Ergänzen"
        card.addView(tv(infoTxt, 13.5f, col(R.color.subtext)).apply { setPadding(0, dp(4), 0, 0) })
        return card
    }

    // =========================================================================
    // TAB 3: VERLAUF & EINSTELLUNGEN
    // =========================================================================
    private fun renderHistoryAndSettingsTab() {
        content.addView(tv("Verlauf & Einstellungen", 24f, col(R.color.text), bold = true, serif = true).apply {
            setPadding(dp(4), dp(4), 0, dp(2))
        })
        content.addView(tv("Wochenüberblick, Tagesprotokoll und App-Werkzeuge", 13.5f, col(R.color.subtext)).apply {
            setPadding(dp(4), 0, 0, dp(14))
        })

        // 7-Tage-Chart Karte
        val stats = Prefs.last7Days(this)
        val streak = Prefs.currentStreak(this)
        val weekCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        val weekTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weekTop.addView(tv("📅 Letzte 7 Tage", 17f, col(R.color.text), bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        weekTop.addView(tv(
            if (streak > 0) "🔥 $streak Tage im Takt" else "🐾 Starte deine Serie",
            12f, col(R.color.accent), bold = true
        ).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(col(R.color.accent_soft))
            }
        })
        weekCard.addView(weekTop, lp(10))

        val chart = WeekChartView(this).apply {
            this.stats = stats
            trackColor = col(R.color.bg_soft)
            sageColor = col(R.color.sage)
            caramelColor = col(R.color.header_start)
            textColor = col(R.color.text)
            subtextColor = col(R.color.subtext)
        }
        weekCard.addView(chart, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(156)
        ))
        content.addView(weekCard, lp(14))

        // Heutiges Protokoll
        val logCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        val logTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        logTop.addView(tv("📝 Heutiges Protokoll", 17f, col(R.color.text), bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        logTop.addView(tv("📤 Teilen", 12.5f, col(R.color.accent), bold = true).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dpf(12f)
                setColor(col(R.color.accent_soft))
            }
            foreground = ripple(col(R.color.accent), dpf(12f))
            setOnClickListener { shareFamilyUpdate() }
        })
        logCard.addView(logTop, lp(10))

        val logs = Prefs.getTodayLog(this)
        if (logs.isEmpty()) {
            logCard.addView(tv("Heute wurden noch keine Aktivitäten protokolliert.", 13.5f, col(R.color.subtext)))
        } else {
            logs.take(15).forEach { entry ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(5), 0, dp(5))
                }
                row.addView(tv(entry.time, 12.5f, col(R.color.subtext), bold = true).apply {
                    setPadding(0, 0, dp(10), 0)
                })
                row.addView(tv(entry.emoji, 15f, col(R.color.text)).apply {
                    setPadding(0, 0, dp(8), 0)
                })
                row.addView(tv(entry.text, 13.5f, col(R.color.text)),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                logCard.addView(row)
            }
        }
        content.addView(logCard, lp(14))

        // Einstellungen & Werkzeuge
        val settingsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        settingsCard.addView(tv("⚙️ Werkzeuge & Einstellungen", 17f, col(R.color.text), bold = true), lp(10))

        settingsCard.addView(actionRow("🔔", "Test-Benachrichtigung senden", "Prüft Ton, Vibration und Buttons") {
            Notifier.show(
                this,
                Reminder(999, 0, 0, "Test-Erinnerung", "So melden sich deine Dackel-Termine!", "🐾", Schedule.CARAMEL),
                withActions = false
            )
            Toast.makeText(this, "Test-Benachrichtigung gesendet", Toast.LENGTH_SHORT).show()
        }, lp(8))

        settingsCard.addView(actionRow("⚙️", "System-Benachrichtigungen", "Ton und Kanal in Android anpassen") {
            openNotificationSettings()
        }, lp(8))

        settingsCard.addView(actionRow("🔄", "Heutige Haken zurücksetzen", "Setzt alle heutigen Erledigungen auf offen") {
            AlertDialog.Builder(this)
                .setTitle("Heutige Haken zurücksetzen?")
                .setMessage("Alle heutigen Häkchen werden wieder geöffnet.")
                .setPositiveButton("Zurücksetzen") { _, _ ->
                    Prefs.resetTodayDone(this)
                    render()
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        }, lp(8))

        settingsCard.addView(actionRow("📋", "Standardplan wiederherstellen", "Lädt die 8 Standardtermine (ohne 15:00)") {
            AlertDialog.Builder(this)
                .setTitle("Standardplan wiederherstellen?")
                .setMessage("Deine eigenen Terminänderungen werden durch den Standardplan ersetzt.")
                .setPositiveButton("Wiederherstellen") { _, _ ->
                    Prefs.resetDefaultSchedule(this)
                    Toast.makeText(this, "Standardplan wiederhergestellt", Toast.LENGTH_SHORT).show()
                    render()
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        })

        content.addView(settingsCard, lp(8))
    }

    private fun actionRow(emoji: String, title: String, subtitle: String, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = cardBox(col(R.color.bg), col(R.color.outline), 15f)
            foreground = ripple(col(R.color.accent), dpf(15f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
        }
        row.addView(tv(emoji, 18f, col(R.color.text)).apply { setPadding(0, 0, dp(12), 0) })
        val colBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        colBox.addView(tv(title, 14.5f, col(R.color.text), bold = true))
        colBox.addView(tv(subtitle, 12f, col(R.color.subtext)))
        row.addView(colBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(tv("›", 20f, col(R.color.subtext)))
        return row
    }

    // =========================================================================
    // DIALOGE (Aktionsmenü, Termin bearbeiten/erstellen, Steckbrief)
    // =========================================================================
    private fun showReminderActionsDialog(r: Reminder, done: Boolean) {
        val enabled = Prefs.isEnabled(this, r.id)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dpf(24f)
                setColor(col(R.color.card))
            }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(tv(r.emoji, 24f, col(R.color.text)).apply { setPadding(0, 0, dp(10), 0) })
        val hCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        hCol.addView(tv(r.title, 18f, col(R.color.text), bold = true))
        hCol.addView(tv("${r.timeLabel} Uhr" + if (r.note.isNotEmpty()) " · ${r.note}" else "", 13f, col(R.color.subtext)))
        header.addView(hCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        container.addView(header, lp(14))

        val dialog = AlertDialog.Builder(this).setView(container).create()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })

        fun addOption(icon: String, label: String, textColor: Int = col(R.color.text), onTap: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
                foreground = ripple(col(R.color.accent), dpf(14f))
                setOnClickListener {
                    dialog.dismiss()
                    onTap()
                }
            }
            row.addView(tv(icon, 16f, textColor).apply { setPadding(0, 0, dp(10), 0) })
            row.addView(tv(label, 14.5f, textColor, bold = true))
            container.addView(row, lp(8))
        }

        addOption(if (done) "↩️" else "✅", if (done) "Wieder als offen markieren" else "Als erledigt abhaken") {
            toggleReminderDone(r, !done)
        }

        // Schnelle Schlummer-Leiste (+15 / +30 / +60 Min.)
        val snoozeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf(15 to "+15 Min.", 30 to "+30 Min.", 60 to "+1 Std.").forEachIndexed { idx, (mins, lbl) ->
            val btn = tv("⏰ $lbl", 12.5f, col(R.color.text), bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), dp(10))
                background = cardBox(col(R.color.accent_soft), col(R.color.outline), 14f)
                foreground = ripple(col(R.color.accent), dpf(14f))
                setOnClickListener {
                    dialog.dismiss()
                    snoozeReminder(r, mins)
                }
            }
            snoozeRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) marginStart = dp(6)
            })
        }
        container.addView(snoozeRow, lp(8))

        addOption("✏️", "Uhrzeit & Details bearbeiten") {
            showEditReminderDialog(r)
        }

        addOption(if (enabled) "🔕" else "🔔", if (enabled) "Erinnerung stummschalten" else "Erinnerung wieder einschalten") {
            toggleReminderEnabled(r)
        }

        addOption("🗑️", "Termin löschen", col(R.color.danger)) {
            AlertDialog.Builder(this)
                .setTitle("Termin löschen?")
                .setMessage("„${r.title}“ (${r.timeLabel}) wird dauerhaft aus dem Tagesplan entfernt.")
                .setPositiveButton("Löschen") { _, _ ->
                    Prefs.deleteReminder(this, r.id)
                    render()
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        }

        dialog.show()
    }

    private fun showEditReminderDialog(existing: Reminder?) {
        var selHour = existing?.hour ?: 12
        var selMin = existing?.minute ?: 0
        var selEmoji = existing?.emoji ?: "🐾"
        var selColor = existing?.color ?: Schedule.CARAMEL

        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dpf(24f)
                setColor(col(R.color.card))
            }
        }
        scroll.addView(box)

        box.addView(tv(if (existing == null) "Neuer Termin" else "Termin bearbeiten", 20f, col(R.color.text), bold = true, serif = true), lp(14))

        // Uhrzeit-Button
        val timeBtn = tv(
            "🕒 Uhrzeit: ${String.format(Locale.GERMANY, "%02d:%02d", selHour, selMin)} Uhr  (antippen)",
            15f, col(R.color.text), bold = true
        ).apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = cardBox(col(R.color.accent_soft), col(R.color.outline), 14f)
            setOnClickListener {
                TimePickerDialog(this@MainActivity, { _, h, m ->
                    selHour = h
                    selMin = m
                    text = "🕒 Uhrzeit: ${String.format(Locale.GERMANY, "%02d:%02d", selHour, selMin)} Uhr  (antippen)"
                }, selHour, selMin, true).show()
            }
        }
        box.addView(timeBtn, lp(12))

        // Titel
        box.addView(tv("TITEL", 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(4)) })
        val titleInput = EditText(this).apply {
            setText(existing?.title ?: "")
            hint = "z. B. Abendrunde, Medikament, Spielen"
            setHintTextColor(col(R.color.subtext))
            setTextColor(col(R.color.text))
            textSize = 15f
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
            setSingleLine(true)
        }
        box.addView(titleInput, lp(12))

        // Notiz
        box.addView(tv("KURZE NOTIZ (OPTIONAL)", 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(4)) })
        val noteInput = EditText(this).apply {
            setText(existing?.note ?: "")
            hint = "z. B. 20 Min. oder mit Intelligenzspiel"
            setHintTextColor(col(R.color.subtext))
            setTextColor(col(R.color.text))
            textSize = 14f
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
            setSingleLine(true)
        }
        box.addView(noteInput, lp(14))

        // Emoji-Auswahl
        box.addView(tv("SYMBOL", 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(6)) })
        val emojiViews = mutableListOf<Pair<String, TextView>>()
        val emojiScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val emojiRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun refreshEmojiSelection() {
            emojiViews.forEach { (e, v) ->
                v.background = GradientDrawable().apply {
                    cornerRadius = dpf(14f)
                    setColor(if (e == selEmoji) col(R.color.accent_soft) else col(R.color.bg))
                    setStroke(if (e == selEmoji) dp(2) else dp(1), if (e == selEmoji) selColor else col(R.color.outline))
                }
            }
        }
        Schedule.emojiChoices.forEach { e ->
            val v = tv(e, 20f, col(R.color.text)).apply {
                gravity = Gravity.CENTER
                setOnClickListener {
                    selEmoji = e
                    refreshEmojiSelection()
                }
            }
            emojiViews += e to v
            emojiRow.addView(v, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(6) })
        }
        emojiScroll.addView(emojiRow)
        box.addView(emojiScroll, lp(14))

        // Farb-Auswahl
        box.addView(tv("FARBE", 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(6)) })
        val colorViews = mutableListOf<Pair<Int, View>>()
        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun refreshColorSelection() {
            colorViews.forEach { (c, v) ->
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    if (c == selColor) setStroke(dp(3), col(R.color.text))
                }
            }
            refreshEmojiSelection()
        }
        Schedule.palette.forEach { (_, c) ->
            val dot = View(this).apply {
                setOnClickListener {
                    selColor = c
                    refreshColorSelection()
                }
            }
            colorViews += c to dot
            colorRow.addView(dot, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(9) })
        }
        refreshColorSelection()
        box.addView(colorRow, lp(18))

        val dialog = AlertDialog.Builder(this).setView(scroll).create()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancelBtn = tv("Abbrechen", 14f, col(R.color.subtext), bold = true).apply {
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { dialog.dismiss() }
        }
        val saveBtn = tv("Speichern", 14.5f, Color.WHITE, bold = true).apply {
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(col(R.color.accent))
            }
            setOnClickListener {
                val cleanTitle = titleInput.text.toString().trim()
                if (cleanTitle.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Bitte einen Titel eingeben", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val cleanNote = noteInput.text.toString().trim()
                val newReminder = Reminder(
                    id = existing?.id ?: Prefs.nextReminderId(this@MainActivity),
                    hour = selHour,
                    minute = selMin,
                    title = cleanTitle,
                    text = if (cleanNote.isNotEmpty()) "$cleanTitle ($cleanNote)" else "Zeit für: $cleanTitle",
                    emoji = selEmoji,
                    color = selColor,
                    note = cleanNote
                )
                Prefs.upsertReminder(this@MainActivity, newReminder)
                dialog.dismiss()
                render()
            }
        }
        btnRow.addView(cancelBtn)
        btnRow.addView(saveBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        box.addView(btnRow)

        dialog.show()
    }

    private fun showDogProfileDialog() {
        val current = Prefs.getDogProfile(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dpf(24f)
                setColor(col(R.color.card))
            }
        }
        box.addView(tv("Dackel-Steckbrief", 20f, col(R.color.text), bold = true, serif = true), lp(14))

        fun field(label: String, value: String, hintText: String, multiLine: Boolean = false): EditText {
            box.addView(tv(label, 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(4)) })
            return EditText(this).apply {
                setText(value)
                hint = hintText
                setHintTextColor(col(R.color.subtext))
                setTextColor(col(R.color.text))
                textSize = 14.5f
                setPadding(dp(13), dp(10), dp(13), dp(10))
                background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
                if (multiLine) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    minLines = 2
                } else {
                    setSingleLine(true)
                }
            }.also { box.addView(it, lp(12)) }
        }

        val nameIn = field("NAME DES HUNDES", if (current.name == "Unser Dackel") "" else current.name, "z. B. Lilo")
        val weightIn = field("GEWICHT", current.weight, "z. B. 7,8 kg")
        val infoIn = field("TIERARZT & BESONDERHEITEN", current.info, "z. B. Praxis Dr. ..., Futtermenge, Allergien", multiLine = true)

        val dialog = AlertDialog.Builder(this).setView(box).create()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        btnRow.addView(tv("Abbrechen", 14f, col(R.color.subtext), bold = true).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { dialog.dismiss() }
        })
        btnRow.addView(tv("Speichern", 14.5f, Color.WHITE, bold = true).apply {
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(col(R.color.accent))
            }
            setOnClickListener {
                Prefs.saveDogProfile(
                    this@MainActivity,
                    DogProfile(nameIn.text.toString(), weightIn.text.toString(), infoIn.text.toString())
                )
                dialog.dismiss()
                render()
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        box.addView(btnRow)
        dialog.show()
    }

    // =========================================================================
    // TEILEN & SYSTEM-HELFER
    // =========================================================================
    private fun shareFamilyUpdate() {
        val dog = Prefs.getDogProfile(this)
        val reminders = Prefs.getReminders(this)
        val doneMap = Prefs.doneTodayMap(this)
        val doneList = reminders.filter { it.id in doneMap }
        val openList = reminders.filter { it.id !in doneMap }
        val date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d. MMM", Locale.GERMAN))

        val pee = Prefs.getTracker(this, "pee")
        val poop = Prefs.getTracker(this, "poop")
        val treat = Prefs.getTracker(this, "treat")
        val water = Prefs.getTracker(this, "water")

        val text = buildString {
            appendLine("🐾 ${dog.name} Update ($date)")
            appendLine("✅ Erledigt: ${doneList.size}/${reminders.size}")
            if (doneList.isNotEmpty()) {
                val details = doneList.joinToString(", ") { r ->
                    val t = doneMap[r.id]?.takeIf { it.isNotEmpty() }
                    if (t != null) "${r.title} ($t)" else r.title
                }
                appendLine("   $details")
            }
            if (openList.isNotEmpty()) {
                val next = openList.first()
                appendLine("⏳ Als Nächstes: ${next.timeLabel} ${next.title}")
            }
            append("💧 Pipi: ${pee.count}×")
            if (pee.lastTime.isNotEmpty()) append(" (${pee.lastTime})")
            append(" · 💩 Häufchen: ${poop.count}×")
            if (poop.lastTime.isNotEmpty()) append(" (${poop.lastTime})")
            append(" · 🦴 Leckerlis: ${treat.count}×")
            if (water.count > 0) append(" · 🥣 Wasser: ${water.lastTime}")
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(shareIntent, "Familien-Update teilen"))
    }

    private fun openNotificationSettings() {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        )
    }
}package de.tagesplan.app

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var content: LinearLayout
    private lateinit var navBar: LinearLayout
    private lateinit var fabAdd: TextView

    private var currentTab = 0 // 0 = Heute, 1 = Hund & Timer, 2 = Verlauf
    private var lastProgress = 0f
    private var animateId = -1

    private var tailAnimator: ValueAnimator? = null
    private var timerTimeText: TextView? = null
    private var timerSubText: TextView? = null
    private var timerRingView: ProgressRing? = null

    private val handler = Handler(Looper.getMainLooper())

    private val minuteTicker = object : Runnable {
        override fun run() {
            if (currentTab == 0) render()
            handler.postDelayed(this, 60_000L)
        }
    }

    private val timerTicker = object : Runnable {
        override fun run() {
            if (currentTab == 1 && Prefs.timerRunning(this@MainActivity)) {
                updateTimerVisuals()
                handler.postDelayed(this, 500L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.ensureInitialized(this)
        Notifier.createChannel(this)
        if (!Notifier.hasPermission(this) && Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(col(R.color.bg))
        }

        val bodyFrame = FrameLayout(this)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(96))
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(col(R.color.bg))
            addView(content)
        }
        bodyFrame.addView(scroll, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))

        // Schwebender "+ Termin"-Button für Tab 1
        fabAdd = tv("+ Termin", 14.5f, Color.WHITE, true).apply {
            setPadding(dp(20), dp(13), dp(20), dp(13))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(col(R.color.header_start), col(R.color.header_end))
            ).apply { cornerRadius = dpf(26f) }
            foreground = ripple(Color.WHITE, dpf(26f))
            elevation = dpf(6f)
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                showEditReminderDialog(null)
            }
        }
        bodyFrame.addView(fabAdd, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            marginEnd = dp(18)
            bottomMargin = dp(16)
        })

        root.addView(bodyFrame, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        // Trennlinie & warme Beige-Navigationsleiste
        val divider = View(this).apply { setBackgroundColor(col(R.color.outline)) }
        root.addView(divider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)))

        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(col(R.color.nav_bg))
            setPadding(dp(12), dp(8), dp(12), dp(10))
        }
        root.addView(navBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        AlarmScheduler.scheduleAll(this)
        render()
        handler.removeCallbacks(minuteTicker)
        handler.postDelayed(minuteTicker, 60_000L)
        restartTimerTickerIfNeeded()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(minuteTicker)
        handler.removeCallbacks(timerTicker)
        tailAnimator?.cancel()
        tailAnimator = null
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    // ---------- Design-Helfer ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float) = v * resources.displayMetrics.density
    private fun col(id: Int) = getColor(id)
    private fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)

    private fun tv(
        text: String,
        size: Float,
        color: Int,
        bold: Boolean = false,
        serif: Boolean = false
    ) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        typeface = when {
            serif && bold -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            serif -> Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            bold -> Typeface.create("sans-serif-medium", Typeface.BOLD)
            else -> Typeface.create("sans-serif", Typeface.NORMAL)
        }
    }

    private fun lp(bottom: Int = 0) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(bottom) }

    private fun ripple(color: Int, radius: Float): RippleDrawable {
        val mask = GradientDrawable().apply { cornerRadius = radius; setColor(Color.WHITE) }
        return RippleDrawable(ColorStateList.valueOf(alpha(color, 0x30)), null, mask)
    }

    private fun cardBox(bgColor: Int = col(R.color.card), strokeColor: Int = col(R.color.outline), radiusDp: Float = 22f): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dpf(radiusDp)
            setColor(bgColor)
            setStroke(dp(1), strokeColor)
        }
    }

    private fun sectionTitle(label: String): TextView =
        tv(label.uppercase(Locale.GERMANY), 11.5f, col(R.color.subtext), bold = true).apply {
            letterSpacing = 0.14f
            setPadding(dp(6), dp(14), dp(6), dp(8))
        }

    // ---------- Navigation ----------
    private fun renderNavBar() {
        navBar.removeAllViews()
        val tabs = listOf(
            Triple(0, "🐾", "Heute"),
            Triple(1, "⏱️", "Hund & Timer"),
            Triple(2, "📊", "Verlauf")
        )
        tabs.forEach { (idx, emoji, label) ->
            val selected = currentTab == idx
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = GradientDrawable().apply {
                    cornerRadius = dpf(20f)
                    setColor(if (selected) col(R.color.accent_soft) else Color.TRANSPARENT)
                }
                foreground = ripple(col(R.color.accent), dpf(20f))
                setOnClickListener {
                    if (currentTab != idx) {
                        it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        currentTab = idx
                        render()
                    }
                }
            }
            item.addView(tv(emoji, 15f, col(R.color.text)))
            item.addView(tv(label, 13f, if (selected) col(R.color.text) else col(R.color.subtext), bold = selected).apply {
                setPadding(dp(5), 0, 0, 0)
            })
            navBar.addView(item, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            })
        }
    }

    // ---------- Haupt-Render ----------
    private fun render() {
        tailAnimator?.cancel()
        tailAnimator = null
        timerTimeText = null
        timerSubText = null
        timerRingView = null

        renderNavBar()
        fabAdd.visibility = if (currentTab == 0) View.VISIBLE else View.GONE
        content.setPadding(dp(16), dp(12), dp(16), if (currentTab == 0) dp(94) else dp(28))
        content.removeAllViews()

        when (currentTab) {
            0 -> renderTodayTab()
            1 -> renderDogAndTimerTab()
            2 -> renderHistoryAndSettingsTab()
        }
        animateId = -1
        restartTimerTickerIfNeeded()
    }

    // =========================================================================
    // TAB 1: HEUTE (Tagesplan + Dackel-Header + Schnell-Tracker)
    // =========================================================================
    private fun renderTodayTab() {
        val reminders = Prefs.getReminders(this)
        val validIds = reminders.map { it.id }.toSet()
        val doneMap = Prefs.doneTodayMap(this).filterKeys { it in validIds }
        val doneIds = doneMap.keys
        val now = LocalTime.now()
        val nowMin = now.hour * 60 + now.minute
        val next = reminders.firstOrNull { it.id !in doneIds && it.minuteOfDay >= nowMin - 15 }

        content.addView(heroHeader(doneIds.size, reminders.size), lp(12))
        next?.let { content.addView(nextSpotlightCard(it, nowMin), lp(12)) }
        content.addView(quickTrackerRow(), lp(10))
        warnings()?.let { content.addView(it, lp(10)) }

        if (reminders.isEmpty()) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(20), dp(28), dp(20), dp(28))
                background = cardBox()
            }
            empty.addView(tv("🐾 Noch keine Termine geplant", 16f, col(R.color.text), true))
            empty.addView(tv("Tippe unten rechts auf + Termin, um deinen Dackel-Alltag anzulegen.", 13.5f, col(R.color.subtext)).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            })
            content.addView(empty, lp(12))
        } else {
            var lastSection = ""
            reminders.forEach { r ->
                val sec = when {
                    r.hour < 12 -> "Vormittag"
                    r.hour < 17 -> "Nachmittag"
                    else -> "Abend"
                }
                if (sec != lastSection) {
                    content.addView(sectionTitle(sec))
                    lastSection = sec
                }
                content.addView(
                    reminderCard(
                        r = r,
                        done = r.id in doneIds,
                        doneTime = doneMap[r.id]?.takeIf { it.isNotEmpty() },
                        isNext = r == next,
                        past = r.minuteOfDay < nowMin
                    ),
                    lp(10)
                )
            }
        }

        content.addView(
            tv(
                "Kreis antippen = direkt abhaken · Karte antippen = schlummern & bearbeiten\nHaken und Schnell-Tracker starten um Mitternacht frisch",
                12f, col(R.color.subtext)
            ).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(14), dp(8), dp(8))
            }
        )
    }

    private fun heroHeader(done: Int, total: Int): View {
        val dog = Prefs.getDogProfile(this)
        val allDone = total > 0 && done == total

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(18), dp(16))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(col(R.color.header_start), col(R.color.header_mid), col(R.color.header_end))
            ).apply { cornerRadius = dpf(28f) }
            elevation = dpf(4f)
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val hour = LocalTime.now().hour
        val greeting = when {
            hour < 11 -> "Guten Morgen ☀️"
            hour < 18 -> "Schönen Tag 🌤️"
            else -> "Gemütlichen Abend 🌙"
        }
        val date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN))
        val cream = 0xFFFFFBF4.toInt()
        val softCream = 0xE2FFF5E4.toInt()

        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(tv(greeting, 13f, softCream, bold = true))
        textCol.addView(tv(getString(R.string.app_name), 27f, cream, bold = true, serif = true).apply {
            setPadding(0, dp(2), 0, dp(2))
        })
        val subtitle = if (dog.name != "Unser Dackel" && dog.name.isNotBlank()) {
            "🐾 ${dog.name} · $date"
        } else {
            date
        }
        textCol.addView(tv(subtitle, 13f, softCream))

        val pct = if (total == 0) 0 else (100 * done / total)
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val statusPill = tv(
            if (allDone) "Alles geschafft 🎉" else "$done von $total · $pct%",
            12.5f, cream, bold = true
        ).apply {
            setPadding(dp(11), dp(5), dp(11), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(0x33FFF8EE)
            }
        }
        statusRow.addView(statusPill)

        val shareBtn = tv("📤 Teilen", 12f, cream, bold = true).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(0x26FFF8EE)
            }
            foreground = ripple(Color.WHITE, dpf(14f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                shareFamilyUpdate()
            }
        }
        statusRow.addView(shareBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        textCol.addView(statusRow)

        topRow.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val dackel = DackelIllustrationView(this).apply {
            celebrate = allDone
            contentDescription = "Dackel Illustration"
        }
        topRow.addView(dackel, LinearLayout.LayoutParams(dp(98), dp(90)))

        tailAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (allDone) 1200L else 2200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { dackel.tailPhase = it.animatedValue as Float }
            start()
        }

        box.addView(topRow)

        // Dackel-Fortschrittspfad unten im Header
        val track = DackelProgressTrackView(this)
        val target = if (total == 0) 0f else done.toFloat() / total
        track.progress = lastProgress
        if (target != lastProgress) {
            ValueAnimator.ofFloat(lastProgress, target).apply {
                duration = 550
                interpolator = DecelerateInterpolator()
                addUpdateListener { track.progress = it.animatedValue as Float }
                start()
            }
        }
        lastProgress = target
        box.addView(track, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(22)
        ).apply { topMargin = dp(10) })

        return box
    }

    private fun nextSpotlightCard(next: Reminder, nowMin: Int): View {
        val diff = next.minuteOfDay - nowMin
        val countdown = when {
            diff <= 0 -> "Jetzt fällig"
            diff < 60 -> "in $diff Min."
            else -> {
                val h = diff / 60
                val m = diff % 60
                if (m == 0) "in $h Std." else "in $h Std. $m Min."
            }
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(12), dp(12))
            background = cardBox(col(R.color.accent_soft), alpha(next.color, 0x66), 20f)
        }

        card.addView(tv(next.emoji, 21f, col(R.color.text)).apply {
            setPadding(0, 0, dp(10), 0)
        })

        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mid.addView(tv("ALS NÄCHSTES · $countdown", 11f, col(R.color.accent), bold = true).apply {
            letterSpacing = 0.08f
        })
        mid.addView(tv("${next.timeLabel} · ${next.title}", 15.5f, col(R.color.text), bold = true))
        card.addView(mid, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val snoozeChip = tv("+15m", 12.5f, col(R.color.text), bold = true).apply {
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = cardBox(col(R.color.card), col(R.color.outline), 14f)
            foreground = ripple(col(R.color.accent), dpf(14f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                snoozeReminder(next, 15)
            }
        }
        card.addView(snoozeChip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) })

        val doneChip = tv("✓", 14f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(next.color)
            }
            foreground = ripple(Color.WHITE, dpf(14f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                Prefs.setDone(this@MainActivity, next.id, true)
                AlarmScheduler.cancelSnoozeById(this@MainActivity, next.id)
                getSystemService(NotificationManager::class.java).cancel(next.id)
                animateId = next.id
                render()
            }
        }
        card.addView(doneChip)

        return card
    }

    private fun quickTrackerRow(): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(7))
        }
        headerRow.addView(tv("DACKEL-SCHNELLLEISTE", 11.5f, col(R.color.subtext), true).apply {
            letterSpacing = 0.14f
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(tv("Tippen +1 · Halten -1", 11f, col(R.color.subtext)))
        wrap.addView(headerRow)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val items = listOf(
            Triple("pee", "💧", "Pipi"),
            Triple("poop", "💩", "Häufchen"),
            Triple("treat", "🦴", "Leckerli"),
            Triple("water", "🥣", "Wasser")
        )

        items.forEachIndexed { index, (key, emoji, label) ->
            val state = Prefs.getTracker(this, key)
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(6), dp(10), dp(6), dp(10))
                background = cardBox(col(R.color.card), col(R.color.outline), 18f)
                foreground = ripple(col(R.color.accent), dpf(18f))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    Prefs.incrementTracker(this@MainActivity, key, label, emoji)
                    render()
                }
                setOnLongClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    if (state.count > 0) {
                        Prefs.decrementTracker(this@MainActivity, key)
                        Toast.makeText(this@MainActivity, "$label um 1 reduziert", Toast.LENGTH_SHORT).show()
                        render()
                    }
                    true
                }
            }
            tile.addView(tv(emoji, 19f, col(R.color.text)))
            tile.addView(tv(label, 11.5f, col(R.color.text), bold = true).apply {
                setPadding(0, dp(3), 0, dp(1))
            })
            val sub = if (state.count > 0) {
                if (state.lastTime.isNotEmpty()) "${state.count}× · ${state.lastTime}" else "${state.count}×"
            } else {
                "0×"
            }
            tile.addView(tv(sub, 10.5f, if (state.count > 0) col(R.color.accent) else col(R.color.subtext), bold = state.count > 0))

            row.addView(tile, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (index > 0) marginStart = dp(7)
            })
        }
        wrap.addView(row)
        return wrap
    }

    private fun reminderCard(
        r: Reminder,
        done: Boolean,
        doneTime: String?,
        isNext: Boolean,
        past: Boolean
    ): View {
        val enabled = Prefs.isEnabled(this, r.id)
        val radius = dpf(22f)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(13), dp(12), dp(13))
            background = GradientDrawable().apply {
                cornerRadius = radius
                setColor(if (done) col(R.color.card_done) else col(R.color.card))
                setStroke(if (isNext) dp(2) else dp(1), if (isNext) r.color else col(R.color.outline))
            }
            foreground = ripple(r.color, radius)
            elevation = if (done) 0f else dpf(1.5f)
            isClickable = true
            isFocusable = true
        }

        val icon = TextView(this).apply {
            text = r.emoji
            textSize = 21f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(alpha(r.color, 0x26))
            }
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(48), dp(48)))

        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), 0, dp(6), 0)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(tv(r.timeLabel, 13.5f, r.color, bold = true))

        val badge: TextView? = when {
            done && doneTime != null -> tv("✓ $doneTime", 10.5f, col(R.color.sage), bold = true).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dpf(10f)
                    setColor(alpha(col(R.color.sage), 0x24))
                }
            }
            done -> tv("erledigt", 10.5f, col(R.color.subtext)).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dpf(10f)
                    setColor(col(R.color.chip))
                }
            }
            isNext -> tv("ALS NÄCHSTES", 9.5f, Color.WHITE, bold = true).apply {
                background = GradientDrawable().apply { cornerRadius = dpf(10f); setColor(r.color) }
            }
            past -> tv("offen", 10.5f, col(R.color.subtext)).apply {
                background = GradientDrawable().apply { cornerRadius = dpf(10f); setColor(col(R.color.chip)) }
            }
            else -> null
        }
        badge?.let {
            it.setPadding(dp(8), dp(2), dp(8), dp(2))
            top.addView(it, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(7) })
        }
        middle.addView(top)

        val title = tv(r.title, 16.5f, col(R.color.text), bold = true)
        if (done) title.paintFlags = title.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        middle.addView(title)
        if (r.note.isNotEmpty()) {
            middle.addView(tv(r.note, 12.5f, col(R.color.subtext)))
        }
        row.addView(middle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val bell = TextView(this).apply {
            text = if (enabled) "🔔" else "🔕"
            textSize = 17f
            alpha = if (enabled) 0.9f else 0.35f
            gravity = Gravity.CENTER
            contentDescription = if (enabled) "Erinnerung ausschalten" else "Erinnerung einschalten"
            background = ripple(col(R.color.subtext), dpf(20f))
            setOnClickListener {
                toggleReminderEnabled(r)
            }
        }
        row.addView(bell, LinearLayout.LayoutParams(dp(38), dp(40)))

        val checkContainer = FrameLayout(this).apply {
            background = ripple(r.color, dpf(22f))
            isClickable = true
            isFocusable = true
        }
        val check = CheckView(this).apply {
            checked = done
            color = r.color
            outlineColor = col(R.color.outline)
        }
        checkContainer.addView(check, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
        row.addView(checkContainer, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginStart = dp(2) })

        if (done) {
            middle.alpha = 0.62f
            icon.alpha = 0.65f
        }
        if (animateId == r.id) {
            check.scaleX = 0.5f
            check.scaleY = 0.5f
            check.animate().scaleX(1f).scaleY(1f).setDuration(280)
                .setInterpolator(OvershootInterpolator(2.4f)).start()
        }

        // Direktes Abhaken über den Kreis
        checkContainer.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            toggleReminderDone(r, !done)
        }

        // Karte antippen öffnet das Aktionsmenü (Schlummern, Bearbeiten, Löschen)
        row.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            showReminderActionsDialog(r, done)
        }
        return row
    }

    private fun toggleReminderDone(r: Reminder, makeDone: Boolean) {
        Prefs.setDone(this, r.id, makeDone)
        if (makeDone) {
            AlarmScheduler.cancelSnoozeById(this, r.id)
            getSystemService(NotificationManager::class.java).cancel(r.id)
        }
        animateId = r.id
        render()
    }

    private fun toggleReminderEnabled(r: Reminder) {
        val nowOn = !Prefs.isEnabled(this, r.id)
        Prefs.setEnabled(this, r.id, nowOn)
        if (nowOn) AlarmScheduler.schedule(this, r) else AlarmScheduler.cancelById(this, r.id)
        Toast.makeText(
            this,
            if (nowOn) "Erinnerung ${r.timeLabel} eingeschaltet" else "Erinnerung ${r.timeLabel} stumm",
            Toast.LENGTH_SHORT
        ).show()
        render()
    }

    private fun snoozeReminder(r: Reminder, minutes: Int) {
        AlarmScheduler.scheduleSnooze(this, r, minutes)
        Prefs.addLog(this, "⏰", "${r.title} um $minutes Min. verschoben")
        Toast.makeText(this, "Erinnere nochmal in $minutes Min.", Toast.LENGTH_SHORT).show()
        render()
    }

    private fun warnings(): View? {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        if (!Notifier.hasPermission(this)) {
            items += "⚠️  Benachrichtigungen erlauben" to { openNotificationSettings() }
        }
        if (Build.VERSION.SDK_INT >= 31 &&
            !getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        ) {
            items += "⏰  Exakte Alarme erlauben" to {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        if (!getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
            items += "🔋  Akku-Optimierung ausschalten (empfohlen)" to {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            }
        }
        if (items.isEmpty()) return null

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = cardBox(col(R.color.warn_bg), alpha(col(R.color.warn_text), 0x35), 20f)
        }
        box.addView(tv("Damit die Erinnerungen pünktlich kommen, einfach antippen:", 12.5f, col(R.color.warn_text)).apply {
            setPadding(0, 0, 0, dp(4))
        })
        items.forEach { (label, action) ->
            box.addView(tv(label, 14.5f, col(R.color.warn_text), bold = true).apply {
                setPadding(0, dp(7), 0, dp(7))
                background = ripple(col(R.color.warn_text), dpf(8f))
                setOnClickListener { action() }
            })
        }
        return box
    }

    // =========================================================================
    // TAB 2: HUND & TIMER (Gassi-/Spiel-Timer + Pinnwand + Steckbrief)
    // =========================================================================
    private fun renderDogAndTimerTab() {
        content.addView(tv("Hund & Familie", 24f, col(R.color.text), bold = true, serif = true).apply {
            setPadding(dp(4), dp(4), 0, dp(2))
        })
        content.addView(tv("Gassi-Timer, gemeinsame Notizen und Steckbrief", 13.5f, col(R.color.subtext)).apply {
            setPadding(dp(4), 0, 0, dp(14))
        })

        content.addView(timerCard(), lp(14))
        content.addView(pinboardCard(), lp(14))
        content.addView(dogProfileCard(), lp(10))
    }

    private fun timerCard(): View {
        val running = Prefs.timerRunning(this)
        val targetMin = Prefs.timerTargetMinutes(this)
        val label = Prefs.timerLabel(this)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = cardBox()
            elevation = dpf(1.5f)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(tv("⏱️ Gassi- & Spiel-Timer", 17f, col(R.color.text), bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(tv(if (running) "Läuft" else "Bereit", 12f,
            if (running) col(R.color.sage) else col(R.color.subtext), bold = true).apply {
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dpf(12f)
                setColor(if (running) alpha(col(R.color.sage), 0x26) else col(R.color.chip))
            }
        })
        card.addView(headerRow, lp(12))

        // Preset-Auswahl
        val presetScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val presets = listOf(
            Pair(0, "Freie Stoppuhr"),
            Pair(10, "10 Min. Spielzeit"),
            Pair(20, "20 Min. Runde"),
            Pair(30, "30 Min. Gassi")
        )
        presets.forEachIndexed { i, (mins, presetLabel) ->
            val selected = targetMin == mins && (label == presetLabel || (mins == 0 && label == "Spaziergang"))
            val chip = tv(presetLabel, 12.5f, if (selected) Color.WHITE else col(R.color.text), bold = selected).apply {
                setPadding(dp(12), dp(7), dp(12), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dpf(16f)
                    setColor(if (selected) col(R.color.accent) else col(R.color.bg_soft))
                }
                foreground = ripple(col(R.color.accent), dpf(16f))
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    Prefs.setTimerPreset(this@MainActivity, mins, if (mins == 0) "Spaziergang" else presetLabel)
                    render()
                }
            }
            presetRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { if (i > 0) marginStart = dp(8) })
        }
        presetScroll.addView(presetRow)
        card.addView(presetScroll, lp(16))

        // Runder Timer-Ring
        val ringFrame = FrameLayout(this)
        val ring = ProgressRing(this).apply {
            trackColor = col(R.color.bg_soft)
            ringColor = if (targetMin == 10) col(R.color.honey) else col(R.color.sage)
        }
        timerRingView = ring
        ringFrame.addView(ring, FrameLayout.LayoutParams(dp(168), dp(168), Gravity.CENTER))

        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val tText = tv("00:00", 30f, col(R.color.text), bold = true).apply {
            gravity = Gravity.CENTER
        }
        val sText = tv(label, 12f, col(R.color.subtext)).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, 0)
        }
        timerTimeText = tText
        timerSubText = sText
        centerCol.addView(tText)
        centerCol.addView(sText)
        ringFrame.addView(centerCol, FrameLayout.LayoutParams(dp(140), dp(140), Gravity.CENTER))
        card.addView(ringFrame, LinearLayout.LayoutParams(dp(168), dp(168)).apply { bottomMargin = dp(16) })

        updateTimerVisuals()

        // Steuer-Buttons
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val startPause = tv(if (running) "⏸ Pause" else "▶ Start", 14f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(11), dp(22), dp(11))
            background = GradientDrawable().apply {
                cornerRadius = dpf(20f)
                setColor(if (running) col(R.color.terracotta) else col(R.color.sage))
            }
            foreground = ripple(Color.WHITE, dpf(20f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                if (Prefs.timerRunning(this@MainActivity)) {
                    Prefs.pauseTimer(this@MainActivity)
                } else {
                    Prefs.startTimer(this@MainActivity, targetMin, label)
                }
                render()
            }
        }
        btnRow.addView(startPause)

        val saveBtn = tv("💾 Loggen", 13.5f, col(R.color.text), bold = true).apply {
            setPadding(dp(15), dp(11), dp(15), dp(11))
            background = cardBox(col(R.color.bg_soft), col(R.color.outline), 20f)
            foreground = ripple(col(R.color.accent), dpf(20f))
            setOnClickListener {
                val secs = (Prefs.elapsedTimerMs(this@MainActivity) / 1000L).toInt()
                if (secs < 10) {
                    Toast.makeText(this@MainActivity, "Timer erst kurz laufen lassen", Toast.LENGTH_SHORT).show()
                } else {
                    val mins = (secs + 30) / 60
                    val dur = if (mins < 1) "$secs Sek." else "$mins Min."
                    Prefs.addLog(this@MainActivity, "⏱️", "$label: $dur")
                    Prefs.resetTimer(this@MainActivity)
                    Toast.makeText(this@MainActivity, "Im Protokoll gespeichert ($dur)", Toast.LENGTH_SHORT).show()
                    render()
                }
            }
        }
        btnRow.addView(saveBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })

        val resetBtn = tv("↺", 16f, col(R.color.subtext), bold = true).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = cardBox(col(R.color.card), col(R.color.outline), 20f)
            foreground = ripple(col(R.color.subtext), dpf(20f))
            setOnClickListener {
                Prefs.resetTimer(this@MainActivity)
                render()
            }
        }
        btnRow.addView(resetBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })

        card.addView(btnRow)
        return card
    }

    private fun updateTimerVisuals() {
        val elapsedMs = Prefs.elapsedTimerMs(this)
        val totalSec = (elapsedMs / 1000L).toInt()
        val targetMin = Prefs.timerTargetMinutes(this)
        val label = Prefs.timerLabel(this)

        if (targetMin > 0) {
            val targetSec = targetMin * 60
            val rem = (targetSec - totalSec).coerceAtLeast(0)
            val m = rem / 60
            val s = rem % 60
            timerTimeText?.text = String.format(Locale.GERMANY, "%02d:%02d", m, s)
            timerSubText?.text = if (rem == 0 && totalSec >= targetSec) "Geschafft! 🎉" else label
            timerRingView?.progress = (totalSec.toFloat() / targetSec.toFloat()).coerceIn(0f, 1f)
        } else {
            val m = totalSec / 60
            val s = totalSec % 60
            timerTimeText?.text = String.format(Locale.GERMANY, "%02d:%02d", m, s)
            timerSubText?.text = label
            timerRingView?.progress = ((totalSec % 60) / 60f)
        }
    }

    private fun restartTimerTickerIfNeeded() {
        handler.removeCallbacks(timerTicker)
        if (currentTab == 1 && Prefs.timerRunning(this)) {
            handler.postDelayed(timerTicker, 500L)
        }
    }

    private fun pinboardCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        card.addView(tv("📌 Familien-Pinnwand", 17f, col(R.color.text), bold = true))
        card.addView(tv("Futter, Medikamente, Zeckenschutz oder kurze Infos für alle", 12.5f, col(R.color.subtext)).apply {
            setPadding(0, dp(2), 0, dp(12))
        })

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val input = EditText(this).apply {
            hint = "Neue Notiz (z. B. Futter reicht bis Fr.)"
            setHintTextColor(col(R.color.subtext))
            setTextColor(col(R.color.text))
            textSize = 14f
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
            setSingleLine(true)
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val addBtn = tv("+", 20f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(6), dp(16), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(col(R.color.accent))
            }
            foreground = ripple(Color.WHITE, dpf(14f))
            setOnClickListener {
                val txt = input.text.toString().trim()
                if (txt.isNotEmpty()) {
                    Prefs.addNote(this@MainActivity, txt)
                    render()
                }
            }
        }
        inputRow.addView(addBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        card.addView(inputRow, lp(12))

        val notes = Prefs.getNotes(this)
        if (notes.isEmpty()) {
            card.addView(tv("Noch keine Notizen angepinnt.", 13f, col(R.color.subtext)).apply {
                setPadding(dp(4), dp(4), 0, dp(2))
            })
        } else {
            notes.forEach { note ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(9), dp(8), dp(9))
                    background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
                    setOnClickListener {
                        Prefs.toggleNote(this@MainActivity, note.id)
                        render()
                    }
                }
                row.addView(tv(if (note.done) "☑" else "☐", 17f, if (note.done) col(R.color.sage) else col(R.color.accent)).apply {
                    setPadding(0, 0, dp(10), 0)
                })
                val txtCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val noteTv = tv(note.text, 14f, col(R.color.text), bold = !note.done)
                if (note.done) {
                    noteTv.paintFlags = noteTv.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                    noteTv.alpha = 0.55f
                }
                txtCol.addView(noteTv)
                if (note.createdDate.isNotEmpty()) {
                    txtCol.addView(tv(note.createdDate, 11f, col(R.color.subtext)))
                }
                row.addView(txtCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

                val del = tv("✕", 14f, col(R.color.subtext), bold = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    setOnClickListener {
                        Prefs.deleteNote(this@MainActivity, note.id)
                        render()
                    }
                }
                row.addView(del)
                card.addView(row, lp(8))
            }
        }
        return card
    }

    private fun dogProfileCard(): View {
        val dog = Prefs.getDogProfile(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(tv("🐶 Dackel-Steckbrief", 17f, col(R.color.text), bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(tv("Bearbeiten", 12.5f, col(R.color.accent), bold = true).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dpf(12f)
                setColor(col(R.color.accent_soft))
            }
            foreground = ripple(col(R.color.accent), dpf(12f))
            setOnClickListener { showDogProfileDialog() }
        })
        card.addView(top, lp(10))

        card.addView(tv("Name: ${dog.name}", 14.5f, col(R.color.text), bold = true))
        val weightTxt = if (dog.weight.isNotEmpty()) "Gewicht: ${dog.weight}" else "Gewicht: noch nicht hinterlegt"
        card.addView(tv(weightTxt, 13.5f, col(R.color.subtext)).apply { setPadding(0, dp(4), 0, 0) })
        val infoTxt = if (dog.info.isNotEmpty()) "Infos / Tierarzt: ${dog.info}" else "Infos / Tierarzt: antippen zum Ergänzen"
        card.addView(tv(infoTxt, 13.5f, col(R.color.subtext)).apply { setPadding(0, dp(4), 0, 0) })
        return card
    }

    // =========================================================================
    // TAB 3: VERLAUF & EINSTELLUNGEN
    // =========================================================================
    private fun renderHistoryAndSettingsTab() {
        content.addView(tv("Verlauf & Einstellungen", 24f, col(R.color.text), bold = true, serif = true).apply {
            setPadding(dp(4), dp(4), 0, dp(2))
        })
        content.addView(tv("Wochenüberblick, Tagesprotokoll und App-Werkzeuge", 13.5f, col(R.color.subtext)).apply {
            setPadding(dp(4), 0, 0, dp(14))
        })

        // 7-Tage-Chart Karte
        val stats = Prefs.last7Days(this)
        val streak = Prefs.currentStreak(this)
        val weekCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        val weekTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weekTop.addView(tv("📅 Letzte 7 Tage", 17f, col(R.color.text), bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        weekTop.addView(tv(
            if (streak > 0) "🔥 $streak Tage im Takt" else "🐾 Starte deine Serie",
            12f, col(R.color.accent), bold = true
        ).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(col(R.color.accent_soft))
            }
        })
        weekCard.addView(weekTop, lp(10))

        val chart = WeekChartView(this).apply {
            this.stats = stats
            trackColor = col(R.color.bg_soft)
            sageColor = col(R.color.sage)
            caramelColor = col(R.color.header_start)
            textColor = col(R.color.text)
            subtextColor = col(R.color.subtext)
        }
        weekCard.addView(chart, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(156)
        ))
        content.addView(weekCard, lp(14))

        // Heutiges Protokoll
        val logCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        val logTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        logTop.addView(tv("📝 Heutiges Protokoll", 17f, col(R.color.text), bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        logTop.addView(tv("📤 Teilen", 12.5f, col(R.color.accent), bold = true).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dpf(12f)
                setColor(col(R.color.accent_soft))
            }
            foreground = ripple(col(R.color.accent), dpf(12f))
            setOnClickListener { shareFamilyUpdate() }
        })
        logCard.addView(logTop, lp(10))

        val logs = Prefs.getTodayLog(this)
        if (logs.isEmpty()) {
            logCard.addView(tv("Heute wurden noch keine Aktivitäten protokolliert.", 13.5f, col(R.color.subtext)))
        } else {
            logs.take(15).forEach { entry ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(5), 0, dp(5))
                }
                row.addView(tv(entry.time, 12.5f, col(R.color.subtext), bold = true).apply {
                    setPadding(0, 0, dp(10), 0)
                })
                row.addView(tv(entry.emoji, 15f, col(R.color.text)).apply {
                    setPadding(0, 0, dp(8), 0)
                })
                row.addView(tv(entry.text, 13.5f, col(R.color.text)),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                logCard.addView(row)
            }
        }
        content.addView(logCard, lp(14))

        // Einstellungen & Werkzeuge
        val settingsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardBox()
            elevation = dpf(1.5f)
        }
        settingsCard.addView(tv("⚙️ Werkzeuge & Einstellungen", 17f, col(R.color.text), bold = true), lp(10))

        settingsCard.addView(actionRow("🔔", "Test-Benachrichtigung senden", "Prüft Ton, Vibration und Buttons") {
            Notifier.show(
                this,
                Reminder(999, 0, 0, "Test-Erinnerung", "So melden sich deine Dackel-Termine!", "🐾", Schedule.CARAMEL),
                withActions = false
            )
            Toast.makeText(this, "Test-Benachrichtigung gesendet", Toast.LENGTH_SHORT).show()
        }, lp(8))

        settingsCard.addView(actionRow("⚙️", "System-Benachrichtigungen", "Ton und Kanal in Android anpassen") {
            openNotificationSettings()
        }, lp(8))

        settingsCard.addView(actionRow("🔄", "Heutige Haken zurücksetzen", "Setzt alle heutigen Erledigungen auf offen") {
            AlertDialog.Builder(this)
                .setTitle("Heutige Haken zurücksetzen?")
                .setMessage("Alle heutigen Häkchen werden wieder geöffnet.")
                .setPositiveButton("Zurücksetzen") { _, _ ->
                    Prefs.resetTodayDone(this)
                    render()
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        }, lp(8))

        settingsCard.addView(actionRow("📋", "Standardplan wiederherstellen", "Lädt die 8 Standardtermine (ohne 15:00)") {
            AlertDialog.Builder(this)
                .setTitle("Standardplan wiederherstellen?")
                .setMessage("Deine eigenen Terminänderungen werden durch den Standardplan ersetzt.")
                .setPositiveButton("Wiederherstellen") { _, _ ->
                    Prefs.resetDefaultSchedule(this)
                    Toast.makeText(this, "Standardplan wiederhergestellt", Toast.LENGTH_SHORT).show()
                    render()
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        })

        content.addView(settingsCard, lp(8))
    }

    private fun actionRow(emoji: String, title: String, subtitle: String, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = cardBox(col(R.color.bg), col(R.color.outline), 15f)
            foreground = ripple(col(R.color.accent), dpf(15f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
        }
        row.addView(tv(emoji, 18f, col(R.color.text)).apply { setPadding(0, 0, dp(12), 0) })
        val colBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        colBox.addView(tv(title, 14.5f, col(R.color.text), bold = true))
        colBox.addView(tv(subtitle, 12f, col(R.color.subtext)))
        row.addView(colBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(tv("›", 20f, col(R.color.subtext)))
        return row
    }

    // =========================================================================
    // DIALOGE (Aktionsmenü, Termin bearbeiten/erstellen, Steckbrief)
    // =========================================================================
    private fun showReminderActionsDialog(r: Reminder, done: Boolean) {
        val enabled = Prefs.isEnabled(this, r.id)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dpf(24f)
                setColor(col(R.color.card))
            }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(tv(r.emoji, 24f, col(R.color.text)).apply { setPadding(0, 0, dp(10), 0) })
        val hCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        hCol.addView(tv(r.title, 18f, col(R.color.text), bold = true))
        hCol.addView(tv("${r.timeLabel} Uhr" + if (r.note.isNotEmpty()) " · ${r.note}" else "", 13f, col(R.color.subtext)))
        header.addView(hCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        container.addView(header, lp(14))

        val dialog = AlertDialog.Builder(this).setView(container).create()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })

        fun addOption(icon: String, label: String, textColor: Int = col(R.color.text), onTap: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
                foreground = ripple(col(R.color.accent), dpf(14f))
                setOnClickListener {
                    dialog.dismiss()
                    onTap()
                }
            }
            row.addView(tv(icon, 16f, textColor).apply { setPadding(0, 0, dp(10), 0) })
            row.addView(tv(label, 14.5f, textColor, bold = true))
            container.addView(row, lp(8))
        }

        addOption(if (done) "↩️" else "✅", if (done) "Wieder als offen markieren" else "Als erledigt abhaken") {
            toggleReminderDone(r, !done)
        }

        // Schnelle Schlummer-Leiste (+15 / +30 / +60 Min.)
        val snoozeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf(15 to "+15 Min.", 30 to "+30 Min.", 60 to "+1 Std.").forEachIndexed { idx, (mins, lbl) ->
            val btn = tv("⏰ $lbl", 12.5f, col(R.color.text), bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), dp(10))
                background = cardBox(col(R.color.accent_soft), col(R.color.outline), 14f)
                foreground = ripple(col(R.color.accent), dpf(14f))
                setOnClickListener {
                    dialog.dismiss()
                    snoozeReminder(r, mins)
                }
            }
            snoozeRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) marginStart = dp(6)
            })
        }
        container.addView(snoozeRow, lp(8))

        addOption("✏️", "Uhrzeit & Details bearbeiten") {
            showEditReminderDialog(r)
        }

        addOption(if (enabled) "🔕" else "🔔", if (enabled) "Erinnerung stummschalten" else "Erinnerung wieder einschalten") {
            toggleReminderEnabled(r)
        }

        addOption("🗑️", "Termin löschen", col(R.color.danger)) {
            AlertDialog.Builder(this)
                .setTitle("Termin löschen?")
                .setMessage("„${r.title}“ (${r.timeLabel}) wird dauerhaft aus dem Tagesplan entfernt.")
                .setPositiveButton("Löschen") { _, _ ->
                    Prefs.deleteReminder(this, r.id)
                    render()
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        }

        dialog.show()
    }

    private fun showEditReminderDialog(existing: Reminder?) {
        var selHour = existing?.hour ?: 12
        var selMin = existing?.minute ?: 0
        var selEmoji = existing?.emoji ?: "🐾"
        var selColor = existing?.color ?: Schedule.CARAMEL

        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dpf(24f)
                setColor(col(R.color.card))
            }
        }
        scroll.addView(box)

        box.addView(tv(if (existing == null) "Neuer Termin" else "Termin bearbeiten", 20f, col(R.color.text), bold = true, serif = true), lp(14))

        // Uhrzeit-Button
        val timeBtn = tv(
            "🕒 Uhrzeit: ${String.format(Locale.GERMANY, "%02d:%02d", selHour, selMin)} Uhr  (antippen)",
            15f, col(R.color.text), bold = true
        ).apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = cardBox(col(R.color.accent_soft), col(R.color.outline), 14f)
            setOnClickListener {
                TimePickerDialog(this@MainActivity, { _, h, m ->
                    selHour = h
                    selMin = m
                    text = "🕒 Uhrzeit: ${String.format(Locale.GERMANY, "%02d:%02d", selHour, selMin)} Uhr  (antippen)"
                }, selHour, selMin, true).show()
            }
        }
        box.addView(timeBtn, lp(12))

        // Titel
        box.addView(tv("TITEL", 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(4)) })
        val titleInput = EditText(this).apply {
            setText(existing?.title ?: "")
            hint = "z. B. Abendrunde, Medikament, Spielen"
            setHintTextColor(col(R.color.subtext))
            setTextColor(col(R.color.text))
            textSize = 15f
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
            setSingleLine(true)
        }
        box.addView(titleInput, lp(12))

        // Notiz
        box.addView(tv("KURZE NOTIZ (OPTIONAL)", 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(4)) })
        val noteInput = EditText(this).apply {
            setText(existing?.note ?: "")
            hint = "z. B. 20 Min. oder mit Intelligenzspiel"
            setHintTextColor(col(R.color.subtext))
            setTextColor(col(R.color.text))
            textSize = 14f
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
            setSingleLine(true)
        }
        box.addView(noteInput, lp(14))

        // Emoji-Auswahl
        box.addView(tv("SYMBOL", 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(6)) })
        val emojiViews = mutableListOf<Pair<String, TextView>>()
        val emojiScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val emojiRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun refreshEmojiSelection() {
            emojiViews.forEach { (e, v) ->
                v.background = GradientDrawable().apply {
                    cornerRadius = dpf(14f)
                    setColor(if (e == selEmoji) col(R.color.accent_soft) else col(R.color.bg))
                    setStroke(if (e == selEmoji) dp(2) else dp(1), if (e == selEmoji) selColor else col(R.color.outline))
                }
            }
        }
        Schedule.emojiChoices.forEach { e ->
            val v = tv(e, 20f, col(R.color.text)).apply {
                gravity = Gravity.CENTER
                setOnClickListener {
                    selEmoji = e
                    refreshEmojiSelection()
                }
            }
            emojiViews += e to v
            emojiRow.addView(v, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(6) })
        }
        emojiScroll.addView(emojiRow)
        box.addView(emojiScroll, lp(14))

        // Farb-Auswahl
        box.addView(tv("FARBE", 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(6)) })
        val colorViews = mutableListOf<Pair<Int, View>>()
        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun refreshColorSelection() {
            colorViews.forEach { (c, v) ->
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    if (c == selColor) setStroke(dp(3), col(R.color.text))
                }
            }
            refreshEmojiSelection()
        }
        Schedule.palette.forEach { (_, c) ->
            val dot = View(this).apply {
                setOnClickListener {
                    selColor = c
                    refreshColorSelection()
                }
            }
            colorViews += c to dot
            colorRow.addView(dot, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(9) })
        }
        refreshColorSelection()
        box.addView(colorRow, lp(18))

        val dialog = AlertDialog.Builder(this).setView(scroll).create()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancelBtn = tv("Abbrechen", 14f, col(R.color.subtext), bold = true).apply {
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { dialog.dismiss() }
        }
        val saveBtn = tv("Speichern", 14.5f, Color.WHITE, bold = true).apply {
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(col(R.color.accent))
            }
            setOnClickListener {
                val cleanTitle = titleInput.text.toString().trim()
                if (cleanTitle.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Bitte einen Titel eingeben", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val cleanNote = noteInput.text.toString().trim()
                val newReminder = Reminder(
                    id = existing?.id ?: Prefs.nextReminderId(this@MainActivity),
                    hour = selHour,
                    minute = selMin,
                    title = cleanTitle,
                    text = if (cleanNote.isNotEmpty()) "$cleanTitle ($cleanNote)" else "Zeit für: $cleanTitle",
                    emoji = selEmoji,
                    color = selColor,
                    note = cleanNote
                )
                Prefs.upsertReminder(this@MainActivity, newReminder)
                dialog.dismiss()
                render()
            }
        }
        btnRow.addView(cancelBtn)
        btnRow.addView(saveBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        box.addView(btnRow)

        dialog.show()
    }

    private fun showDogProfileDialog() {
        val current = Prefs.getDogProfile(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dpf(24f)
                setColor(col(R.color.card))
            }
        }
        box.addView(tv("Dackel-Steckbrief", 20f, col(R.color.text), bold = true, serif = true), lp(14))

        fun field(label: String, value: String, hintText: String, multiLine: Boolean = false): EditText {
            box.addView(tv(label, 11f, col(R.color.subtext), bold = true).apply { setPadding(dp(4), 0, 0, dp(4)) })
            return EditText(this).apply {
                setText(value)
                hint = hintText
                setHintTextColor(col(R.color.subtext))
                setTextColor(col(R.color.text))
                textSize = 14.5f
                setPadding(dp(13), dp(10), dp(13), dp(10))
                background = cardBox(col(R.color.bg), col(R.color.outline), 14f)
                if (multiLine) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    minLines = 2
                } else {
                    setSingleLine(true)
                }
            }.also { box.addView(it, lp(12)) }
        }

        val nameIn = field("NAME DES HUNDES", if (current.name == "Unser Dackel") "" else current.name, "z. B. Lilo")
        val weightIn = field("GEWICHT", current.weight, "z. B. 7,8 kg")
        val infoIn = field("TIERARZT & BESONDERHEITEN", current.info, "z. B. Praxis Dr. ..., Futtermenge, Allergien", multiLine = true)

        val dialog = AlertDialog.Builder(this).setView(box).create()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        btnRow.addView(tv("Abbrechen", 14f, col(R.color.subtext), bold = true).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { dialog.dismiss() }
        })
        btnRow.addView(tv("Speichern", 14.5f, Color.WHITE, bold = true).apply {
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(col(R.color.accent))
            }
            setOnClickListener {
                Prefs.saveDogProfile(
                    this@MainActivity,
                    DogProfile(nameIn.text.toString(), weightIn.text.toString(), infoIn.text.toString())
                )
                dialog.dismiss()
                render()
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        box.addView(btnRow)
        dialog.show()
    }

    // =========================================================================
    // TEILEN & SYSTEM-HELFER
    // =========================================================================
    private fun shareFamilyUpdate() {
        val dog = Prefs.getDogProfile(this)
        val reminders = Prefs.getReminders(this)
        val doneMap = Prefs.doneTodayMap(this)
        val doneList = reminders.filter { it.id in doneMap }
        val openList = reminders.filter { it.id !in doneMap }
        val date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d. MMM", Locale.GERMAN))

        val pee = Prefs.getTracker(this, "pee")
        val poop = Prefs.getTracker(this, "poop")
        val treat = Prefs.getTracker(this, "treat")
        val water = Prefs.getTracker(this, "water")

        val text = buildString {
            appendLine("🐾 ${dog.name} Update ($date)")
            appendLine("✅ Erledigt: ${doneList.size}/${reminders.size}")
            if (doneList.isNotEmpty()) {
                val details = doneList.joinToString(", ") { r ->
                    val t = doneMap[r.id]?.takeIf { it.isNotEmpty() }
                    if (t != null) "${r.title} ($t)" else r.title
                }
                appendLine("   $details")
            }
            if (openList.isNotEmpty()) {
                val next = openList.first()
                appendLine("⏳ Als Nächstes: ${next.timeLabel} ${next.title}")
            }
            append("💧 Pipi: ${pee.count}×")
            if (pee.lastTime.isNotEmpty()) append(" (${pee.lastTime})")
            append(" · 💩 Häufchen: ${poop.count}×")
            if (poop.lastTime.isNotEmpty()) append(" (${poop.lastTime})")
            append(" · 🦴 Leckerlis: ${treat.count}×")
            if (water.count > 0) append(" · 🥣 Wasser: ${water.lastTime}")
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(shareIntent, "Familien-Update teilen"))
    }

    private fun openNotificationSettings() {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        )
    }
}
