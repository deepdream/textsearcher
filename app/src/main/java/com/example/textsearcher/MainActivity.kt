package com.example.textsearcher

import android.content.ClipData
import android.widget.Button
import android.widget.TextView
import java.nio.charset.Charset
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract.Document
import android.util.Log
import java.io.IOException
import java.io.InputStream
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
                try {
                    // 新增可读性检查
                    contentResolver.openInputStream(uri)?.use { stream ->
                        // 尝试读取少量数据验证可读性
                        val buffer = ByteArray(128)
                        val bytesRead = stream.read(buffer)
                        if (bytesRead == -1) {
                            throw IOException("空文件或读取失败")
                        }
                    }
                    
                    // 原有代码
                    selectedFileUri = uri
                    tvFileName?.text = "已选择文件：${getFileName(uri)}"
                    tvFileName?.visibility = android.view.View.VISIBLE
                    Toast.makeText(this, "文件已选择", Toast.LENGTH_SHORT).show()
                    
                } catch (e: Exception) {
                    // 处理读取异常
                    selectedFileUri = null
                    tvFileName?.visibility = android.view.View.GONE
                    Toast.makeText(
                        this, 
                        "文件不可读: ${e.message ?: "未知错误"}\n请重新选择文件", 
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvFileName = findViewById(R.id.tvFileName)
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
                
                Log.d("SEARCH_DEBUG", "完整内容长度：${content.length}") // 添加调试日志
                Log.d("SEARCH_DEBUG", "前200字符预览：${content.take(200)}")
                
                foundText = findTextBetween(content, startText, endText)
                
                // 添加更多调试信息
                Log.d("SEARCH_DEBUG", "搜索完成，结果长度：${foundText.length}")
                
                if (foundText.isNotEmpty()) {
                    tvResult.text = "找到文本：\n$foundText"
                    tvResult.visibility = android.view.View.VISIBLE
                    btnCopy.visibility = android.view.View.VISIBLE
                } else {
                    // 增强错误提示
                    val hasStart = content.contains(startText)
                    val hasEnd = content.contains(endText)
                    val errorMsg = when {
                        !hasStart && !hasEnd -> "起始和结束文本均未找到"
                        !hasStart -> "未找到起始文本"
                        !hasEnd -> "未找到结束文本"
                        else -> "起始结束文本之间无内容"
                    }
                    Toast.makeText(this, errorMsg, Toast.LENGTH_LONG).show()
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
        return try {
            contentResolver.openInputStream(uri)?.use { inputStream ->
                // 包装成带缓冲的输入流以确保mark/reset可用
                val bufferedStream = inputStream.buffered()
                val charset = detectCharset(bufferedStream)
                val reader = BufferedReader(InputStreamReader(bufferedStream, charset))
                
                val contentBuilder = StringBuilder()
                val buffer = CharArray(4096)
                
                try {
                    var read: Int
                    while (reader.read(buffer).also { read = it } != -1) {
                        contentBuilder.append(buffer, 0, read)
                    }
                } catch (e: Exception) {
                    throw IOException("读取文件内容时出错: ${e.message}")
                }
                
                val content = contentBuilder.toString()
                Log.d("FILE_CONTENT", "前200字符预览：${content.take(200)}") // 添加这行
                return content
            } ?: throw IOException("无法打开文件流")
        } catch (e: Exception) {
            throw IOException("文件处理失败: ${e.message}\nURI: $uri")
        }
    }

    private fun detectCharset(inputStream: InputStream): Charset {
        val markableStream = inputStream.markSupported().let { 
            if (!it) inputStream.buffered() else inputStream 
        }
        
        // 增加BOM检测字节数到4个
        val bomBuffer = ByteArray(4)
        try {
            markableStream.mark(4)
            val bytesRead = markableStream.read(bomBuffer)
            
            return when {
                bytesRead >= 3 && bomBuffer[0] == 0xEF.toByte() && bomBuffer[1] == 0xBB.toByte() && bomBuffer[2] == 0xBF.toByte() -> {
                    markableStream.reset()
                    Charsets.UTF_8
                }
                bytesRead >= 4 && bomBuffer[0] == 0xFF.toByte() && bomBuffer[1] == 0xFE.toByte() 
                    && bomBuffer[2] == 0x00.toByte() && bomBuffer[3] == 0x00.toByte() -> {
                    Charset.forName("UTF-32LE")
                }
                bytesRead >= 4 && bomBuffer[0] == 0x00.toByte() && bomBuffer[1] == 0x00.toByte() 
                    && bomBuffer[2] == 0xFE.toByte() && bomBuffer[3] == 0xFF.toByte() -> {
                    Charset.forName("UTF-32BE")
                }
                bytesRead >= 2 && bomBuffer[0] == 0xFE.toByte() && bomBuffer[1] == 0xFF.toByte() -> Charset.forName("UTF-16BE")
                bytesRead >= 2 && bomBuffer[0] == 0xFF.toByte() && bomBuffer[1] == 0xFE.toByte() -> Charset.forName("UTF-16LE")
                else -> {
                    // 增强中文编码检测
                    try {
                        markableStream.reset()
                        val buffer = ByteArray(1024)
                        markableStream.read(buffer)
                        if (String(buffer, Charset.forName("GBK")).contains("的") || 
                            String(buffer, Charset.forName("GB18030")).contains("的")) {
                            return Charset.forName("GB18030")
                        }
                        return Charset.forName("UTF-8")
                    } catch (e: Exception) {
                        Charset.defaultCharset()
                    }
                }
            }
        } catch (e: Exception) {
            return Charset.defaultCharset()
        }
    }

    private fun getFileName(uri: Uri): String {
        return try {
            when (uri.scheme) {
                "file" -> uri.lastPathSegment ?: "未知文件" // 处理file://类型的URI
                "content" -> {
                    contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIndex = cursor.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
                            if (nameIndex != -1) {
                                cursor.getString(nameIndex)?.takeIf { it.isNotBlank() } ?: "未知文件"
                            } else {
                                // 尝试从URI路径解析
                                uri.path?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "未知文件"
                            }
                        } else {
                            "未知文件"
                        }
                    } ?: run {
                        // 查询失败时尝试从URI路径解析
                        uri.path?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "未知文件"
                    }
                }
                else -> uri.path?.substringAfterLast('/') ?: "未知文件"
            }
        } catch (e: Exception) {
            // 添加详细日志输出
            e.printStackTrace()
            "未知文件".also { 
                Log.e("FileNameError", "获取文件名失败: ${e.message}\nURI: $uri") 
            }
        }
    }

    private fun findTextBetween(content: String, start: String, end: String): String {
        // 添加调试日志
        Log.d("SEARCH_DEBUG", "开始搜索...")
        Log.d("SEARCH_DEBUG", "起始文本: $start")
        Log.d("SEARCH_DEBUG", "结束文本: $end")
        
        // 处理换行符
        val processedStart = start.replace("\\n", "\n")
        val processedEnd = end.replace("\\n", "\n")
        
        val escapedStart = Regex.escape(processedStart)
        val escapedEnd = Regex.escape(processedEnd)
        
        // 构建正则表达式
        val pattern = Regex(
            "$escapedStart(.*?)$escapedEnd", 
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE)
        )
        
        // 调试输出正则表达式
        Log.d("SEARCH_PATTERN", "使用正则表达式: ${pattern.pattern}")
        
        // 执行搜索
        val result = pattern.find(content)?.groupValues?.get(1)?.trim() ?: ""
        
        // 调试输出结果
        Log.d("SEARCH_RESULT", "找到内容长度: ${result.length}")
        Log.d("SEARCH_RESULT", "前100字符预览: ${result.take(100)}")
        
        return result
    }
}
