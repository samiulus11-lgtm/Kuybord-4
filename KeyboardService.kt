package com.amar.keyboard

import android.animation.ValueAnimator
import android.content.*
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.speech.*
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import java.io.File

class KeyboardService : InputMethodService() {
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var dots: LinearLayout
    private lateinit var sug: LinearLayout

    private var bangla = true
    private var shift = false
    private var symbols = false
    private var banglaDigits = false
    private val word = StringBuilder()
    private var listening = false
    private var session = 0
    private var online: SpeechRecognizer? = null
    private var panel = ""
    private var shot: Uri? = null

    private val main = Handler(Looper.getMainLooper())
    private val prefs get() = getSharedPreferences("s", Context.MODE_PRIVATE)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // 6 Themes: 0=Calm (Screenshot Dark), 1=Dark, 2=Gold, 3=White, 4=Green, 5=Purple
    private val themes = arrayOf(
        intArrayOf(0xFF14171D.toInt(), Color.TRANSPARENT, 0xFF3B82F6.toInt(), 0xFFFFFFFF.toInt(), 0xFF2B303A.toInt()),
        intArrayOf(0xFF262B30.toInt(), 0xFF4E545A.toInt(), 0xFF4682F0.toInt(), 0xFFFFFFFF.toInt(), 0xFF3A4047.toInt()),
        intArrayOf(0xFF000000.toInt(), 0xFF222222.toInt(), 0xFFE0A030.toInt(), 0xFFFFFFFF.toInt(), 0xFF1A1A1A.toInt()),
        intArrayOf(0xFFECEFF1.toInt(), 0xFFCFD8DC.toInt(), 0xFF1A73E8.toInt(), 0xFF111111.toInt(), 0xFFB0BEC5.toInt()),
        intArrayOf(0xFF00423A.toInt(), 0xFF00695C.toInt(), 0xFF26A69A.toInt(), 0xFFFFFFFF.toInt(), 0xFF00332C.toInt()),
        intArrayOf(0xFF2A1B4A.toInt(), 0xFF4A357A.toInt(), 0xFFD6538C.toInt(), 0xFFFFFFFF.toInt(), 0xFF1E1236.toInt())
    )
    private val th get() = themes[prefs.getInt("theme", 0).coerceIn(0, themes.lastIndex)]

    private val defaultShortcuts = listOf(
        "km" to "Kmon acn",
        "kis" to "kise pren apni",
        "pra" to "পড়াশোনা করেন নাকি জব করেন।",
        "oh" to "oh vloi to",
        "kk" to "ki krn"
    )

    private val watcher = object : ContentObserver(main) {
        override fun onChange(self: Boolean) {
            val old = shot
            refreshShot()
            if (old != shot && !listening) draw()
        }
    }

