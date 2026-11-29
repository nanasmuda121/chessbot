package com.chessbot.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvPermissions: TextView
    private lateinit var tvCalibration: TextView
    private lateinit var tvEngine: TextView
    private lateinit var tvLastMove: TextView
    private lateinit var tvSuggestion: TextView
    private lateinit var tvEval: TextView
    private lateinit var tvAccuracy: TextView
    private lateinit var tvMoves: TextView
    private lateinit var tvFen: TextView
    private lateinit var tvAccuracyValue: TextView
    private lateinit var tvStrengthValue: TextView

    private lateinit var btnOverlay: MaterialButton
    private lateinit var btnAccessibility: MaterialButton
    private lateinit var btnCalibrate: MaterialButton
    private lateinit var btnStart: MaterialButton
    private lateinit var btnStop: MaterialButton

    private lateinit var switchBlack: MaterialSwitch
    private lateinit var switchFlipped: MaterialSwitch
    private lateinit var sliderAccuracy: Slider
    private lateinit var sliderStrength: Slider

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()
        loadSettings()
        wireActions()
        collectState()

        BotState.calibrated.value = Prefs.loadCalibration(this)?.valid() == true
        BotState.serviceConnected.value = BotAccessibilityService.instance != null
        refreshPermissions()
    }

    override fun onResume() {
        super.onResume()
        BotState.serviceConnected.value = BotAccessibilityService.instance != null
        BotState.calibrated.value = Prefs.loadCalibration(this)?.valid() == true
        refreshPermissions()
    }

    private fun bindViews() {
        tvStatus = findViewById(R.id.tvStatus)
        tvPermissions = findViewById(R.id.tvPermissions)
        tvCalibration = findViewById(R.id.tvCalibration)
        tvEngine = findViewById(R.id.tvEngine)
        tvLastMove = findViewById(R.id.tvLastMove)
        tvSuggestion = findViewById(R.id.tvSuggestion)
        tvEval = findViewById(R.id.tvEval)
        tvAccuracy = findViewById(R.id.tvAccuracy)
        tvMoves = findViewById(R.id.tvMoves)
        tvFen = findViewById(R.id.tvFen)
        tvAccuracyValue = findViewById(R.id.tvAccuracyValue)
        tvStrengthValue = findViewById(R.id.tvStrengthValue)

        btnOverlay = findViewById(R.id.btnOverlay)
        btnAccessibility = findViewById(R.id.btnAccessibility)
        btnCalibrate = findViewById(R.id.btnCalibrate)
        btnStart = findViewById(R.id.btnStart)
        btnStop = findViewById(R.id.btnStop)

        switchBlack = findViewById(R.id.switchBlack)
        switchFlipped = findViewById(R.id.switchFlipped)
        sliderAccuracy = findViewById(R.id.sliderAccuracy)
        sliderStrength = findViewById(R.id.sliderStrength)
    }

    private fun loadSettings() {
        val cfg = Prefs.loadConfig(this)
        switchBlack.isChecked = !cfg.playAsWhite
        switchFlipped.isChecked = cfg.flipped
        sliderAccuracy.value = cfg.accuracy.toFloat()
        sliderStrength.value = cfg.skillLevel.toFloat()
        updateSettingLabels()
    }

    private fun updateSettingLabels() {
        tvAccuracyValue.text =
            "Target akurasi: ${sliderAccuracy.value.roundToInt()}% (rentang 70-79%)"
        tvStrengthValue.text =
            "Kekuatan engine: ${sliderStrength.value.roundToInt()} / 20"
    }

    private fun wireActions() {
        btnOverlay.setOnClickListener {
            if (Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Izin overlay sudah aktif", Toast.LENGTH_SHORT).show()
            } else {
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Throwable) {
                    Toast.makeText(this, "Buka pengaturan izin overlay manual", Toast.LENGTH_LONG)
                        .show()
                }
            }
        }

        btnAccessibility.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                Toast.makeText(
                    this,
                    "Aktifkan 'ChessBot Screen & Touch'",
                    Toast.LENGTH_LONG
                ).show()
            } catch (_: Throwable) {
                Toast.makeText(this, "Buka Pengaturan > Aksesibilitas", Toast.LENGTH_LONG).show()
            }
        }

        btnCalibrate.setOnClickListener {
            val service = BotAccessibilityService.instance
            if (service == null) {
                Toast.makeText(
                    this,
                    "Aktifkan layanan aksesibilitas ChessBot dulu",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            saveConfig()
            service.startCalibration(switchFlipped.isChecked)
            Toast.makeText(
                this,
                "Buka aplikasi catur sekarang. Kalibrasi mulai 5 detik lagi.",
                Toast.LENGTH_LONG
            ).show()
        }

        btnStart.setOnClickListener {
            val service = BotAccessibilityService.instance
            if (service == null) {
                Toast.makeText(
                    this,
                    "Aktifkan layanan aksesibilitas ChessBot dulu",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(
                    this,
                    "Beri izin 'Tampil di atas aplikasi lain' dulu",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            val cfg = saveConfig()
            service.startBot(cfg)
            Toast.makeText(
                this,
                "Buka aplikasi catur. Bot mulai 5 detik lagi.",
                Toast.LENGTH_LONG
            ).show()
        }

        btnStop.setOnClickListener {
            BotAccessibilityService.instance?.stopBot()
        }

        switchBlack.setOnCheckedChangeListener { _, checked ->
            switchFlipped.isChecked = checked
            saveConfig()
        }
        switchFlipped.setOnCheckedChangeListener { _, _ ->
            saveConfig()
        }

        sliderAccuracy.addOnChangeListener { _, _, _ ->
            updateSettingLabels()
            saveConfig()
        }
        sliderStrength.addOnChangeListener { _, _, _ ->
            updateSettingLabels()
            saveConfig()
        }
    }

    private fun saveConfig(): BotConfig {
        val cfg = BotConfig(
            playAsWhite = !switchBlack.isChecked,
            flipped = switchFlipped.isChecked,
            accuracy = sliderAccuracy.value.roundToInt().coerceIn(70, 79),
            skillLevel = sliderStrength.value.roundToInt().coerceIn(1, 20),
            moveTimeMs = 600L
        )
        Prefs.saveConfig(this, cfg)
        return cfg
    }

    private fun refreshPermissions() {
        val overlayOk = Settings.canDrawOverlays(this)
        val accOk = BotState.serviceConnected.value
        tvPermissions.text =
            "Overlay: ${if (overlayOk) "aktif" else "belum"} • Aksesibilitas: ${if (accOk) "aktif" else "belum"}"
    }

    private fun collectState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { BotState.status.collect { tvStatus.text = "Status: $it" } }
                launch { BotState.lastMove.collect { tvLastMove.text = "Langkah terakhir: $it" } }
                launch { BotState.suggestion.collect { tvSuggestion.text = "Saran: $it" } }
                launch { BotState.eval.collect { tvEval.text = "Evaluasi: $it" } }
                launch { BotState.accuracy.collect { tvAccuracy.text = "Akurasi bot: $it" } }
                launch {
                    BotState.moves.collect { list ->
                        tvMoves.text = list.takeLast(12).joinToString("  ")
                    }
                }
                launch { BotState.fen.collect { tvFen.text = it } }
                launch {
                    BotState.running.collect { running ->
                        btnStart.isEnabled = !running
                        btnStop.isEnabled = running
                        btnCalibrate.isEnabled = !running
                    }
                }
                launch {
                    BotState.calibrated.collect {
                        tvCalibration.text =
                            if (it) "Papan: terkalibrasi" else "Papan: belum dikalibrasi"
                    }
                }
                launch {
                    BotState.serviceConnected.collect {
                        refreshPermissions()
                    }
                }
                launch {
                    BotState.engineReady.collect {
                        tvEngine.text =
                            if (it) "Engine: siap" else "Engine: belum aktif"
                    }
                }
            }
        }
    }
}
