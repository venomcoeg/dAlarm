package com.venomcoeg.dalarm

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Bundle
import android.view.Surface
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.venomcoeg.dalarm.ui.FaceOvalOverlayView
import java.io.File
import java.util.Locale

/**
 * Internal selfie camera screen. Locks onto the front camera (falls back to
 * the back camera only when no front camera exists), shows a live face oval
 * guide, lets the user retake/review, and returns a cache JPEG content URI.
 * There is intentionally no gallery picker anywhere on this screen.
 *
 * Before "Pakai Foto" is enabled, the captured photo is validated offline
 * with bundled ML Kit face detection and image labeling: exactly one clear
 * face, open eyes, complete facial landmarks, and no coverings/attributes
 * such as hats, glasses, masks, veils, cigarettes or smoke.
 */
class SelfieCameraActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var faceOvalOverlay: FaceOvalOverlayView
    private lateinit var selfieGuidance: TextView
    private lateinit var cancelSelfieButton: MaterialButton
    private lateinit var captureSelfieButton: MaterialButton
    private lateinit var captureProgress: ProgressBar
    private lateinit var reviewContainer: View
    private lateinit var reviewImage: ImageView
    private lateinit var validationBanner: MaterialCardView
    private lateinit var validationMessage: TextView
    private lateinit var retakeButton: MaterialButton
    private lateinit var usePhotoButton: MaterialButton

    private var imageCapture: ImageCapture? = null
    private var faceDetector: FaceDetector? = null
    private var imageLabeler: ImageLabeler? = null
    private var isFrontCamera = true
    private var isCapturing = false
    private var isReviewing = false
    private var pendingPhotoFile: File? = null
    private var capturedPhotoFile: File? = null
    private var resultDelivered = false
    private var validationToken = 0

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCamera()
        } else {
            Toast.makeText(
                this,
                "Izin kamera diperlukan untuk mengambil foto selfie.",
                Toast.LENGTH_LONG
            ).show()
            cancelAndFinish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_selfie_camera)

        previewView = findViewById(R.id.previewView)
        faceOvalOverlay = findViewById(R.id.faceOvalOverlay)
        selfieGuidance = findViewById(R.id.selfieGuidance)
        cancelSelfieButton = findViewById(R.id.cancelSelfieButton)
        captureSelfieButton = findViewById(R.id.captureSelfieButton)
        captureProgress = findViewById(R.id.captureProgress)
        reviewContainer = findViewById(R.id.reviewContainer)
        reviewImage = findViewById(R.id.reviewImage)
        validationBanner = findViewById(R.id.validationBanner)
        validationMessage = findViewById(R.id.validationMessage)
        retakeButton = findViewById(R.id.retakeButton)
        usePhotoButton = findViewById(R.id.usePhotoButton)

        cancelSelfieButton.setOnClickListener { cancelAndFinish() }
        captureSelfieButton.setOnClickListener { capturePhoto() }
        retakeButton.setOnClickListener { retakePhoto() }
        usePhotoButton.setOnClickListener { usePhoto() }

        initSelfieValidators()

        val restoredReviewPath = savedInstanceState?.getString(KEY_CAPTURED_PHOTO_PATH)
        val restoredFrontCamera = savedInstanceState?.getBoolean(KEY_IS_FRONT_CAMERA, true) ?: true
        val restoredFile = restoredReviewPath?.takeIf { it.isNotBlank() }?.let(::File)
        if (restoredFile != null && restoredFile.exists() && restoredFile.length() > 0L) {
            isFrontCamera = restoredFrontCamera
            capturedPhotoFile = restoredFile
            showReview(restoredFile)
            return
        }

        if (hasCameraPermission()) {
            startCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun initSelfieValidators() {
        val faceOptions = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .build()
        faceDetector = FaceDetection.getClient(faceOptions)

        val labelerOptions = ImageLabelerOptions.Builder()
            .setConfidenceThreshold(ATTRIBUTE_CONFIDENCE_THRESHOLD)
            .build()
        imageLabeler = ImageLabeling.getClient(labelerOptions)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_CAPTURED_PHOTO_PATH, capturedPhotoFile?.absolutePath)
        outState.putBoolean(KEY_IS_FRONT_CAMERA, isFrontCamera)
    }

    override fun onDestroy() {
        validationToken++
        runCatching { faceDetector?.close() }
        runCatching { imageLabeler?.close() }
        faceDetector = null
        imageLabeler = null
        if (isFinishing && !resultDelivered) {
            cleanupTemporaryFiles()
        }
        super.onDestroy()
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            if (isFinishing || isDestroyed) return@addListener
            try {
                val provider = providerFuture.get()
                val frontSelector = CameraSelector.DEFAULT_FRONT_CAMERA
                val backSelector = CameraSelector.DEFAULT_BACK_CAMERA
                val selectedSelector = when {
                    runCatching { provider.hasCamera(frontSelector) }.getOrDefault(false) -> {
                        isFrontCamera = true
                        frontSelector
                    }
                    runCatching { provider.hasCamera(backSelector) }.getOrDefault(false) -> {
                        // Only fall back to the back camera when no front camera exists.
                        isFrontCamera = false
                        backSelector
                    }
                    else -> {
                        Toast.makeText(
                            this,
                            "Kamera tidak tersedia di perangkat ini.",
                            Toast.LENGTH_LONG
                        ).show()
                        cancelAndFinish()
                        return@addListener
                    }
                }

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetRotation(previewView.display?.rotation ?: Surface.ROTATION_0)
                    .setJpegQuality(80)
                    .build()

                provider.unbindAll()
                provider.bindToLifecycle(this, selectedSelector, preview, capture)
                imageCapture = capture
            } catch (_: Exception) {
                Toast.makeText(
                    this,
                    "Kamera tidak dapat dibuka di perangkat ini.",
                    Toast.LENGTH_LONG
                ).show()
                cancelAndFinish()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun capturePhoto() {
        if (isCapturing || isReviewing) return
        val capture = imageCapture ?: return
        if (!hasCameraPermission()) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
            return
        }

        isCapturing = true
        captureSelfieButton.isEnabled = false
        captureSelfieButton.alpha = 0.55f
        captureProgress.visibility = View.VISIBLE

        try {
            val dir = File(cacheDir, CAMERA_CACHE_DIR).apply { mkdirs() }
            val file = File(dir, "selfie_${System.currentTimeMillis()}.jpg")
            pendingPhotoFile = file

            val options = ImageCapture.OutputFileOptions.Builder(file).build()
            capture.takePicture(
                options,
                ContextCompat.getMainExecutor(this),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        finishCaptureUi()
                        pendingPhotoFile = null
                        if (isFinishing || isDestroyed) {
                            file.delete()
                            return
                        }
                        if (!file.exists() || file.length() <= 0L) {
                            file.delete()
                            Toast.makeText(
                                this@SelfieCameraActivity,
                                "Foto gagal disimpan. Silakan coba lagi.",
                                Toast.LENGTH_LONG
                            ).show()
                            return
                        }
                        capturedPhotoFile = file
                        showReview(file)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        finishCaptureUi()
                        pendingPhotoFile = null
                        file.delete()
                        if (!isFinishing && !isDestroyed) {
                            Toast.makeText(
                                this@SelfieCameraActivity,
                                "Gagal mengambil foto. Silakan coba lagi.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            )
        } catch (_: Exception) {
            finishCaptureUi()
            pendingPhotoFile?.delete()
            pendingPhotoFile = null
            Toast.makeText(
                this,
                "Gagal mengambil foto. Silakan coba lagi.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun finishCaptureUi() {
        isCapturing = false
        captureSelfieButton.isEnabled = true
        captureSelfieButton.alpha = 1f
        captureProgress.visibility = View.GONE
    }

    // -------------------------------------------------------------------------
    // Review + offline selfie validation (ML Kit bundled models)
    // -------------------------------------------------------------------------

    private fun showReview(file: File) {
        isReviewing = true
        faceOvalOverlay.visibility = View.GONE
        selfieGuidance.visibility = View.GONE
        cancelSelfieButton.visibility = View.GONE
        captureSelfieButton.visibility = View.GONE
        captureProgress.visibility = View.GONE

        val bitmap = decodeReviewBitmap(file)
        if (bitmap == null) {
            capturedPhotoFile = null
            file.delete()
            retakePhoto()
            Toast.makeText(this, "Foto gagal dibaca. Silakan coba lagi.", Toast.LENGTH_LONG).show()
            return
        }
        reviewImage.setImageBitmap(bitmap)
        // Mirror the captured front-camera image so the review matches the live selfie preview.
        reviewImage.scaleX = if (isFrontCamera) -1f else 1f
        reviewContainer.visibility = View.VISIBLE

        val token = ++validationToken
        showValidationCheckingUi()
        runSelfieValidation(bitmap, token, file)
    }

    private fun showValidationCheckingUi() {
        validationBanner.visibility = View.VISIBLE
        validationBanner.setCardBackgroundColor(Color.parseColor("#CC1E293B"))
        validationBanner.setStrokeColor(Color.parseColor("#38BDF8"))
        validationMessage.setTextColor(Color.parseColor("#E0F2FE"))
        validationMessage.text = "Memeriksa foto selfie..."
        // "Pakai Foto" must stay hidden/disabled until validation succeeds.
        usePhotoButton.isEnabled = false
        usePhotoButton.visibility = View.GONE
    }

    private fun runSelfieValidation(bitmap: Bitmap, token: Int, file: File) {
        val detector = faceDetector
        val labeler = imageLabeler
        if (detector == null || labeler == null) {
            rejectSelfie("Pemeriksaan foto tidak tersedia. Silakan coba lagi.", token)
            return
        }

        val image = InputImage.fromBitmap(bitmap, 0)
        detector.process(image)
            .addOnSuccessListener { faces ->
                if (!isCurrentValidation(token, file)) return@addOnSuccessListener
                val faceError = validateFace(faces)
                if (faceError != null) {
                    rejectSelfie(faceError, token)
                    return@addOnSuccessListener
                }

                labeler.process(image)
                    .addOnSuccessListener { labels ->
                        if (!isCurrentValidation(token, file)) return@addOnSuccessListener
                        val detectedAttributes = labels
                            .filter { it.confidence >= ATTRIBUTE_CONFIDENCE_THRESHOLD }
                            .map { it.text }
                            .filter(::matchesAttribute)
                            .distinct()
                        if (detectedAttributes.isNotEmpty()) {
                            rejectSelfie(
                                "Terdeteksi atribut: ${detectedAttributes.joinToString(", ")}.",
                                token
                            )
                        } else {
                            acceptSelfie(token)
                        }
                    }
                    .addOnFailureListener {
                        if (isCurrentValidation(token, file)) {
                            rejectSelfie(
                                "Pemeriksaan atribut foto gagal. Silakan coba lagi.",
                                token
                            )
                        }
                    }
            }
            .addOnFailureListener {
                if (isCurrentValidation(token, file)) {
                    rejectSelfie("Pemeriksaan wajah gagal. Silakan coba lagi.", token)
                }
            }
    }

    private fun validateFace(faces: List<Face>): String? {
        if (faces.isEmpty()) return "Wajah tidak terdeteksi."
        if (faces.size > 1) {
            return "Terdeteksi lebih dari satu wajah. Pastikan hanya Anda di dalam foto."
        }

        val face = faces[0]
        val leftEyeOpen = face.leftEyeOpenProbability
        val rightEyeOpen = face.rightEyeOpenProbability
        if (leftEyeOpen == null || rightEyeOpen == null ||
            leftEyeOpen < MIN_EYE_OPEN_PROBABILITY ||
            rightEyeOpen < MIN_EYE_OPEN_PROBABILITY
        ) {
            return "Mata tertutup atau terhalang kacamata/penutup."
        }

        val missing = mutableListOf<String>()
        if (face.getLandmark(FaceLandmark.LEFT_EYE) == null) missing += "mata kiri"
        if (face.getLandmark(FaceLandmark.RIGHT_EYE) == null) missing += "mata kanan"
        if (face.getLandmark(FaceLandmark.NOSE_BASE) == null) missing += "hidung"
        val mouthMissing = listOf(
            FaceLandmark.MOUTH_LEFT,
            FaceLandmark.MOUTH_RIGHT,
            FaceLandmark.MOUTH_BOTTOM
        ).any { face.getLandmark(it) == null }
        if (mouthMissing) missing += "mulut"
        if (face.getLandmark(FaceLandmark.LEFT_CHEEK) == null) missing += "pipi kiri"
        if (face.getLandmark(FaceLandmark.RIGHT_CHEEK) == null) missing += "pipi kanan"

        if (missing.isNotEmpty()) {
            return "Bagian wajah tidak terlihat jelas: ${missing.joinToString(", ")}."
        }
        return null
    }

    private fun matchesAttribute(label: String): Boolean {
        val normalized = label.lowercase(Locale.ROOT).trim()
        return ATTRIBUTE_PATTERNS.any { (_, pattern) -> pattern.containsMatchIn(normalized) }
    }

    private fun isCurrentValidation(token: Int, file: File): Boolean =
        token == validationToken &&
            isReviewing &&
            !isFinishing &&
            !isDestroyed &&
            capturedPhotoFile == file &&
            file.exists()

    private fun acceptSelfie(token: Int) {
        if (token != validationToken || !isReviewing || isFinishing || isDestroyed) return
        validationBanner.visibility = View.VISIBLE
        validationBanner.setCardBackgroundColor(Color.parseColor("#CC14532D"))
        validationBanner.setStrokeColor(Color.parseColor("#22C55E"))
        validationMessage.setTextColor(Color.parseColor("#DCFCE7"))
        validationMessage.text = "Wajah terdeteksi jelas. Foto siap dipakai."
        usePhotoButton.isEnabled = true
        usePhotoButton.visibility = View.VISIBLE
    }

    private fun rejectSelfie(reason: String, token: Int) {
        if (token != validationToken || !isReviewing || isFinishing || isDestroyed) return
        validationBanner.visibility = View.VISIBLE
        validationBanner.setCardBackgroundColor(Color.parseColor("#CC7F1D1D"))
        validationBanner.setStrokeColor(Color.parseColor("#EF4444"))
        validationMessage.setTextColor(Color.parseColor("#FEE2E2"))
        validationMessage.text = "$SELFIE_REJECTION_MESSAGE\n$reason"
        usePhotoButton.isEnabled = false
        usePhotoButton.visibility = View.GONE
        retakeButton.text = "Ulang Foto"
    }

    private fun retakePhoto() {
        validationToken++
        capturedPhotoFile?.delete()
        capturedPhotoFile = null
        reviewImage.setImageDrawable(null)
        reviewContainer.visibility = View.GONE
        validationBanner.visibility = View.GONE
        usePhotoButton.isEnabled = false
        usePhotoButton.visibility = View.GONE
        isReviewing = false

        faceOvalOverlay.visibility = View.VISIBLE
        selfieGuidance.visibility = View.VISIBLE
        cancelSelfieButton.visibility = View.VISIBLE
        captureSelfieButton.visibility = View.VISIBLE
        finishCaptureUi()
        if (imageCapture == null && hasCameraPermission()) {
            startCamera()
        }
    }

    private fun usePhoto() {
        if (!isReviewing || usePhotoButton.visibility != View.VISIBLE) return
        val file = capturedPhotoFile
        if (file == null || !file.exists() || file.length() <= 0L) {
            retakePhoto()
            Toast.makeText(this, "Foto belum tersedia. Silakan ambil ulang.", Toast.LENGTH_LONG).show()
            return
        }
        val uri = runCatching {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        }.getOrNull()
        if (uri == null) {
            Toast.makeText(this, "Foto gagal dibagikan. Silakan ambil ulang.", Toast.LENGTH_LONG).show()
            return
        }
        resultDelivered = true
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra(EXTRA_PHOTO_URI, uri.toString())
                putExtra(EXTRA_FRONT_CAMERA, isFrontCamera)
            }
        )
        finish()
    }

    private fun cancelAndFinish() {
        cleanupTemporaryFiles()
        if (!resultDelivered) {
            setResult(RESULT_CANCELED)
        }
        finish()
    }

    private fun cleanupTemporaryFiles() {
        pendingPhotoFile?.delete()
        pendingPhotoFile = null
        if (!resultDelivered) {
            capturedPhotoFile?.delete()
            capturedPhotoFile = null
        }
    }

    private fun decodeReviewBitmap(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        val maxDimension = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxDimension / sampleSize > REVIEW_MAX_DIMENSION) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null

        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            else -> return decoded
        }
        return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    }

    companion object {
        const val EXTRA_PHOTO_URI = "extra_selfie_photo_uri"
        const val EXTRA_FRONT_CAMERA = "extra_selfie_front_camera"
        private const val CAMERA_CACHE_DIR = "camera"
        private const val KEY_CAPTURED_PHOTO_PATH = "captured_photo_path"
        private const val KEY_IS_FRONT_CAMERA = "is_front_camera"
        private const val REVIEW_MAX_DIMENSION = 1440
        private const val ATTRIBUTE_CONFIDENCE_THRESHOLD = 0.55f
        private const val MIN_EYE_OPEN_PROBABILITY = 0.30f

        private const val SELFIE_REJECTION_MESSAGE =
            "Foto ditolak! Pastikan wajah terlihat murni dan jelas tanpa topi, " +
                "kacamata, masker, cadar, rokok, atau penutup lainnya."

        private val ATTRIBUTE_KEYWORDS = listOf(
            "glasses",
            "sunglasses",
            "eyewear",
            "goggles",
            "hat",
            "cap",
            "helmet",
            "beanie",
            "headgear",
            "mask",
            "surgical mask",
            "veil",
            "niqab",
            "cigarette",
            "smoke",
            "smoking",
            "cigar",
            "vape"
        )

        // Match whole words/phrases so labels like "landscape" do not trigger "cap".
        private val ATTRIBUTE_PATTERNS: List<Pair<String, Regex>> =
            ATTRIBUTE_KEYWORDS.map { keyword ->
                keyword to Regex(
                    "(^|[^a-z0-9])${Regex.escape(keyword)}($|[^a-z0-9])"
                )
            }
    }
}