    override fun onCreateInputView(): View {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(3), dp(4), dp(3), dp(8))
        }
        draw()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        refreshShot()
        contentResolver.unregisterContentObserver(watcher)
        runCatching {
            contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, watcher)
        }
        draw()
    }

    override fun onFinishInputView(finishing: Boolean) {
        runCatching { contentResolver.unregisterContentObserver(watcher) }
        stopVoice()
        finishWord()
        super.onFinishInputView(finishing)
    }

    private fun refreshShot() {
        shot = Screenshot.latest(this)?.takeIf { it.toString() != prefs.getString("used", null) }
    }

    private fun markShotUsed(u: Uri) {
        prefs.edit().putString("used", u.toString()).apply()
        shot = null
    }

    private fun key(
        label: CharSequence,
        weight: Float = 1f,
        color: Int = th[1],
        radiusDp: Int = 20,
        textColor: Int? = null,
        action: () -> Unit
    ): TextView = TextView(this).apply {
        text = label
        textSize = if (Character.codePointCount(label, 0, label.length) == 1)
            prefs.getInt("font", 23).toFloat() else 15f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(textColor ?: if (color == th[2]) Color.WHITE else th[3])
        maxLines = 1
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(0, dp(prefs.getInt("height", 50)), weight).apply {
            setMargins(dp(2), dp(3), dp(2), dp(3))
        }
        setOnClickListener {
            if (prefs.getBoolean("vibrate", true)) {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            action()
        }
    }

    private fun row(vararg v: View): LinearLayout = LinearLayout(this).also { r ->
        v.forEach { r.addView(it) }
        root.addView(r)
    }

    private fun currentWord(): String =
        if (bangla && word.isNotEmpty()) word.toString()
        else currentInputConnection?.getTextBeforeCursor(30, 0)?.toString()
            ?.takeLastWhile { !it.isWhitespace() }.orEmpty()

    private fun suggest() {
        if (!::sug.isInitialized) return
        sug.removeAllViews()
        val w = currentWord()
        val f = File(filesDir, "short.tsv")
        val hits = mutableListOf<Pair<String, String>>()
        if (w.isNotEmpty() && f.exists()) {
            f.readLines().map { it.split('\t') }
                .filter { it.size > 1 && it[0].equals(w, true) }
                .take(3).forEach { hits.add(it[0] to it[1]) }
        }
        if (hits.isEmpty() && w.isNotEmpty()) {
            defaultShortcuts.filter { it.first.equals(w, true) }.forEach { hits.add(it) }
        }
        if (bangla && word.isNotEmpty()) {
            hits.add(0, word.toString() to Phonetic.convert(word.toString()))
        }
        hits.take(3).forEach { h ->
            val v = key(h.second, 1f, th[4], 10) {
                if (bangla && word.isNotEmpty()) word.clear()
                else currentInputConnection?.deleteSurroundingText(w.length, 0)
                currentInputConnection?.commitText(h.second + " ", 1)
                suggest()
            }
            (v.layoutParams as LinearLayout.LayoutParams).height = dp(34)
            v.textSize = 13f
            sug.addView(v)
        }
        sug.visibility = if (hits.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun saveClip() {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val t = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: return
        val old = prefs.getString("clips", "")!!.split('\u0001').filter { it.isNotEmpty() && it != t }
        prefs.edit().putString("clips", (listOf(t) + old).take(10).joinToString("\u0001")).apply()
    }

    private fun openPanel(p: String) {
        finishWord()
        panel = if (panel == p) "" else p
        draw()
    }

    private fun drawPanel() {
        when (panel) {
            "emoji" -> {
                "😀 😂 😍 🥰 😎 🙏 👍 ❤️ 🔥 😭 🎉 🤝 ✨ 👌 😊 💯"
                    .split(" ").chunked(8).forEach { r ->
                        row(*r.map { e -> key(e, 1f, Color.TRANSPARENT) { symbol(e) } }.toTypedArray())
                    }
            }
            "clip" -> {
                val clips = prefs.getString("clips", "")!!.split('\u0001').filter { it.isNotEmpty() }
                if (clips.isEmpty()) {
                    row(key("কোনো ক্লিপ নেই — কিছু কপি করুন", 1f, th[4], 10) { openPanel("") })
                } else {
                    clips.take(5).forEach { c ->
                        row(key(c.take(36).replace('\n', ' '), 1f, th[4], 10) { symbol(c) })
                    }
                }
            }
            "edit" -> {
                fun nav(l: String, code: Int) = key(l, 1f, th[4], 12) { finishWord(); sendDownUpKeyEvents(code) }
                fun act(l: String, id: Int) = key(l, 1f, th[4], 12) {
                    finishWord()
                    currentInputConnection?.performContextMenuAction(id)
                }
                row(nav("◀", KeyEvent.KEYCODE_DPAD_LEFT), nav("▲", KeyEvent.KEYCODE_DPAD_UP),
                    nav("▼", KeyEvent.KEYCODE_DPAD_DOWN), nav("▶", KeyEvent.KEYCODE_DPAD_RIGHT))
                row(act("সব", android.R.id.selectAll), act("কাট", android.R.id.cut),
                    act("কপি", android.R.id.copy), act("পেস্ট", android.R.id.paste))
            }
        }
        row(key("abc", 2f, th[4], 12) { panel = ""; draw() }, key("⌫", 1f, th[4], 12) { delete() })
    }

    private fun draw() {
        root.removeAllViews()
        root.setBackgroundColor(th[0])
        val one = prefs.getInt("one", 0)
        val gap = resources.displayMetrics.widthPixels / 7
        root.setPadding(if (one == 1) gap else dp(3), dp(4), if (one == 2) gap else dp(3), dp(8))

        status = TextView(this).apply {
            setTextColor(th[3]); textSize = 13f; gravity = Gravity.CENTER
        }
        dots = LinearLayout(this).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        listOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.MAGENTA).forEachIndexed { i, c ->
            val d = View(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) }
            }
            dots.addView(d, LinearLayout.LayoutParams(dp(8), dp(8)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            ValueAnimator.ofFloat(0f, dp(5).toFloat(), 0f).apply {
                duration = 600; startDelay = i * 100L; repeatCount = -1
                addUpdateListener { d.translationY = it.animatedValue as Float }
                start()
            }
        }

        val center = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 3.6f)
            addView(status, FrameLayout.LayoutParams(-1, -1))
            addView(dots, FrameLayout.LayoutParams(-1, -1))
        }

        val topMiddle: List<View> = if (shot != null && !listening) {
            val u = shot!!
            val chip = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                orientation = LinearLayout.HORIZONTAL
                background = GradientDrawable().apply { setColor(th[4]); cornerRadius = dp(18).toFloat() }
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 3.6f).apply { setMargins(dp(6), dp(2), dp(6), dp(2)) }
                val iv = ImageView(context).apply {
                    Screenshot.thumb(context, u)?.let { setImageBitmap(it) }
                    layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { setMargins(dp(4), 0, dp(6), 0) }
                }
                val tv = TextView(context).apply {
                    text = "স্ক্রিনশট পাঠান"
                    setTextColor(Color.WHITE); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
                }
                addView(iv); addView(tv)
                setOnClickListener {
                    val msg = Screenshot.send(this@KeyboardService, u)
                    markShotUsed(u)
                    draw()
                    status.text = msg
                }
            }
            listOf(chip)
        } else {
            listOf(center)
        }

        fun smallBtn(label: String, bg: Int = th[4], action: () -> Unit): View =
            key(label, 0.9f, bg, 18) { action() }.apply {
                (layoutParams as LinearLayout.LayoutParams).height = dp(34)
                textSize = 14f
            }

        val micBtn = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(if (listening) Color.parseColor("#EF4444") else th[4])
                cornerRadius = dp(18).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 0.9f).apply {
                setMargins(dp(2), dp(3), dp(2), dp(3))
            }
            val iv = ImageView(context).apply {
                setImageResource(R.drawable.ic_mic)
                layoutParams = FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
                alpha = if (listening) 1f else 0.92f
            }
            addView(iv)
            setOnClickListener {
                if (prefs.getBoolean("vibrate", true)) {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                if (listening) stopVoice() else startVoice()
            }
        }

        row(
            smallBtn("⊞") { openPanel(if (panel == "edit") "" else "edit") },
            *topMiddle.toTypedArray(),
            micBtn
        )

        // Tools / Shortcuts Strip
        row(
            smallBtn("⚙") {
                startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
            smallBtn("📋") { saveClip(); openPanel("clip") },
            smallBtn("😊") { openPanel("emoji") },
            smallBtn("↔") { openPanel("edit") },
            smallBtn("✋") { prefs.edit().putInt("one", (prefs.getInt("one", 0) + 1) % 3).apply(); draw() },
            smallBtn("↕") {
                val h = prefs.getInt("height", 50)
                prefs.edit().putInt("height", if (h >= 62) 44 else h + 6).apply(); draw()
            }
        )

        sug = row()

        if (panel.isNotEmpty()) {
            drawPanel()
            suggest()
            return
        }

        val numRow = if (bangla) "১২৩৪৫৬৭৮৯০" else "1234567890"
        if (!symbols && prefs.getBoolean("numbers", false)) {
            row(*numRow.map { c -> key(c.toString(), 1f, th[1]) { symbol(c.toString()) } }.toTypedArray())
        }

        val rows = if (symbols) {
            listOf(if (banglaDigits) "১২৩৪৫৬৭৮৯০" else "1234567890", "@#_&-+()/", "*\"':;!?%=$")
        } else {
            listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        }

        rows.forEachIndexed { i, s ->
            val keys = s.map { c ->
                val l = if (shift && !symbols) c.uppercase() else c.toString()
                key(l, 1f, th[1]) { if (symbols) symbol(l) else letter(l) }
            }.toMutableList<View>()

            if (i == 2) {
                keys.add(0, key(if (shift) "⬆" else "⇧", 1.4f, th[4], 14) { shift = !shift; draw() })
                keys.add(key("⌫", 1.4f, th[4], 14) { delete() }.apply {
                    setOnLongClickListener { deleteWord(); true }
                })
            }
            row(*keys.toTypedArray())
        }

        row(
            key(if (symbols) "abc" else "?১২৩", 1.4f, th[4], 18) {
                symbols = !symbols; banglaDigits = false; draw()
            },
            key(",", 0.9f, th[4], 18) { symbol(",") },
            if (symbols) key(if (banglaDigits) "123" else "১২৩", 1.1f, th[4], 18) {
                banglaDigits = !banglaDigits; draw()
            } else key(if (bangla) "EN" else "বাং", 1.1f, th[4], 18) {
                finishWord(); stopVoice(); bangla = !bangla; draw()
            },
            key("BN • EN", 3.6f, th[4], 24) { symbol(" ") },
            key(if (bangla) "।" else ".", 0.9f, th[4], 18) { symbol(if (bangla) "।" else ".") },
            key("↵", 1.5f, th[2], 24, Color.WHITE) { enter() }
        )

        suggest()
    }

    private fun letter(l: String) {
        stopVoice()
        if (bangla) {
            word.append(l)
            currentInputConnection?.setComposingText(Phonetic.convert(word.toString()), 1)
        } else {
            currentInputConnection?.commitText(l, 1)
        }
        if (shift) { shift = false; draw() }
        suggest()
    }

    private fun finishWord() {
        if (word.isNotEmpty()) {
            currentInputConnection?.finishComposingText()
            word.clear()
        }
    }

    private fun symbol(s: String) {
        stopVoice()
        finishWord()
        currentInputConnection?.commitText(s, 1)
        if (s == "=") {
            val before = currentInputConnection?.getTextBeforeCursor(40, 0)?.toString() ?: ""
            if (before.endsWith("==")) {
                val expr = before.dropLast(2).takeLastWhile { it.isDigit() || it in "+-*/." }
                val res = evalSimple(expr)
                if (res != null) {
                    currentInputConnection?.deleteSurroundingText(2, 0)
                    currentInputConnection?.commitText("=$res", 1)
                }
            }
        }
        suggest()
    }

    private fun evalSimple(expr: String): String? = runCatching {
        val clean = expr.trim()
        when {
            clean.contains('*') -> {
                val p = clean.split('*'); (p[0].toDouble() * p[1].toDouble()).let { if (it % 1 == 0.0) it.toLong().toString() else it.toString() }
            }
            clean.contains('/') -> {
                val p = clean.split('/'); (p[0].toDouble() / p[1].toDouble()).toString()
            }
            clean.contains('+') -> {
                val p = clean.split('+'); (p[0].toDouble() + p[1].toDouble()).let { if (it % 1 == 0.0) it.toLong().toString() else it.toString() }
            }
            clean.contains('-') -> {
                val p = clean.split('-'); (p[0].toDouble() - p[1].toDouble()).let { if (it % 1 == 0.0) it.toLong().toString() else it.toString() }
            }
            else -> null
        }
    }.getOrNull()

    private fun delete() {
        stopVoice()
        if (word.isNotEmpty()) {
            word.deleteCharAt(word.length - 1)
            currentInputConnection?.setComposingText(Phonetic.convert(word.toString()), 1)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
        suggest()
    }

    private fun deleteWord() {
        stopVoice(); finishWord()
        val before = currentInputConnection?.getTextBeforeCursor(100, 0)?.toString() ?: return
        val keep = before.trimEnd().lastIndexOf(' ') + 1
        currentInputConnection?.deleteSurroundingText(before.length - keep, 0)
    }

    private fun enter() {
        stopVoice(); finishWord()
        if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
    }

    private fun loading() { status.text = ""; dots.visibility = View.VISIBLE }
    private fun ready() { status.text = "বলুন..."; dots.visibility = View.GONE }

    private fun startVoice() {
        finishWord()
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0) {
            status.text = "সেটিংস থেকে মাইক অনুমতি দিন"; return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "ভয়েস সার্ভিস পাওয়া যায়নি"; return
        }
        listening = true
        val id = ++session
        draw()
        loading()
        online?.destroy()
        online = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                override fun onReadyForSpeech(p: Bundle?) { if (id == session) ready() }
                override fun onPartialResults(p: Bundle?) {
                    val t = first(p)
                    if (id == session && t.isNotEmpty()) currentInputConnection?.setComposingText(t, 1)
                }
                override fun onResults(r: Bundle?) {
                    if (id != session) return
                    val t = first(r)
                    if (t.isNotEmpty()) {
                        val mark = if (prefs.getBoolean("punct", true)) (if (bangla) "। " else ". ") else " "
                        currentInputConnection?.commitText(t + mark, 1)
                    }
                    if (prefs.getBoolean("continuous", true)) startVoice() else stopVoice()
                }
                override fun onError(e: Int) { if (id == session) { stopVoice(); status.text = "থেমেছে, আবার মাইক চাপুন" } }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(t: Int, p: Bundle?) {}
            })
            startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (bangla) "bn-BD" else "en-US")
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            )
        }
    }

    private fun stopVoice() {
        if (!listening) return
        listening = false
        session++
        online?.destroy()
        online = null
        currentInputConnection?.finishComposingText()
        draw()
    }
}
