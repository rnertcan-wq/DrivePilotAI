package com.mertcan.pilot.camera

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.video.Recorder
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Single-lens dashcam recorder. The driver chooses front or rear camera;
 * simultaneous dual-camera recording is hardware-dependent and is not claimed here.
 */
class DashcamActivity : ComponentActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var statusView: TextView
    private var cameraProvider: ProcessCameraProvider? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var audioPermissionGranted = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        ) {
            audioPermissionGranted =
                grants[Manifest.permission.RECORD_AUDIO] == true ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            bindCamera()
        } else {
            statusView.text = "Kamera izni olmadan kayıt başlatılamaz."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildLayout()

        val cameraGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        audioPermissionGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (cameraGranted) {
            bindCamera()
        } else {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            )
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
            setPadding(20, 16, 20, 24)
            setBackgroundColor(0xCC08131D.toInt())
        }

        statusView = TextView(this).apply {
            text = "Kamera hazırlanıyor…"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(8, 8, 8, 12)
        }
        controls.addView(statusView)

        val firstRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val recordButton = Button(this).apply {
            text = "KAYDI BAŞLAT"
            setOnClickListener { startRecording() }
        }
        val stopButton = Button(this).apply {
            text = "DURDUR"
            setOnClickListener { stopRecording() }
        }
        firstRow.addView(recordButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        firstRow.addView(stopButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        controls.addView(firstRow)

        val secondRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val switchButton = Button(this).apply {
            text = "ÖN / ARKA KAMERA"
            setOnClickListener { switchCamera() }
        }
        val closeButton = Button(this).apply {
            text = "KAPAT"
            setOnClickListener { finish() }
        }
        secondRow.addView(switchButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        secondRow.addView(closeButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        controls.addView(secondRow)

        val controlParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        )
        root.addView(controls, controlParams)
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
                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(
                            Quality.HD,
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                        )
                    )
                    .build()
                val capture = VideoCapture.withOutput(recorder)

                provider.unbindAll()
                val selector = CameraSelector.Builder()
                    .requireLensFacing(lensFacing)
                    .build()
                provider.bindToLifecycle(this, selector, preview, capture)
                videoCapture = capture

                statusView.text = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                    "Arka kamera hazır • HD kalite desteklenirse HD kayıt"
                } else {
                    "Ön kamera hazır • HD kalite desteklenirse HD kayıt"
                }
            }.onFailure {
                statusView.text = "Kamera açılamadı: ${it.message ?: "bilinmeyen hata"}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun startRecording() {
        if (recording != null) return
        val capture = videoCapture ?: run {
            statusView.text = "Kamera henüz hazır değil."
            return
        }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = "PILOT_DASHCAM_$stamp.mp4"
        runCatching {
            val pending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(
                        MediaStore.Video.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_MOVIES}/PILOT"
                    )
                }
                val mediaStoreOptions = MediaStoreOutputOptions.Builder(
                    contentResolver,
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                ).setContentValues(values).build()
                capture.output.prepareRecording(this, mediaStoreOptions)
            } else {
                val directory = File(
                    getExternalFilesDir(Environment.DIRECTORY_MOVIES),
                    "PILOT"
                ).apply { mkdirs() }
                val fileOptions = FileOutputOptions.Builder(File(directory, name)).build()
                capture.output.prepareRecording(this, fileOptions)
            }

            val recordingRequest = if (audioPermissionGranted) {
                pending.withAudioEnabled()
            } else {
                pending
            }

            recording = recordingRequest.start(ContextCompat.getMainExecutor(this)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> statusView.text = "KAYITTA • $name"
                    is VideoRecordEvent.Finalize -> {
                        recording = null
                        statusView.text = if (event.hasError()) {
                            "Kayıt hatası: ${event.error}"
                        } else {
                            "Kayıt kaydedildi: Movies/PILOT"
                        }
                    }
                }
            }
        }.onFailure {
            statusView.text = "Kayıt başlatılamadı: ${it.message ?: "izin veya depolama hatası"}"
        }
    }

    private fun stopRecording() {
        recording?.stop()
        recording = null
        statusView.text = "Kayıt durduruluyor…"
    }

    private fun switchCamera() {
        if (recording != null) {
            statusView.text = "Kamera değişimi için önce kaydı durdur."
            return
        }
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        bindCamera()
    }

    override fun onDestroy() {
        recording?.stop()
        cameraProvider?.unbindAll()
        super.onDestroy()
    }
}
