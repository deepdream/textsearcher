package com.example.textsearcher

import android.content.SharedPreferences
import android.os.Bundle
import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.textsearcher.webdav.WebDavClient
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.TextInputEditText
import android.widget.Button
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {
    private lateinit var prefs: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        prefs = getSharedPreferences("app_settings", MODE_PRIVATE)

        initTextSizeSettings()

        findViewById<android.widget.Button>(R.id.btnBack).setOnClickListener {
            finish()
        }

        initFileSourceSettings()
        loadSettings()
    }

    private fun initFileSourceSettings() {
        val rgSource = findViewById<RadioGroup>(R.id.rgFileSource)
        val webdavConfig = findViewById<android.view.ViewGroup>(R.id.webdavConfig)

        rgSource.setOnCheckedChangeListener { _, checkedId ->
            val isWebDav = checkedId == R.id.rbWebDav
            webdavConfig.visibility = if (isWebDav) android.view.View.VISIBLE else android.view.View.GONE
        }

        findViewById<Button>(R.id.btnTestConnection).setOnClickListener {
            val server = findViewById<TextInputEditText>(R.id.etServer).text.toString()
            if (server.isBlank()) {
                Toast.makeText(this, R.string.fill_server, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            Toast.makeText(this, R.string.connection_testing, Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val client = WebDavClient(this@SettingsActivity)
                try {
                    client.listFiles("/")
                    Toast.makeText(this@SettingsActivity, R.string.connection_success, Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this@SettingsActivity, getString(R.string.connection_failed_prefix, e.message ?: ""), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun loadSettings() {
        val fileSource = prefs.getString("file_source", "local")
        val radioButtonId = if (fileSource == "local") R.id.rbLocal else R.id.rbWebDav
        findViewById<MaterialRadioButton>(radioButtonId).isChecked = true

        findViewById<TextInputEditText>(R.id.etServer).setText(prefs.getString("server", ""))
        findViewById<TextInputEditText>(R.id.etPort).setText(prefs.getString("port", "80"))
        findViewById<RadioGroup>(R.id.rgProtocol).check(if (prefs.getString("protocol", "http") == "http") R.id.rbHttp else R.id.rbHttps)
        findViewById<TextInputEditText>(R.id.etUsername).setText(prefs.getString("username", ""))
        findViewById<TextInputEditText>(R.id.etPassword).setText(prefs.getString("password", ""))
        findViewById<TextInputEditText>(R.id.etDisplayName).setText(prefs.getString("display_name", ""))
    }

    private fun initTextSizeSettings() {
        findViewById<RadioGroup>(R.id.rgTextSize).apply {
            check(prefs.getString("text_size", "large").let {
                if (it == "large") R.id.rbLarge else R.id.rbSmall
            })

            setOnCheckedChangeListener { _, checkedId ->
                prefs.edit().putString("text_size",
                    if (checkedId == R.id.rbLarge) "large" else "small"
                ).apply()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        prefs.edit().apply {
            putString("file_source", if (findViewById<RadioGroup>(R.id.rgFileSource).checkedRadioButtonId == R.id.rbLocal) "local" else "webdav")
            putString("server", findViewById<TextInputEditText>(R.id.etServer).text.toString())
            putString("port", findViewById<TextInputEditText>(R.id.etPort).text.toString())
            putString("protocol", if (findViewById<RadioGroup>(R.id.rgProtocol).checkedRadioButtonId == R.id.rbHttp) "http" else "https")
            putString("username", findViewById<TextInputEditText>(R.id.etUsername).text.toString())
            putString("password", findViewById<TextInputEditText>(R.id.etPassword).text.toString())
            putString("display_name", findViewById<TextInputEditText>(R.id.etDisplayName).text.toString())
        }.apply()
    }
}
