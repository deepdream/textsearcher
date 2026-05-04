package com.example.textsearcher

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.RadioGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.textsearcher.webdav.WebDavClient
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.launch

class SettingsFragment : Fragment() {
    private lateinit var prefs: SharedPreferences

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = requireActivity().getSharedPreferences("app_settings", Context.MODE_PRIVATE)

        initTextSizeSettings(view)
        initTestConnection(view)
        loadSettings(view)
    }

    private fun initTestConnection(view: View) {
        view.findViewById<Button>(R.id.btnTestConnection).setOnClickListener {
            val server = view.findViewById<TextInputEditText>(R.id.etServer).text.toString()
            val port = view.findViewById<TextInputEditText>(R.id.etPort).text.toString()
            val protocol = if (view.findViewById<RadioGroup>(R.id.rgProtocol).checkedRadioButtonId == R.id.rbHttp) "http" else "https"
            if (server.isBlank()) {
                Toast.makeText(requireContext(), R.string.fill_server, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            saveWebDavSettings(view)
            val url = "$protocol://$server${if (port != "80" && port != "443") ":$port" else ""}"
            Toast.makeText(requireContext(), R.string.connection_testing, Toast.LENGTH_SHORT).show()
            LogManager.i("WebDAV", "测试连接: $url")
            lifecycleScope.launch {
                val client = WebDavClient(requireContext())
                try {
                    val files = client.listFiles("/")
                    LogManager.i("WebDAV", "连接成功, 根目录: ${files.size} 项")
                    Toast.makeText(requireContext(), R.string.connection_success, Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    val cls = e.javaClass.simpleName
                    val msg = e.message ?: "(无消息)"
                    LogManager.e("WebDAV", "$cls: $msg")
                    android.util.Log.e("WebDAV", "连接失败", e)
                    if (msg.contains("401") || msg.contains("403")) {
                        Toast.makeText(requireContext(), "认证失败(HTTP 401/403)，请检查用户名/密码", Toast.LENGTH_LONG).show()
                    } else if (msg.contains("UnknownHost") || msg.contains("Unable to resolve")) {
                        Toast.makeText(requireContext(), "无法解析服务器地址", Toast.LENGTH_LONG).show()
                    } else if (msg.contains("SSL") || msg.contains("cert")) {
                        Toast.makeText(requireContext(), "SSL证书错误: $msg", Toast.LENGTH_LONG).show()
                    } else if (msg.contains("timed out") || msg.contains("Timeout")) {
                        Toast.makeText(requireContext(), "连接超时，请检查服务器地址和网络", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(requireContext(), "$cls: $msg", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun saveWebDavSettings(view: View) {
        prefs.edit().apply {
            putString("server", view.findViewById<TextInputEditText>(R.id.etServer).text.toString())
            putString("port", view.findViewById<TextInputEditText>(R.id.etPort).text.toString())
            putString("protocol", if (view.findViewById<RadioGroup>(R.id.rgProtocol).checkedRadioButtonId == R.id.rbHttp) "http" else "https")
            putString("username", view.findViewById<TextInputEditText>(R.id.etUsername).text.toString())
            putString("password", view.findViewById<TextInputEditText>(R.id.etPassword).text.toString())
            putString("display_name", view.findViewById<TextInputEditText>(R.id.etDisplayName).text.toString())
        }.apply()
    }

    private fun loadSettings(view: View) {
        view.findViewById<TextInputEditText>(R.id.etServer).setText(prefs.getString("server", ""))
        view.findViewById<TextInputEditText>(R.id.etPort).setText(prefs.getString("port", "80"))
        view.findViewById<RadioGroup>(R.id.rgProtocol).check(if (prefs.getString("protocol", "http") == "http") R.id.rbHttp else R.id.rbHttps)
        view.findViewById<TextInputEditText>(R.id.etUsername).setText(prefs.getString("username", ""))
        view.findViewById<TextInputEditText>(R.id.etPassword).setText(prefs.getString("password", ""))
        view.findViewById<TextInputEditText>(R.id.etDisplayName).setText(prefs.getString("display_name", ""))
    }

    private fun initTextSizeSettings(view: View) {
        view.findViewById<RadioGroup>(R.id.rgTextSize).apply {
            check(prefs.getString("text_size", "large").let { if (it == "large") R.id.rbLarge else R.id.rbSmall })
            setOnCheckedChangeListener { _, checkedId ->
                prefs.edit().putString("text_size", if (checkedId == R.id.rbLarge) "large" else "small").apply()
                LogManager.d("Settings", "字体大小: ${if (checkedId == R.id.rbLarge) "大" else "小"}")
            }
        }
    }

    override fun onPause() {
        super.onPause()
        view?.let { saveWebDavSettings(it) }
    }
}
