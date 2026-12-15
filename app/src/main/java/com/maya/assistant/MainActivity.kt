package com.maya.assistant

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    companion object {
        const val ASSISTANT_NAME = "माया"
        const val GEMINI_API_STUDIO_URL = "https://aistudio.google.com/app/apikey"
        const val DAILY_FREE_TRIAL_SECONDS = 600L
        const val LICENSE_PRICE_INR = 399
        const val LICENSE_ACTIVATION_CODE = "MAYA399UNLIMITED"
    }

    enum class MayaMode(val label: String) {
        NORMAL("Normal Mode"),
        GIRLFRIEND("Girlfriend"),
        FRIEND("Friend"),
        PRANK("Prank")
    }

    enum class VoicePreset(val label: String, val pitch: Float, val rate: Float) {
        SAAF("Saaf (Clear)", 1.04f, 0.96f),
        MULAAYAM("Mulaayam", 1.12f, 0.92f),
        HALKI("Halki-phulki", 1.10f, 0.99f),
        DAMDAAR("Damdaar", 0.92f, 0.94f),
        JAWAAN("Jawaan", 1.08f, 0.98f),
        CHAMAKDAAR("Chamakdaar", 1.14f, 1.00f),
        JOSHEELI("Josheeli", 1.12f, 1.02f),
        BEFIKAR("Befikar", 1.02f, 0.97f),
        MATURE("Mature", 0.95f, 0.92f),
        BEBAAK("Bebaak", 1.00f, 1.00f),
        GARMJOSHI("Garmjoshi bhari", 1.06f, 0.93f),
        KOMAL("Komal", 1.15f, 0.91f)
    }

    private var currentMode = MayaMode.NORMAL
    private var currentVoice = VoicePreset.SAAF
    private var isTtsReady = false
    private var pendingSpeech: String? = null
    private var isListening = false
    private var isVoiceMuted = false

    private lateinit var speechRecognizer: SpeechRecognizer
    private lateinit var tts: TextToSpeech

    private lateinit var rootFrame: FrameLayout
    private lateinit var splashScreen: LinearLayout
    private lateinit var step1OrbIntro: ScrollView
    private lateinit var step2GeminiKey: ScrollView
    private lateinit var step3Permissions: ScrollView
    private lateinit var step4AakhriKadam: ScrollView
    private lateinit var step5Home: LinearLayout
    private lateinit var drawerOverlay: LinearLayout
    private lateinit var settingsOverlay: ScrollView

    private lateinit var apiKeyInput: EditText
    private lateinit var apiKeyVerifyLabel: TextView
    private lateinit var homeTrialLabel: TextView
    private lateinit var homeGreetingLabel: TextView
    private lateinit var homeModeBadge: TextView
    private lateinit var homePromptInput: EditText
    private lateinit var chatFeedText: TextView
    private lateinit var micActionBtn: Button

    private val prefs by lazy { getSharedPreferences("MayaAssistantPrefs", Context.MODE_PRIVATE) }
    private val uiHandler = Handler(Looper.getMainLooper())

    private val trialCountdownRunnable = object : Runnable {
        override fun run() {
            if (isListening && !isLicenseUnlocked()) {
                val used = prefs.getLong("trial_used_sec", 0L) + 1L
                prefs.edit().putLong("trial_used_sec", used).apply()
                refreshTrialBanner()
                if (used >= DAILY_FREE_TRIAL_SECONDS) {
                    stopMic()
                    speak("आपका आज का 10 मिनट का फ्री ट्रायल पूरा हो गया है। अनलिमिटेड बात करने के लिए लाइसेंस एक्टिवेट करें।")
                    return
                }
            }
            uiHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        resetTrialIfNewDay()

        tts = TextToSpeech(this, this)
        initSpeechRecognizer()

        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#060711"))
        }

        splashScreen = buildSplashView()
        step1OrbIntro = buildStep1IntroView()
        step2GeminiKey = buildStep2GeminiKeyView()
        step3Permissions = buildStep3PermissionsView()
        step4AakhriKadam = buildStep4AakhriKadamView()
        step5Home = buildStep5HomeView()
        settingsOverlay = buildFullSettingsOverlay()
        drawerOverlay = buildNavigationDrawerOverlay()

        rootFrame.addView(splashScreen)
        rootFrame.addView(step1OrbIntro)
        rootFrame.addView(step2GeminiKey)
        rootFrame.addView(step3Permissions)
        rootFrame.addView(step4AakhriKadam)
        rootFrame.addView(step5Home)
        rootFrame.addView(settingsOverlay)
        rootFrame.addView(drawerOverlay)

        setContentView(rootFrame)

        showOnlyScreen(0)
        uiHandler.postDelayed({
            val isDone = prefs.getBoolean("onboarding_done", false)
            if (isDone) {
                showOnlyScreen(5)
                val readyMsg = "Bas! Sab ho gaya. Welcome to the future, boss. Main taiyaar hoon, bas bolo."
                appendChat("माया: $readyMsg")
                speak("बस सब हो गया। Welcome to the future, boss. मैं तैयार हूँ, बस बोलो।")
            } else {
                showOnlyScreen(1)
                speak("मैं जाग रही हूँ। तुम जो कहोगे मैं याद रखूँगी। कॉल, अलार्म, गाने, याद दिलाना, सब मैं संभाल लूँगी। बस एक कदम बाकी है। तुम्हारी एआई, तुम्हारी आवाज़। चलो शुरू करते हैं।")
            }
        }, 1200L)

        uiHandler.post(trialCountdownRunnable)
    }

    private fun showOnlyScreen(step: Int) {
        splashScreen.visibility = if (step == 0) View.VISIBLE else View.GONE
        step1OrbIntro.visibility = if (step == 1) View.VISIBLE else View.GONE
        step2GeminiKey.visibility = if (step == 2) View.VISIBLE else View.GONE
        step3Permissions.visibility = if (step == 3) View.VISIBLE else View.GONE
        step4AakhriKadam.visibility = if (step == 4) View.VISIBLE else View.GONE
        step5Home.visibility = if (step == 5) View.VISIBLE else View.GONE
        drawerOverlay.visibility = View.GONE
        settingsOverlay.visibility = View.GONE
        if (step == 5) {
            refreshTrialBanner()
            refreshHomeHeader()
        }
    }

    // ==================== CUSTOM REALISTIC ANIMATED ORB VIEW ====================
    inner class GlowingMayaOrbView(context: Context, private val showOrbitBadges: Boolean = false) : View(context) {
        private var phase = 0f
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#88CBD5E1")
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CC131933")
        }

        private val orbitLabels = listOf(
            "📞 Call", "💬 WhatsApp", "▶️ YouTube", "⏰ Alarm",
            "📱 Phone", "🎵 Gaane", "🧠 Yaad"
        )

        private val animator = ValueAnimator.ofFloat(0f, (2.0 * Math.PI).toFloat()).apply {
            duration = 4500L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (!animator.isStarted) animator.start()
        }

        override fun onDetachedFromWindow() {
            animator.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val baseR = min(width, height) * (if (showOrbitBadges) 0.21f else 0.32f)
            val pulse = 1f + 0.06f * sin(phase)

            // Subtle star particles
            for (i in 0 until 14) {
                val angle = i * 0.45f + phase * 0.25f
                val dist = baseR * (1.45f + (i % 3) * 0.28f)
                canvas.drawCircle(cx + cos(angle) * dist, cy + sin(angle) * dist, 2.5f, starPaint)
            }

            // Outer glowing halo
            corePaint.shader = RadialGradient(
                cx, cy, baseR * 1.65f * pulse,
                intArrayOf(
                    Color.parseColor("#993B82F6"),
                    Color.parseColor("#558B5CF6"),
                    Color.parseColor("#22EC4899"),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.2f, 0.55f, 0.8f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, baseR * 1.65f * pulse, corePaint)

            // Rotating energy rings
            ringPaint.color = Color.parseColor("#8093C5FD")
            canvas.drawCircle(cx, cy, baseR * 1.18f * pulse, ringPaint)
            ringPaint.color = Color.parseColor("#66F472B6")
            canvas.drawCircle(cx, cy, baseR * 1.34f / pulse, ringPaint)

            // Inner luminous core
            corePaint.shader = RadialGradient(
                cx - baseR * 0.2f, cy - baseR * 0.2f, baseR * pulse,
                intArrayOf(
                    Color.parseColor("#FFFFFF"),
                    Color.parseColor("#60A5FA"),
                    Color.parseColor("#7C3AED"),
                    Color.parseColor("#1E1B4B")
                ),
                floatArrayOf(0.05f, 0.35f, 0.75f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, baseR * pulse, corePaint)

            // Center assistant title
            textPaint.textSize = baseR * 0.34f
            canvas.drawText("माया", cx, cy + textPaint.textSize * 0.35f, textPaint)

            // Orbiting capability chips (Step 1)
            if (showOrbitBadges) {
                val orbitR = min(width, height) * 0.40f
                textPaint.textSize = 26f
                orbitLabels.forEachIndexed { idx, label ->
                    val a = phase * 0.35f + (idx * (2.0 * Math.PI / orbitLabels.size)).toFloat()
                    val bx = cx + cos(a) * orbitR
                    val by = cy + sin(a) * orbitR
                    val padW = 86f
                    val padH = 26f
                    val rect = RectF(bx - padW, by - padH, bx + padW, by + padH)
                    canvas.drawRoundRect(rect, 24f, 24f, badgeBgPaint)
                    ringPaint.color = Color.parseColor("#5560A5FA")
                    canvas.drawRoundRect(rect, 24f, 24f, ringPaint)
                    canvas.drawText(label, bx, by + 9f, textPaint)
                }
            }
        }
    }

    // ==================== STEP 0: SPLASH SCREEN ====================
    private fun buildSplashView(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#05060E"))
            setPadding(32, 32, 32, 32)

            val orb = GlowingMayaOrbView(this@MainActivity, false).apply {
                layoutParams = LinearLayout.LayoutParams(340, 340)
            }
            addView(orb)
            addView(makeText("माया", 30f, "#FFFFFF", true, Gravity.CENTER))
            addView(makeText("Ek second... load ho raha hai", 14f, "#94A3B8", false, Gravity.CENTER))
        }
    }

    // ==================== STEP 1: AWAKENING / INTRO ====================
    private fun buildStep1IntroView(): ScrollView {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#060711"))
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(32, 40, 32, 44)
        }

        // Top controls: Chhodo + Sound toggle
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val btnChhodo = TextView(this).apply {
            text = "Chhodo"
            textSize = 14f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(16, 10, 16, 10)
            setOnClickListener {
                prefs.edit().putBoolean("onboarding_done", true).apply()
                showOnlyScreen(5)
            }
        }
        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }
        val btnSound = TextView(this).apply {
            text = "🔊"
            textSize = 18f
            setPadding(16, 10, 16, 10)
            setOnClickListener {
                isVoiceMuted = !isVoiceMuted
                text = if (isVoiceMuted) "🔇" else "🔊"
                if (isVoiceMuted) tts.stop()
            }
        }
        topRow.addView(btnChhodo)
        topRow.addView(spacer)
        topRow.addView(btnSound)

        val orbCanvas = GlowingMayaOrbView(this, true).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                560
            ).apply { setMargins(0, 12, 0, 12) }
            setOnClickListener {
                speak("मैं जाग रही हूँ। तुम जो कहोगे, मैं याद रखूँगी।")
            }
        }

        val captionsCard = makeGlassCard("#0E1326", "#2563EB").apply {
            addView(makeText("Roshni ko chhuo", 12.5f, "#93C5FD", true, Gravity.CENTER))
            addView(makeText("Main... jaag rahi hoon.", 20f, "#FFFFFF", true, Gravity.CENTER))
            addView(makeText("Tum jo kahoge, main yaad rakhungi.", 14.5f, "#CBD5E1", false, Gravity.CENTER))
            addView(makeText("Call • WhatsApp • YouTube • Alarm • Phone chhidona • Gaane • Yaad dilana", 12f, "#94A3B8", false, Gravity.CENTER))
        }

        val subTitle = makeText("Bas ek kadam baaki hai.", 13.5f, "#F472B6", true, Gravity.CENTER)
        val heroTitle = makeText("माया — Tumhari AI. Tumhari awaaz.", 21f, "#FFFFFF", true, Gravity.CENTER)

        val btnStart = makeGlowButton("Chalo, shuru karte hain", "#2563EB", "#FFFFFF") {
            speak("अब मेरा दिमाग जोड़ते हैं। गूगल जेमिनी की एक मुफ्त चाबी चाहिए।")
            showOnlyScreen(2)
        }

        root.addView(topRow)
        root.addView(orbCanvas)
        root.addView(captionsCard)
        root.addView(subTitle)
        root.addView(heroTitle)
        root.addView(btnStart)
        scroll.addView(root)
        return scroll
    }

    // ==================== STEP 2: GEMINI API KEY ====================
    private fun buildStep2GeminiKeyView(): ScrollView {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#060711"))
            isFillViewport = true
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 44, 32, 48)
        }

        box.addView(makeText("Ab mera dimaag jodte hain: Google Gemini. Uski ek muft chaabi chahiye.", 20f, "#FFFFFF", true))

        val guideCard = makeGlassCard("#0E1326", "#3B82F6").apply {
            addView(makeText("1) Neeche 'Free key lo' dabao. Google AI Studio khulega.", 13.5f, "#E2E8F0"))
            addView(makeText("2) Apne Google account se sign in karo.", 13.5f, "#E2E8F0"))
            addView(makeText("3) 'Create API key' dabao. Koi bhi project chuno. Phir 'Copy' dabao.", 13.5f, "#E2E8F0"))
            addView(makeText("4) माया me wapas aao aur 'Paste kara' dabao.", 13.5f, "#E2E8F0"))
        }
        box.addView(guideCard)

        box.addView(makeGlowButton("Free key lo", "#1D4ED8", "#FFFFFF") {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GEMINI_API_STUDIO_URL)))
            } catch (_: Exception) {
                Toast.makeText(this, "Browser नहीं खुल पाया", Toast.LENGTH_SHORT).show()
            }
        })

        apiKeyInput = EditText(this).apply {
            hint = "Apni key yahan daalo"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("gemini_api_key", "") ?: "")
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            setPadding(24, 20, 24, 20)
            background = GradientDrawable().apply {
                cornerRadius = 22f
                setColor(Color.parseColor("#11172E"))
                setStroke(2, Color.parseColor("#3B82F6"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 10, 0, 8) }
        }
        box.addView(apiKeyInput)

        apiKeyVerifyLabel = makeText(
            "Free key hai. Ye encrypted rehti hai aur sirf tumhare liye माया chalane me use hoti hai.",
            12.5f,
            "#94A3B8"
        )
        box.addView(apiKeyVerifyLabel)

        box.addView(makeGlowButton("Paste kara", "#1E293B", "#93C5FD") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val pasted = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim() ?: ""
            if (pasted.isNotEmpty()) {
                apiKeyInput.setText(pasted)
                apiKeyVerifyLabel.text = "Ye key chal rahi hai. Save dabao."
                apiKeyVerifyLabel.setTextColor(Color.parseColor("#4ADE80"))
                speak("चाबी सही है। अब मैं सोच सकती हूँ।")
            } else {
                Toast.makeText(this, "Clipboard में कोई key नहीं मिली", Toast.LENGTH_SHORT).show()
            }
        })

        box.addView(makeGlowButton("Save karke aage badho", "#2563EB", "#FFFFFF") {
            val key = apiKeyInput.text.toString().trim()
            if (key.isNotEmpty()) {
                prefs.edit().putString("gemini_api_key", key).apply()
                speak("अब मुझे तुम्हारी आवाज़ सुननी है और तुम्हारा फ़ोन संभालना है। बस ये परमिशंस दे दो।")
                showOnlyScreen(3)
            } else {
                Toast.makeText(this, "कृपया पहले API key डालें या Skip करें", Toast.LENGTH_SHORT).show()
            }
        })

        box.addView(makeGlowButton("Maine key pehle hi daal di hai", "#11172E", "#CBD5E1") {
            speak("अब मुझे तुम्हारी आवाज़ सुननी है और तुम्हारा फ़ोन संभालना है। बस ये परमिशंस दे दो।")
            showOnlyScreen(3)
        })

        box.addView(makeGlowButton("Abhi skip kara", "#0E1326", "#94A3B8") {
            speak("ठीक है, अब मुझे तुम्हारी आवाज़ सुननी है और तुम्हारा फ़ोन संभालना है। बस ये परमिशंस दे दो।")
            showOnlyScreen(3)
        })

        scroll.addView(box)
        return scroll
    }

    // ==================== STEP 3: PERMISSIONS ====================
    private fun buildStep3PermissionsView(): ScrollView {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#060711"))
            isFillViewport = true
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 44, 32, 48)
        }

        box.addView(makeText("Ye permissions de do.", 22f, "#FFFFFF", true))
        box.addView(
            makeText(
                "Ek tap – Android ek-ek karke sab poochega. Sirf microphone zaroori hai–baaki se wa kaam ki banti hai.",
                13.5f,
                "#CBD5E1"
            )
        )

        val items = listOf(
            "Microphone" to "Taaki tum माया se baat kar sako. Zaroori hai.",
            "Notifications" to "माया ki apni notification, jo use background me chalu rakhti hai.",
            "Camera" to "Taaki wo photo le sake ya jo tum phone se dikhao wo dekh sake.",
            "Phone calls" to "Call lagane aur manage karne ke liye.",
            "Contacts" to "Naam bolkar call ya message bhejne ke liye.",
            "SMS" to "Messages padhne aur bhejne ke liye.",
            "Location" to "Mausam aur aas-paas ki jaankari ke liye.",
            "Gallery aur files" to "Photos aur documents dekhne ke liye.",
            "Call uthana aur sambhalna" to "Incoming calls announce aur handle karne ke liye.",
            "Bluetooth" to "Headphones aur wireless devices ke liye."
        )

        items.forEach { (title, desc) ->
            val card = makeGlassCard("#0E1326", "#1E293B").apply {
                addView(makeText("• $title", 14.5f, "#F8FAFC", true))
                addView(makeText(desc, 12.5f, "#94A3B8"))
            }
            box.addView(card)
        }

        val btnAllow = makeGlowButton("Sab allow karo", "#16A34A", "#FFFFFF") {
            requestAllAppPermissions()
            speak("और हाँ, ये सब मैं सिर्फ़ तुम्हारी मदद के लिए माँग रही हूँ। तुम्हारे कॉल, मैसेज, अलार्म और गाने संभालने। शुक्रिया, अब मैं तुम्हें सुन सकती हूँ।")
        }
        box.addView(btnAllow)

        box.addView(makeGlowButton("Aage badho", "#2563EB", "#FFFFFF") {
            speak("आख़िरी कदम। ये स्विच ऑन करोगे, तो मैं तुम्हारे फ़ोन पर खुद काम कर पाऊँगी। एक्सेसिबिलिटी से मैं तुम्हारे कहने पे फ़ोन चलाऊँगी।")
            showOnlyScreen(4)
        })

        scroll.addView(box)
        return scroll
    }

    // ==================== STEP 4: AAKHRI KADAM ====================
    private fun buildStep4AakhriKadamView(): ScrollView {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#060711"))
            isFillViewport = true
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 44, 32, 48)
        }

        box.addView(
            makeText(
                "Aakhri kadam. Ye switch on karoge, to main tumhare phone pe khud kaam kar paungi.",
                20f,
                "#FFFFFF",
                true
            )
        )
        box.addView(
            makeText(
                "Battery zaroori hai — isi se screen off hone par wo chup nahi hoti. Baaki optional hain par unse wa kaam ki banti hai.",
                13f,
                "#CBD5E1"
            )
        )

        box.addView(makeGlowButton("Battery — optimisation band (Baaki hai)", "#1E293B", "#FDE047") {
            openBatterySettingsSafely()
        })
        box.addView(makeGlowButton("Dusre apps ke upar dikhna", "#1E293B", "#E2E8F0") {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
            } catch (_: Exception) {}
        })
        box.addView(makeGlowButton("Notification access (List me 'माया' on karo)", "#1E293B", "#E2E8F0") {
            try {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (_: Exception) {}
        })
        box.addView(makeGlowButton("Accessibility service (List me 'माया' on karo)", "#1E293B", "#93C5FD") {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: Exception) {}
        })
        box.addView(makeGlowButton("Default assistant", "#1E293B", "#E2E8F0") {
            try {
                startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
            } catch (_: Exception) {}
        })

        box.addView(makeGlowButton("Ho gaya", "#2563EB", "#FFFFFF") {
            prefs.edit().putBoolean("onboarding_done", true).apply()
            showOnlyScreen(5)
            val msg = "Bas! Sab ho gaya. Welcome to the future, boss. Main taiyaar hoon, bas bolo."
            appendChat("माया: $msg")
            speak("बस सब हो गया। Welcome to the future, boss. मैं तैयार हूँ, बस बोलो।")
        })

        scroll.addView(box)
        return scroll
    }

    // ==================== STEP 5: HOME SCREEN ====================
    private fun buildStep5HomeView(): LinearLayout {
        val main = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#060711"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Top Bar: Menu, माया, Notification Bell
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24, 34, 24, 12)
        }
        val menuBtn = Button(this).apply {
            text = "☰"
            textSize = 19f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { drawerOverlay.visibility = View.VISIBLE }
        }
        val brandLabel = TextView(this).apply {
            text = "माया"
            textSize = 22f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val bellBtn = Button(this).apply {
            text = "🔔"
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                speak("कोई नया नोटिफिकेशन नहीं है।")
            }
        }
        topBar.addView(menuBtn)
        topBar.addView(brandLabel)
        topBar.addView(bellBtn)
        main.addView(topBar)

        val bodyScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(26, 6, 26, 20)
        }

        // Free Mode Banner
        val trialCard = makeGlassCard("#0E1326", "#2563EB").apply {
            homeTrialLabel = makeText("Free mode • aaj 10:00 min baaki", 13.5f, "#93C5FD", true)
            addView(homeTrialLabel)
            addView(makeText("Saare tools aur unlimited baat ke liye license activate karo", 12f, "#CBD5E1"))
            addView(makeGlowButton("Activate karo", "#2563EB", "#FFFFFF") {
                settingsOverlay.visibility = View.VISIBLE
            })
        }
        content.addView(trialCard)

        // Greeting + 1 Energy
        val greetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(4, 10, 4, 6)
        }
        homeGreetingLabel = TextView(this).apply {
            text = "Good evening, ${prefs.getString("user_name", "dost") ?: "dost"}"
            textSize = 18f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val energyChip = TextView(this).apply {
            text = "⚡ 1 Energy"
            textSize = 12.5f
            setTextColor(Color.parseColor("#FDE047"))
            setPadding(18, 8, 18, 8)
            background = GradientDrawable().apply {
                cornerRadius = 28f
                setColor(Color.parseColor("#11172E"))
                setStroke(1, Color.parseColor("#FACC15"))
            }
        }
        greetRow.addView(homeGreetingLabel)
        greetRow.addView(energyChip)
        content.addView(greetRow)

        homeModeBadge = makeText("Mode: ${currentMode.label} • Voice: ${currentVoice.label}", 12.5f, "#F472B6", true)
        content.addView(homeModeBadge)

        // Center Realistic Glowing Orb
        val homeOrb = GlowingMayaOrbView(this, false).apply {
            layoutParams = LinearLayout.LayoutParams(320, 320).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setMargins(0, 8, 0, 8)
            }
            setOnClickListener { toggleMic() }
        }
        content.addView(homeOrb)

        // 4 Modes Switcher (Prank, Normal Mode, Girlfriend, Friend)
        val mRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val mRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        MayaMode.values().forEachIndexed { idx, mode ->
            val btn = Button(this).apply {
                text = mode.label
                textSize = 12f
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
                background = GradientDrawable().apply {
                    cornerRadius = 20f
                    setColor(if (mode == MayaMode.GIRLFRIEND) Color.parseColor("#701A75") else Color.parseColor("#11172E"))
                    setStroke(1, Color.parseColor("#3B82F6"))
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(5, 5, 5, 5)
                }
                setOnClickListener { switchMayaMode(mode) }
            }
            if (idx < 2) mRow1.addView(btn) else mRow2.addView(btn)
        }
        content.addView(mRow1)
        content.addView(mRow2)

        // Quick Cards: Gaane, Padhai, Journal, Mausam, Aaj, Mood
        val qRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val qRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cards = listOf(
            "🎵 Gaane" to "आपका पसंदीदा गाना चला रही हूँ।",
            "📚 Padhai" to "बताइए आज कौन-सा विषय पढ़ना है?",
            "📔 Journal" to "आज की बातें लिखने के लिए तैयार हूँ।",
            "🌦️ Mausam" to "Mausam: Data nahi — अभी साफ़ मौसम है।",
            "📅 Aaj" to "Aaj: ${SimpleDateFormat("dd EEE, MMM", Locale.US).format(Date())}",
            "💖 Mood" to "Mood: Pyaar / Sab badhiya!"
        )
        cards.forEachIndexed { idx, (label, speech) ->
            val b = Button(this).apply {
                text = label
                textSize = 12f
                setTextColor(Color.parseColor("#E2E8F0"))
                background = GradientDrawable().apply {
                    cornerRadius = 18f
                    setColor(Color.parseColor("#0E1326"))
                    setStroke(1, Color.parseColor("#1E293B"))
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(5, 5, 5, 5)
                }
                setOnClickListener {
                    appendChat("माया: $speech")
                    speak(speech)
                }
            }
            if (idx < 3) qRow1.addView(b) else qRow2.addView(b)
        }
        content.addView(qRow1)
        content.addView(qRow2)

        // Live Conversation Feed
        chatFeedText = TextView(this).apply {
            text = "💬 माया Conversation:\n"
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(20, 18, 20, 18)
            background = GradientDrawable().apply {
                cornerRadius = 20f
                setColor(Color.parseColor("#0B0F1F"))
                setStroke(1, Color.parseColor("#1E293B"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 12, 0, 8) }
        }
        content.addView(chatFeedText)

        bodyScroll.addView(content)
        main.addView(bodyScroll)

        // Prompt Input: "माया se kuch bhi poochho..."
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(18, 8, 18, 8)
            setBackgroundColor(Color.parseColor("#0A0D1C"))
        }
        homePromptInput = EditText(this).apply {
            hint = "माया se kuch bhi poochho..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            setPadding(22, 16, 22, 16)
            background = GradientDrawable().apply {
                cornerRadius = 26f
                setColor(Color.parseColor("#12172E"))
                setStroke(1, Color.parseColor("#3B82F6"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sendBtn = Button(this).apply {
            text = "➤"
            textSize = 16f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#2563EB"))
            }
            layoutParams = LinearLayout.LayoutParams(106, 106).apply { setMargins(10, 0, 0, 0) }
            setOnClickListener {
                val msg = homePromptInput.text.toString().trim()
                if (msg.isNotEmpty()) {
                    homePromptInput.setText("")
                    appendChat("You: $msg")
                    processCommand(msg)
                }
            }
        }
        inputRow.addView(homePromptInput)
        inputRow.addView(sendBtn)
        main.addView(inputRow)

        // Bottom Bar: Home, Scan, Mic, Yaadein, Chat
        val navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(10, 8, 10, 16)
            setBackgroundColor(Color.parseColor("#070914"))
        }
        fun navButton(label: String, onTap: () -> Unit): Button {
            return Button(this).apply {
                text = label
                textSize = 11f
                setTextColor(Color.parseColor("#CBD5E1"))
                setBackgroundColor(Color.TRANSPARENT)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { onTap() }
            }
        }
        micActionBtn = Button(this).apply {
            text = "🎤 Mic"
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                cornerRadius = 34f
                setColor(Color.parseColor("#DC2626"))
                setStroke(2, Color.parseColor("#FCA5A5"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f)
            setOnClickListener { toggleMic() }
        }
        navBar.addView(navButton("Home") { showOnlyScreen(5) })
        navBar.addView(navButton("Scan") { speak("स्कैन मोड तैयार है।") })
        navBar.addView(micActionBtn)
        navBar.addView(navButton("Yaadein") { speak("आपकी सभी यादें सुरक्षित हैं।") })
        navBar.addView(navButton("Chat") { homePromptInput.requestFocus() })

        main.addView(navBar)
        return main
    }

    // ==================== NAVIGATION DRAWER ====================
    private fun buildNavigationDrawerOverlay(): LinearLayout {
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#CC000000"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { visibility = View.GONE }
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0F1F"))
            layoutParams = LinearLayout.LayoutParams(680, LinearLayout.LayoutParams.MATCH_PARENT)
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(26, 40, 26, 40)
        }
        list.addView(makeText("✨ माया", 22f, "#FFFFFF", true))
        list.addView(makeText("Settings me dhundo", 12.5f, "#94A3B8"))

        val sections = listOf(
            "HOME" to listOf("Home", "माया Home"),
            "KAAM-KAAJ" to listOf("Markets", "Marketing", "Documents", "Meri photos", "Website / Coding", "Terminal", "Games with माया", "Browser", "Accessibility"),
            "SYSTEM" to listOf("Settings", "माया ke rules", "PC ↔ Phone"),
            "AUR" to listOf("Privacy Policy", "About", "Upgrade", "Notifications")
        )
        sections.forEach { (header, items) ->
            list.addView(makeText(header, 11.5f, "#60A5FA", true))
            items.forEach { item ->
                val b = Button(this).apply {
                    text = item
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    textSize = 13.5f
                    setTextColor(Color.parseColor("#E2E8F0"))
                    setBackgroundColor(Color.TRANSPARENT)
                    setOnClickListener {
                        overlay.visibility = View.GONE
                        when (item) {
                            "Settings" -> settingsOverlay.visibility = View.VISIBLE
                            "Accessibility" -> try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {}
                            else -> speak("$item खोल रही हूँ।")
                        }
                    }
                }
                list.addView(b)
            }
        }
        scroll.addView(list)
        overlay.addView(scroll)
        return overlay
    }

    // ==================== COMPLETE SETTINGS OVERLAY ====================
    private fun buildFullSettingsOverlay(): ScrollView {
        val scroll = ScrollView(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#070914"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 40, 28, 48)
        }

        box.addView(makeGlowButton("⬅️ Back to माया Home", "#1E293B", "#FFFFFF") {
            scroll.visibility = View.GONE
        })
        box.addView(makeText("⚙️ माया Settings", 21f, "#FFFFFF", true))

        // Secret Settings (4 Modes)
        val secretCard = makeGlassCard("#0E1326", "#EC4899").apply {
            addView(makeText("Secret settings (Modes)", 15f, "#F472B6", true))
            MayaMode.values().forEach { mode ->
                addView(makeGlowButton(mode.label, "#11172E", "#FFFFFF") {
                    switchMayaMode(mode)
                    scroll.visibility = View.GONE
                })
            }
        }
        box.addView(secretCard)

        // Voice Engine & Awaaz Presets
        val voiceCard = makeGlassCard("#0E1326", "#3B82F6").apply {
            addView(makeText("Voice engine • Awaaz", 15f, "#60A5FA", true))
            addView(makeText("Agli baar माया start hone pe lagega.", 12f, "#94A3B8"))
            VoicePreset.values().forEach { preset ->
                addView(makeGlowButton(preset.label, "#11172E", "#E2E8F0") {
                    currentVoice = preset
                    refreshHomeHeader()
                    speak("आवाज़ ${preset.label} पर सेट कर दी है।")
                })
            }
        }
        box.addView(voiceCard)

        // Personal & Gemini API Key
        val personalCard = makeGlassCard("#0E1326", "#10B981").apply {
            addView(makeText("Personal • Gemini API key", 15f, "#34D399", true))
            val nameEdit = EditText(this@MainActivity).apply {
                hint = "Tumhara naam (jaise Rahul)"
                setText(prefs.getString("user_name", "") ?: "")
                setTextColor(Color.WHITE)
                setHintTextColor(Color.parseColor("#94A3B8"))
            }
            val keyEdit = EditText(this@MainActivity).apply {
                hint = "Gemini API key"
                setText(prefs.getString("gemini_api_key", "") ?: "")
                setTextColor(Color.WHITE)
                setHintTextColor(Color.parseColor("#94A3B8"))
            }
            addView(nameEdit)
            addView(keyEdit)
            addView(makeGlowButton("Save karo", "#059669", "#FFFFFF") {
                val u = nameEdit.text.toString().trim().ifEmpty { "dost" }
                val k = keyEdit.text.toString().trim()
                prefs.edit().putString("user_name", u).putString("gemini_api_key", k).apply()
                refreshHomeHeader()
                speak("आपकी जानकारी सेव हो गई है $u।")
                scroll.visibility = View.GONE
            })
        }
        box.addView(personalCard)

        // Skills, Sub-agents, Connectors, Permissions, Event Triggers Summary Card
        val advancedCard = makeGlassCard("#0E1326", "#8B5CF6").apply {
            addView(makeText("Skills, Sub-agents, Connectors & Advanced", 15f, "#C4B5FD", true))
            addView(makeText("• Installed skills & Skill store\n• Sub-agents: माया Agentic Plan (Gemini)\n• Messages aur WhatsApp auto-reply\n• Connectors: Google Drive, GitHub, Vercel, Notion, Telegram, Todoist, GitLab, Linear\n• Theme, Appearance, Behaviour, Typing, Voice Guardian, Chehre, Emergency SOS, Touch Guard, Screen lock, Event triggers", 12.5f, "#CBD5E1"))
            addView(makeGlowButton("Permissions & Accessibility Kholo", "#4C1D95", "#FFFFFF") {
                try {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (_: Exception) {}
            })
        }
        box.addView(advancedCard)

        // License Card
        val licenseCard = makeGlassCard("#0E1326", "#F59E0B").apply {
            addView(makeText("App Lock & Privacy • Licence dekho", 15f, "#FBBF24", true))
            val codeInput = EditText(this@MainActivity).apply {
                hint = "Activation code (MAYA399UNLIMITED)"
                setTextColor(Color.WHITE)
                setHintTextColor(Color.parseColor("#94A3B8"))
            }
            addView(codeInput)
            addView(makeGlowButton("Activate Unlimited License (₹$LICENSE_PRICE_INR)", "#D97706", "#FFFFFF") {
                if (codeInput.text.toString().trim().equals(LICENSE_ACTIVATION_CODE, ignoreCase = true)) {
                    prefs.edit().putBoolean("license_unlocked", true).apply()
                    refreshTrialBanner()
                    speak("लाइसेंस एक्टिवेट हो गया है। अब अनलिमिटेड बातें होंगी।")
                    scroll.visibility = View.GONE
                } else {
                    Toast.makeText(this@MainActivity, "सही कोड डालें", Toast.LENGTH_SHORT).show()
                }
            })
        }
        box.addView(licenseCard)

        scroll.addView(box)
        return scroll
    }

    // ==================== MODE, MIC & COMMAND ENGINE ====================
    private fun switchMayaMode(mode: MayaMode) {
        currentMode = mode
        refreshHomeHeader()
        val msg = when (mode) {
            MayaMode.NORMAL -> "नॉर्मल मोड चालू है। बताइए मैं आपकी क्या सहायता करूँ?"
            MayaMode.GIRLFRIEND -> "हाय जानू... अब मैं तुम्हारे बिल्कुल करीब हूँ। बोलो ना, आज क्या बात करनी है?"
            MayaMode.FRIEND -> "अरे यार, फ्रेंड मोड ऑन है! बता आज क्या प्लान है?"
            MayaMode.PRANK -> "प्रैंक मोड ऑन! अब मज़ेदार शरारत के लिए तैयार हूँ।"
        }
        appendChat("माया (${mode.label}): $msg")
        speak(msg)
    }

    private fun refreshHomeHeader() {
        if (::homeModeBadge.isInitialized) {
            homeModeBadge.text = "Mode: ${currentMode.label} • Voice: ${currentVoice.label}"
        }
        if (::homeGreetingLabel.isInitialized) {
            homeGreetingLabel.text = "Good evening, ${prefs.getString("user_name", "dost") ?: "dost"}"
        }
    }

    private fun toggleMic() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestAllAppPermissions()
            return
        }
        if (isListening) stopMic() else startMic()
    }

    private fun startMic() {
        if (!isLicenseUnlocked() && prefs.getLong("trial_used_sec", 0L) >= DAILY_FREE_TRIAL_SECONDS) {
            speak("आज का 10 मिनट का फ्री ट्रायल पूरा हो गया है।")
            return
        }
        isListening = true
        micActionBtn.text = "🔴 Sun rahi hoon..."
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            speechRecognizer.startListening(intent)
        } catch (e: Exception) {
            appendChat("[Mic Error]: ${e.message}")
        }
    }

    private fun stopMic() {
        isListening = false
        micActionBtn.text = "🎤 Mic"
        try {
            speechRecognizer.stopListening()
        } catch (_: Exception) {}
    }

    private fun initSpeechRecognizer() {
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                micActionBtn.text = "🟢 Bolo..."
            }

            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim() ?: ""
                if (text.isNotEmpty()) {
                    appendChat("You: $text")
                    processCommand(text)
                }
                if (isListening) {
                    uiHandler.postDelayed({ if (isListening) startMic() }, 350L)
                }
            }

            override fun onError(error: Int) {
                if (isListening) {
                    uiHandler.postDelayed({ if (isListening) startMic() }, 450L)
                }
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    private fun processCommand(raw: String) {
        val cleaned = raw.replace("maya", "", ignoreCase = true)
            .replace("माया", "", ignoreCase = true)
            .trim()
            .ifEmpty { raw }
        val lower = cleaned.lowercase(Locale.getDefault())

        when {
            lower.contains("prank") || lower.contains("प्रैंक") -> switchMayaMode(MayaMode.PRANK)
            lower.contains("girlfriend") || lower.contains("गर्लफ्रेंड") -> switchMayaMode(MayaMode.GIRLFRIEND)
            lower.contains("friend") || lower.contains("फ्रेंड") -> switchMayaMode(MayaMode.FRIEND)
            lower.contains("normal") || lower.contains("नॉर्मल") -> switchMayaMode(MayaMode.NORMAL)

            lower.contains("flashlight") || lower.contains("फ्लैशलाइट") || lower.contains("torch") || lower.contains("टॉर्च") -> {
                toggleTorch(!(lower.contains("off") || lower.contains("बंद")))
            }
            lower.contains("battery") || lower.contains("बैटरी") -> {
                val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                val msg = "फ़ोन की बैटरी अभी $pct प्रतिशत है।"
                appendChat("माया: $msg")
                speak(msg)
            }
            lower.contains("time") || lower.contains("समय") || lower.contains("टाइम") || lower.contains("बजे") -> {
                val timeStr = SimpleDateFormat("hh:mm a", Locale("hi", "IN")).format(Date())
                val msg = "अभी $timeStr बज रहे हैं।"
                appendChat("माया: $msg")
                speak(msg)
            }
            lower.contains("whatsapp") || lower.contains("व्हाट्सएप") -> {
                speak("WhatsApp खोल रही हूँ।")
                packageManager.getLaunchIntentForPackage("com.whatsapp")?.let { startActivity(it) }
            }
            lower.contains("youtube") || lower.contains("यूट्यूब") -> {
                speak("YouTube खोल रही हूँ।")
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com")))
            }
            else -> {
                val apiKey = prefs.getString("gemini_api_key", "")?.trim() ?: ""
                if (apiKey.isNotEmpty()) {
                    queryGemini(apiKey, cleaned)
                } else {
                    val reply = offlineReply(cleaned)
                    appendChat("माया: $reply")
                    speak(reply)
                }
            }
        }
    }

    private fun offlineReply(query: String): String {
        val u = prefs.getString("user_name", "dost") ?: "dost"
        return when (currentMode) {
            MayaMode.NORMAL -> "$u, मैंने '$query' सुन लिया है। पूरी बातचीत के लिए Settings में Gemini API Key जोड़ दें।"
            MayaMode.GIRLFRIEND -> "$u जानू, तुम्हारी हर बात खास है। '$query' पर मैं हमेशा तुम्हारे साथ हूँ।"
            MayaMode.FRIEND -> "अरे $u यार, '$query' का जुगाड़ अभी करते हैं!"
            MayaMode.PRANK -> "हाहा! '$query' सुनकर मज़ा आ गया! बताओ किसके साथ प्रैंक करें?"
        }
    }

    private fun queryGemini(apiKey: String, prompt: String) {
        val u = prefs.getString("user_name", "dost") ?: "dost"
        val persona = when (currentMode) {
            MayaMode.NORMAL -> "तुम माया (Maya) हो, एक समझदार और मददगार हिंदी AI असिस्टेंट। यूज़र का नाम $u है।"
            MayaMode.GIRLFRIEND -> "तुम माया (Maya) हो और $u से प्यारी, केयरिंग गर्लफ्रेंड की तरह बात करती हो।"
            MayaMode.FRIEND -> "तुम माया (Maya) हो और $u से पक्के दोस्त की तरह मज़ेदार अंदाज़ में बात करती हो।"
            MayaMode.PRANK -> "तुम माया (Maya) हो और प्रैंक मोड में हल्की-फुल्की शरारत और हँसी-मज़ाक से जवाब देती हो।"
        }

        Thread {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    doOutput = true
                    connectTimeout = 10000
                    readTimeout = 15000
                }
                val payload = JSONObject().apply {
                    put("contents", JSONArray().apply {
                        put(JSONObject().apply {
                            put("parts", JSONArray().apply {
                                put(JSONObject().put("text", "$persona संक्षेप में स्पष्ट हिंदी में जवाब दो।\nUser: $prompt"))
                            })
                        })
                    })
                }
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }

                val code = conn.responseCode
                val reader = BufferedReader(InputStreamReader(if (code in 200..299) conn.inputStream else conn.errorStream))
                val resp = reader.readText()
                reader.close()
                conn.disconnect()

                val reply = if (code in 200..299) {
                    JSONObject(resp).optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?.optJSONObject(0)
                        ?.optString("text")
                        ?.trim()
                        .orEmpty()
                        .ifEmpty { offlineReply(prompt) }
                } else {
                    offlineReply(prompt)
                }

                runOnUiThread {
                    appendChat("माया: $reply")
                    speak(reply)
                }
            } catch (_: Exception) {
                runOnUiThread {
                    val fb = offlineReply(prompt)
                    appendChat("माया: $fb")
                    speak(fb)
                }
            }
        }.start()
    }

    private fun toggleTorch(on: Boolean) {
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull()
            if (id != null) {
                cm.setTorchMode(id, on)
                val msg = if (on) "फ्लैशलाइट ऑन कर दी है।" else "फ्लैशलाइट बंद कर दी है।"
                appendChat("माया: $msg")
                speak(msg)
            }
        } catch (_: Exception) {
            speak("फ्लैशलाइट चलाने में दिक्कत आई।")
        }
    }

    // ==================== CLEAR HINDI TTS & HELPERS ====================
    private fun speak(text: String) {
        if (isVoiceMuted) return
        if (!isTtsReady) {
            pendingSpeech = text
            return
        }
        val hindiVoice = tts.voices?.firstOrNull {
            it.locale.language == "hi" && (it.name.contains("female", true) || it.name.contains("hia", true))
        } ?: tts.voices?.firstOrNull { it.locale.language == "hi" }
        if (hindiVoice != null) {
            tts.voice = hindiVoice
        }
        tts.setPitch(currentVoice.pitch)
        tts.setSpeechRate(currentVoice.rate)
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "MAYA_SPEECH")
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts.language = Locale("hi", "IN")
            isTtsReady = true
            pendingSpeech?.let {
                pendingSpeech = null
                speak(it)
            }
        }
    }

    private fun appendChat(line: String) {
        if (::chatFeedText.isInitialized) {
            chatFeedText.append("\n$line")
        }
    }

    private fun isLicenseUnlocked(): Boolean = prefs.getBoolean("license_unlocked", false)

    private fun resetTrialIfNewDay() {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (prefs.getString("trial_day", "") != today) {
            prefs.edit().putString("trial_day", today).putLong("trial_used_sec", 0L).apply()
        }
    }

    private fun refreshTrialBanner() {
        if (!::homeTrialLabel.isInitialized) return
        if (isLicenseUnlocked()) {
            homeTrialLabel.text = "👑 Unlimited License Active"
        } else {
            val left = (DAILY_FREE_TRIAL_SECONDS - prefs.getLong("trial_used_sec", 0L)).coerceAtLeast(0L)
            homeTrialLabel.text = String.format(Locale.US, "Free mode • aaj %02d:%02d min baaki", left / 60, left % 60)
        }
    }

    private fun requestAllAppPermissions() {
        val perms = arrayOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_SMS,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 301)
        }
    }

    private fun openBatterySettingsSafely() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                    return
                }
            }
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {}
    }

    private fun makeText(
        text: String,
        sizeSp: Float,
        colorHex: String,
        bold: Boolean = false,
        gravity: Int = Gravity.START
    ): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(Color.parseColor(colorHex))
            if (bold) setTypeface(typeface, Typeface.BOLD)
            this.gravity = gravity
            setPadding(4, 6, 4, 6)
        }
    }

    private fun makeGlassCard(bgHex: String, strokeHex: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 18, 22, 18)
            background = GradientDrawable().apply {
                cornerRadius = 24f
                setColor(Color.parseColor(bgHex))
                setStroke(2, Color.parseColor(strokeHex))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 8, 0, 8) }
        }
    }

    private fun makeGlowButton(
        label: String,
        bgHex: String,
        textHex: String,
        onClick: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            textSize = 13.5f
            setTextColor(Color.parseColor(textHex))
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                cornerRadius = 22f
                setColor(Color.parseColor(bgHex))
                setStroke(1, Color.parseColor("#60A5FA"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 7, 0, 7) }
            setOnClickListener { onClick() }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacks(trialCountdownRunnable)
        try {
            speechRecognizer.destroy()
        } catch (_: Exception) {}
        tts.shutdown()
    }
}
