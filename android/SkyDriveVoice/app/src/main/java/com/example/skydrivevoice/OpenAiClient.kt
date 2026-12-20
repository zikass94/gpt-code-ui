package com.example.skydrivevoice

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Turns a spoken command plus the current screen description into a list of
 * actions, using the OpenAI Chat Completions API.
 */
class OpenAiClient(private val apiKey: String) {

    data class Plan(val actions: List<JSONObject>, val reply: String)

    fun plan(utterance: String, screen: String): Plan {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
            .put(
                JSONObject().put("role", "user").put(
                    "content",
                    "Écran actuel:\n$screen\n\nCommande vocale: $utterance"
                )
            )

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

        private val SYSTEM_PROMPT = """
            You control an Android phone by voice. You receive the user's spoken command
            (it may be in French, English or another language) and a list of visible
            elements. Each element is written as "[id] champ|élément: label" for things
            that can be tapped or typed into, or "texte: label" for plain text.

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
