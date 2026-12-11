package com.example.reelsoverlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.HandlerThread
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.audio.audioclassifier.AudioClassifier
import com.google.mediapipe.tasks.audio.audioclassifier.AudioClassifier.AudioClassifierOptions
import com.google.mediapipe.tasks.components.containers.AudioData
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector.ObjectDetectorOptions
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

class MediaPipeContentEngine(private val context: Context) {

    private var objectDetector: ObjectDetector? = null
    private var audioClassifier: AudioClassifier? = null
    private var voskModel: Model? = null
    private var voskRecognizer: Recognizer? = null

    private val workerThread = HandlerThread("MPContentWorker").apply { start() }
    private val workerHandler = Handler(workerThread.looper)

    @Volatile
    private var isProcessingFrame = false

    private val animalLabels = setOf(
        "bird", "cat", "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe"
    )

    fun initializeAsync() {
        workerHandler.post {
            initObjectDetector()
            initAudioClassifier()
            initVosk()
        }
    }

    private fun initObjectDetector() {
        try {
            val base = BaseOptions.builder()
                .setModelAssetPath("efficientdet_lite0.tflite")
                .build()
            val opts = ObjectDetectorOptions.builder()
                .setBaseOptions(base)
                .setRunningMode(RunningMode.IMAGE)
                .setMaxResults(12)
                .setScoreThreshold(0.32f)
                .build()
            objectDetector = ObjectDetector.createFromOptions(context, opts)
        } catch (_: Exception) {
        }
    }

    private fun initAudioClassifier() {
        try {
            val base = BaseOptions.builder()
                .setModelAssetPath("yamnet.tflite")
                .build()
            val opts = AudioClassifierOptions.builder()
                .setBaseOptions(base)
                .setMaxResults(5)
                .setScoreThreshold(0.25f)
                .build()
            audioClassifier = AudioClassifier.createFromOptions(context, opts)
        } catch (_: Exception) {
        }
    }

    private fun initVosk() {
        try {
            val targetDir = File(context.filesDir, "vosk-model-en")
            if (!targetDir.exists() || targetDir.listFiles().isNullOrEmpty()) {
                targetDir.mkdirs()
                context.assets.open("vosk-model-en.zip").use { input ->
                    ZipInputStream(input).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val cleanName = entry.name.substringAfter("/")
                            if (cleanName.isNotEmpty()) {
                                val outFile = File(targetDir, cleanName)
                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    FileOutputStream(outFile).use { fos ->
                                        zis.copyTo(fos)
                                    }
                                }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                }
            }
            voskModel = Model(targetDir.absolutePath)
            voskRecognizer = Recognizer(voskModel, 16000.0f)
        } catch (_: Exception) {
        }
    }

    fun processFrame(bitmap: Bitmap) {
        if (isProcessingFrame) {
            bitmap.recycle()
            return
        }
        isProcessingFrame = true
        workerHandler.post {
            try {
                analyzeColors(bitmap)
                runObjectDetection(bitmap)
                SharedMediaPipeBus.notifyUpdated()
            } catch (_: Exception) {
            } finally {
                bitmap.recycle()
                isProcessingFrame = false
            }
        }
    }

    private fun analyzeColors(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return

        val stepX = (w / 48).coerceAtLeast(1)
        val stepY = (h / 84).coerceAtLeast(1)
        var total = 0
        var greenHits = 0
        var pinkPurpleHits = 0
        val hsv = FloatArray(3)

        var y = (h * 0.12).toInt()
        val maxY = (h * 0.88).toInt()
        while (y < maxY) {
            var x = (w * 0.08).toInt()
            val maxX = (w * 0.92).toInt()
            while (x < maxX) {
                val px = bmp.getPixel(x, y)
                Color.colorToHSV(px, hsv)
                val hue = hsv[0]
                val sat = hsv[1]
                val valB = hsv[2]
                total++
                if (sat > 0.25f && valB > 0.18f) {
                    if (hue in 75f..162f) {
                        greenHits++
                    }
                    if (hue in 265f..348f) {
                        pinkPurpleHits++
                    }
                }
                x += stepX
            }
            y += stepY
        }
        if (total > 0) {
            SharedMediaPipeBus.latestGreenRatio = greenHits.toFloat() / total.toFloat()
            SharedMediaPipeBus.latestPinkPurpleRatio = pinkPurpleHits.toFloat() / total.toFloat()
        }
    }

    private fun runObjectDetection(bmp: Bitmap) {
        val detector = objectDetector ?: return
        val mpImage = BitmapImageBuilder(bmp).build()
        val result = detector.detect(mpImage)
        val found = mutableSetOf<String>()
        var persons = 0
        var cats = 0
        var animals = 0
        var ball = false

        for (det in result.detections()) {
            val cat = det.categories().firstOrNull() ?: continue
            val label = cat.categoryName().lowercase().trim()
            found.add(label)
            if (label == "person") persons++
            if (label == "cat") cats++
            if (label in animalLabels) animals++
            if (label.contains("ball") || label == "frisbee" || label == "baseball bat" || label == "tennis racket") {
                ball = true
            }
        }
        SharedMediaPipeBus.latestObjects = found
        SharedMediaPipeBus.latestPersonCount = persons
        SharedMediaPipeBus.latestCatCount = cats
        SharedMediaPipeBus.latestAnimalCount = animals
        SharedMediaPipeBus.latestHasSportsBall = ball
    }

    fun processAudioPcm(pcm16: ShortArray, length: Int) {
        if (length <= 0) return
        val slice = pcm16.copyOf(length)
        workerHandler.post {
            try {
                audioClassifier?.let { classifier ->
                    val floats = FloatArray(slice.size) { i -> slice[i] / 32768.0f }
                    val audioData = AudioData.create(
                        AudioData.AudioDataFormat.builder()
                            .setNumOfChannels(1)
                            .setSampleRate(16000f)
                            .build(),
                        floats.size
                    )
                    audioData.load(floats)
                    val audioResult = classifier.classify(audioData)
                    val labels = mutableSetOf<String>()
                    for (r in audioResult.classificationResults()) {
                        for (c in r.classifications()) {
                            for (cat in c.categories()) {
                                if (cat.score() >= 0.25f) {
                                    labels.add(cat.categoryName().lowercase())
                                }
                            }
                        }
                    }
                    if (labels.isNotEmpty()) {
                        SharedMediaPipeBus.latestYamnetLabels = labels
                    }
                }

                voskRecognizer?.let { rec ->
                    val accepted = rec.acceptWaveForm(slice, slice.size)
                    val jsonStr = if (accepted) rec.result else rec.partialResult
                    val obj = JSONObject(jsonStr)
                    val text = obj.optString("text", obj.optString("partial", "")).trim()
                    if (text.isNotEmpty()) {
                        val combined = (SharedMediaPipeBus.latestTranscript + " " + text).trim()
                        SharedMediaPipeBus.latestTranscript =
                            if (combined.length > 600) combined.takeLast(600) else combined
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun shutdown() {
        workerThread.quitSafely()
        objectDetector?.close()
        audioClassifier?.close()
        voskRecognizer?.close()
        voskModel?.close()
    }
}
