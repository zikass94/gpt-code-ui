package com.example.skydrivevoice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var keyField: EditText
    private var controller: VoiceController? = null

    private val prefs by lazy { getSharedPreferences("skydrive", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        keyField = EditText(this).apply {
            hint = "Clé API OpenAI"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("api_key", ""))
        }
        status = TextView(this).apply { text = "Prêt" }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            addView(keyField, matchWrap())
            addView(button("Enregistrer la clé") {
                prefs.edit().putString("api_key", keyField.text.toString().trim()).apply()
                status.text = "Clé enregistrée"
            })
            addView(button("1. Activer le service d'accessibilité") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            addView(button("2. Démarrer l'écoute") {
                start(prefs.getString("api_key", "").orEmpty())
            })
            addView(button("Arrêter") {
                controller?.stop()
                controller = null
            })
            addView(status, matchWrap())
        }
        setContentView(root)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )

    private fun start(apiKey: String) {
        if (apiKey.isBlank()) {
            status.text = "Ajoutez votre clé API OpenAI"
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        if (ScreenControlService.instance == null) {
            status.text = "Activez d'abord le service d'accessibilité"
            return
        }
        controller?.stop()
        controller = VoiceController(applicationContext, apiKey) { msg ->
            runOnUiThread { status.text = msg }
        }.also { it.start() }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        status.text = if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            "Micro autorisé, appuyez sur « Démarrer l'écoute »"
        } else {
            "Permission micro refusée"
        }
    }
}
