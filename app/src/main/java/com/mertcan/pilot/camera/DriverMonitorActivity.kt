package com.mertcan.pilot.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Size
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Front-camera eye-closure alert. This is a basic attention aid, not a fatigue diagnosis
 * or a replacement for breaks, driver attention or vehicle safety systems.
 */
class DriverMonitorActivity : ComponentActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var statusView: TextView
    private lateinit var detector: FaceDetector
    private lateinit var analysisExecutor: ExecutorService
    private var cameraProvider: ProcessCameraProvider? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    @Volatile private var eyesClosedSince = 0L
    @Volatile private var lastAlertAt = 0L

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) bindCamera() else statusView.text = "Kamera izni verilmedi."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildLayout()
        analysisExecutor = Executors.newSingleThreadExecutor()

        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .build()
        detector = FaceDetection.getClient(options)

        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) tts?.language = Locale.forLanguageTag("tr-TR")
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            bindCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun buildLayout() {
        val root = FrameLayout(this)
        previewView = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        root.addView(
            previewView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(18, 18, 18, 26)
            setBackgroundColor(0xCC08131D.toInt())
        }
        statusView = TextView(this).apply {
            text = "Sürücü yüzü bekleniyor…"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(8, 8, 8, 12)
        }
        controls.addView(statusView)
        controls.addView(Button(this).apply {
            text = "İZLEMEYİ KAPAT"
            setOnClickListener { finish() }
        })

        root.addView(
            controls,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        setContentView(root)
    }

    private fun bindCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            runCatching {
                val provider = providerFuture.get()
                cameraProvider = provider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(Size(480, 360))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analysis.setAnalyzer(analysisExecutor) { proxy ->
                    val mediaImage = proxy.image
                    if (mediaImage == null) {
                        proxy.close()
                        return@setAnalyzer
                    }

                    val image = InputImage.fromMediaImage(
                        mediaImage,
                        proxy.imageInfo.rotationDegrees
                    )
                    detector.process(image)
                        .addOnSuccessListener(ContextCompat.getMainExecutor(this)) { faces ->
                            val face = faces.maxByOrNull {
                                it.boundingBox.width() * it.boundingBox.height()
                            }
                            val left = face?.leftEyeOpenProbability
                            val right = face?.rightEyeOpenProbability
                            val now = System.currentTimeMillis()

                            if (face == null) {
                                eyesClosedSince = 0L
                                statusView.text = "Yüz algılanamadı • Kameraya doğru bak"
                            } else if (left == null || right == null) {
                                eyesClosedSince = 0L
                                statusView.text = "Göz açıklığı ölçülemiyor • Işığı ve kamera açısını kontrol et"
                            } else if (left < EYES_CLOSED_THRESHOLD && right < EYES_CLOSED_THRESHOLD) {
                                if (eyesClosedSince == 0L) eyesClosedSince = now
                                val closedFor = now - eyesClosedSince
                                statusView.text = "Göz kapanması algılandı • ${closedFor / 1000.0}s"
                                if (closedFor >= ALERT_AFTER_MS && now - lastAlertAt >= ALERT_COOLDOWN_MS) {
                                    lastAlertAt = now
                                    statusView.text = "DİKKAT • Güvenli bir yerde mola ver"
                                    if (ttsReady) {
                                        tts?.speak(
                                            "Dikkatini yola ver. Güvenli bir yerde mola ver.",
                                            TextToSpeech.QUEUE_FLUSH,
                                            null,
                                            "pilot_eye_alert"
                                        )
                                    }
                                }
                            } else {
                                eyesClosedSince = 0L
                                statusView.text = "Sürücü takibi aktif • Gözler açık"
                            }
                        }
                        .addOnFailureListener(ContextCompat.getMainExecutor(this)) {
                            statusView.text = "Yüz analizi başarısız: ${it.message ?: "hata"}"
                        }
                        .addOnCompleteListener { proxy.close() }
                }

                provider.unbindAll()
                provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    preview,
                    analysis
                )
                statusView.text = "Sürücü takibi aktif • Kameraya bak"
            }.onFailure {
                statusView.text = "Ön kamera açılamadı: ${it.message ?: "bilinmeyen hata"}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onDestroy() {
        cameraProvider?.unbindAll()
        if (::detector.isInitialized) detector.close()
        if (::analysisExecutor.isInitialized) analysisExecutor.shutdown()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val EYES_CLOSED_THRESHOLD = 0.2f
        private const val ALERT_AFTER_MS = 2_000L
        private const val ALERT_COOLDOWN_MS = 12_000L
    }
}
