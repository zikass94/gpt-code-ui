package com.example.skydrivevoice

import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Turns a spoken command plus the current screen description into a list of
 * actions, using the OpenAI Chat Completions API.
 */
class OpenAiClient(private val apiKey: String) {

    data class Plan(val actions: List<JSONObject>, val reply: String)

    /** [imageBase64] is an optional JPEG of the screen, base64 encoded (see [encodeJpeg]). */
    fun plan(utterance: String, screen: String, imageBase64: String?): Plan {
        val userContent = JSONArray().put(
            JSONObject().put("type", "text").put(
                "text",
                "Éléments cliquables:\n$screen\n\nCommande vocale: $utterance"
            )
        )
        if (imageBase64 != null) {
            userContent.put(
                JSONObject().put("type", "image_url").put(
                    "image_url",
                    JSONObject().put("url", "data:image/jpeg;base64,$imageBase64")
                )
            )
        }
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
            .put(JSONObject().put("role", "user").put("content", userContent))

        val body = JSONObject()
            .put("model", MODEL)
            .put("response_format", JSONObject().put("type", "json_object"))
            .put("messages", messages)

        val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 60_000
        }

        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        if (code !in 200..299) throw IOException("OpenAI HTTP $code: ${text.take(200)}")

        val content = JSONObject(text)
            .getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")

        val plan = JSONObject(content)
        val arr = plan.optJSONArray("actions") ?: JSONArray()
        val actions = (0 until arr.length()).map { arr.getJSONObject(it) }
        return Plan(actions, plan.optString("reply"))
    }

    companion object {
        private const val ENDPOINT = "https://api.openai.com/v1/chat/completions"
        private const val MODEL = "gpt-4.1-mini"
        private const val MAX_IMAGE_WIDTH = 1024

        /** Downscales the screenshot and returns it as base64 JPEG. */
        fun encodeJpeg(source: Bitmap): String {
            val scaled = if (source.width > MAX_IMAGE_WIDTH) {
                val h = source.height * MAX_IMAGE_WIDTH / source.width
                Bitmap.createScaledBitmap(source, MAX_IMAGE_WIDTH, h, true)
            } else {
                source
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }

        private val SYSTEM_PROMPT = """
            You control an Android phone by voice. You receive the user's spoken command
            (it may be in French, English or another language), a screenshot of the
            current screen, and a list of clickable elements. Each element is written as
            "[id] champ|élément: label" for things that can be tapped or typed into, or
            "texte: label" for plain text. Use the screenshot to understand what is on
            screen; use the ids from the list to tap.

            Reply with JSON only, in this shape:
            {"actions": [ ... ], "reply": "short confirmation in the user's language"}

            Allowed actions:
            {"type":"tap","id":N}                      tap an element by its id
            {"type":"scroll","direction":"up"|"down"}  scroll the page
            {"type":"type","text":"..."}               type into the focused text field
            {"type":"wait","ms":N}                     wait before the next action
            {"type":"back"}                            Android back button
            {"type":"home"}                            go to the home screen

            Rules: use only ids that appear in the list. Keep the plan short.
            If the command cannot be done with these actions, return an empty
            "actions" list and explain why in "reply".
        """.trimIndent()
    }
}
