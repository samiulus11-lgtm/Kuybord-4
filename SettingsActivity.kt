package com.amar.keyboard

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.io.File
import java.util.zip.ZipInputStream

class SettingsActivity : Activity() {
    private lateinit var info: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val prefs = getSharedPreferences("s", MODE_PRIVATE)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 60, 40, 60)
        }

        fun button(t: String, f: () -> Unit) = box.addView(Button(this).apply {
            text = t
            setOnClickListener { f() }
        })

        fun toggle(t: String, key: String, def: Boolean) = box.addView(Switch(this).apply {
            text = t
            textSize = 16f
            setPadding(0, 20, 0, 20)
            isChecked = prefs.getBoolean(key, def)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean(key, on).apply() }
        })

        val names = arrayOf("স্ক্রিনশট ডার্ক (Calm)", "গাঢ়", "কালো-সোনালি", "সাদা", "সবুজ", "বেগুনি")
        button("থিম বেছে নিন") {
            AlertDialog.Builder(this).setItems(names) { _, i ->
                prefs.edit().putInt("theme", i).apply()
            }.show()
        }

        fun slider(t: String, key: String, min: Int, max: Int, def: Int) {
            box.addView(TextView(this).apply { text = t; textSize = 16f })
            box.addView(SeekBar(this).apply {
                this.max = max - min
                progress = prefs.getInt(key, def) - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                        if (u) prefs.edit().putInt(key, p + min).apply()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            })
        }

        slider("লেখার আকার", "font", 16, 32, 23)
        slider("কিবোর্ডের উচ্চতা", "height", 42, 66, 50)

        button("১. মাইকের অনুমতি দিন") {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 1)
        }
        button("স্ক্রিনশট দেখার অনুমতি দিন") {
            requestPermissions(
                arrayOf(
                    if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES
                    else android.Manifest.permission.READ_EXTERNAL_STORAGE
                ), 3
            )
        }
        button("২. কিবোর্ড চালু করুন") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        button("৩. এই কিবোর্ড বেছে নিন") {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        }
        button("শর্টকাট ইমপোর্ট করুন (.zip / .txt)") {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 4
            )
        }

        info = TextView(this).apply { textSize = 15f; setPadding(0, 20, 0, 20) }
        box.addView(info)

        toggle("একটানা ভয়েস", "continuous", true)
        toggle("নিজে থেকে দাঁড়ি", "punct", true)
        toggle("সংখ্যার সারি", "numbers", false)
        toggle("ভাইব্রেশন", "vibrate", true)

        setContentView(ScrollView(this).apply { addView(box) })
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data ?: return
        if (req == 4 && res == RESULT_OK) {
            info.text = try {
                val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                val text = if (bytes.size > 1 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
                    val z = ZipInputStream(bytes.inputStream())
                    val all = StringBuilder()
                    while (z.nextEntry != null) all.append(z.readBytes().decodeToString()).append('\n')
                    all.toString()
                } else bytes.decodeToString()
                val lines = text.lines().filter { !it.startsWith("#") && it.split('\t').size > 1 }
                check(lines.isNotEmpty()) { "ফাইলে শর্টকাট পাওয়া যায়নি" }
                File(filesDir, "short.tsv").writeText(lines.joinToString("\n"))
                "${lines.size}টি শর্টকাট ইমপোর্ট হয়েছে"
            } catch (e: Exception) {
                "হয়নি: ${e.message}"
            }
        }
    }
}
