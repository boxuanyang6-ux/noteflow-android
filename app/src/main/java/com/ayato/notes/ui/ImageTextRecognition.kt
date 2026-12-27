package com.ayato.notes.ui

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

internal fun interface ChineseImageTextRecognizer {
    suspend fun recognize(file: File): String
}

internal class MlKitChineseImageTextRecognizer(context: Context) : ChineseImageTextRecognizer {
    private val appContext = context.applicationContext

    override suspend fun recognize(file: File): String = suspendCancellableCoroutine { continuation ->
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            val image = InputImage.fromFilePath(appContext, Uri.fromFile(file))
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    recognizer.close()
                    continuation.resume(result.text)
                }
                .addOnFailureListener { error ->
                    recognizer.close()
                    continuation.resumeWithException(error)
                }
            continuation.invokeOnCancellation { recognizer.close() }
        } catch (error: Exception) {
            recognizer.close()
            continuation.resumeWithException(error)
        }
    }
}

internal data class OcrInsertion(val text: String, val selectionStart: Int, val selectionEnd: Int)

internal fun insertRecognizedText(body: String, selectionStart: Int, selectionEnd: Int, recognizedText: String): OcrInsertion? {
    val recognized = recognizedText.trim()
    if (recognized.isEmpty()) return null
    val start = minOf(selectionStart, selectionEnd).coerceIn(0, body.length)
    val end = maxOf(selectionStart, selectionEnd).coerceIn(start, body.length)
    if (body.isEmpty()) return OcrInsertion(recognized, recognized.length, recognized.length)

    val before = body.substring(0, start)
    val after = body.substring(end)
    val leading = if (before.isNotEmpty() && !before.endsWith('\n')) "\n\n" else ""
    val trailing = if (after.isNotEmpty() && !after.startsWith('\n')) "\n\n" else ""
    val inserted = leading + recognized + trailing
    val updated = before + inserted + after
    val caret = before.length + leading.length + recognized.length
    return OcrInsertion(updated, caret, caret)
}
