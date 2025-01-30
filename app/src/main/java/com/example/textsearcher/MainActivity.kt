package com.example.textsearcher

import android.content.ClipData
import android.widget.Button
import android.widget.TextView
import java.nio.charset.Charset
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract.OpenableColumns
import android.net.Uri
import androidx.appcompat.app.AppCompatActivity
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.textfield.TextInputEditText
import java.io.BufferedReader
import java.io.InputStreamReader

class MainActivity : AppCompatActivity() {
    private var selectedFileUri: Uri? = null
    private var foundText: String = ""

    private lateinit var btnSelectFile: Button
    private lateinit var btnSearch: Button
    private lateinit var btnCopy: Button
    private lateinit var tvResult: TextView
    private lateinit var tvFileName: TextView

    private val filePickerResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            result.data?.data?.let { uri ->
                selectedFileUri = uri
                tvFileName.text = "已选择文件：${getFileName(uri)}"
                tvFileName.visibility = android.view.View.VISIBLE
                Toast.makeText(this, "文件已选择", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btnSelectFile = findViewById(R.id.btnSelectFile)
        btnSearch = findViewById(R.id.btnSearch)
        btnCopy = findViewById(R.id.btnCopy)
        tvResult = findViewById(R.id.tvResult)

        btnSelectFile.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
            }
            filePickerResult.launch(intent)
        }

        btnSearch.setOnClickListener {
            val startText = findViewById<TextInputEditText>(R.id.etStartText).text.toString()
            val endText = findViewById<TextInputEditText>(R.id.etEndText).text.toString()
            
            if (selectedFileUri == null) {
                Toast.makeText(this, "请先选择文件", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (startText.isEmpty() || endText.isEmpty()) {
                Toast.makeText(this, "请输入起始和结束文本", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            try {
                val content = readFileWithAutoEncoding(selectedFileUri!!)
                foundText = findTextBetween(content, startText, endText)
                
                if (foundText.isNotEmpty()) {
                    tvResult.text = "找到文本：\n$foundText"
                    tvResult.visibility = android.view.View.VISIBLE
                    btnCopy.visibility = android.view.View.VISIBLE
                } else {
                    Toast.makeText(this, "未找到匹配文本", Toast.LENGTH_SHORT).show()
                    tvResult.visibility = android.view.View.GONE
                    btnCopy.visibility = android.view.View.GONE
                }
            } catch (e: Exception) {
                Toast.makeText(this, "读取文件失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }

        btnCopy.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("搜索结果", foundText)
            clipboard.setPrimaryClip(clip)
            Toast.makeText(this, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
        }
    }

    private fun readFileWithAutoEncoding(uri: Uri): String {
        val inputStream = contentResolver.openInputStream(uri)
        val bytes = inputStream?.readBytes() ?: byteArrayOf()
        
        return try {
            String(bytes, Charsets.UTF_8)
        } catch (e: Exception) {
            try {
                String(bytes, Charsets.ISO_8859_1)
            } catch (e: Exception) {
                val gb2312Charset = Charset.forName("GB2312")
                String(bytes, gb2312Charset)
            }
        }
    }

    private fun getFileName(uri: Uri): String {
        var name = ""
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            cursor.moveToFirst()
            name = cursor.getString(nameIndex)
        }
        return name
    }

    private fun findTextBetween(content: String, start: String, end: String): String {
        val pattern = Regex("$start(.*?)$end", RegexOption.DOT_MATCHES_ALL)
        return pattern.find(content)?.groupValues?.get(1)?.trim() ?: ""
    }
}
