package com.example.textsearcher

import android.content.ClipData
import android.util.TypedValue
import android.widget.Button
import android.widget.TextView
import android.view.Menu
import android.view.MenuItem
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
import androidx.appcompat.widget.Toolbar
import android.os.Bundle
import com.example.textsearcher.R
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
    private lateinit var textStep1: TextView
    private lateinit var textStep2: TextView
    private lateinit var textStep3: TextView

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

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                return true
            }
            R.id.action_clear -> {
                clearInputs()
                return true
            }
            else -> return super.onOptionsItemSelected(item)
        }
    }

    private fun clearInputs() {
        // 清空所有输入框但保留文件选择
        findViewById<TextInputEditText>(R.id.etStartText).setText("")
        findViewById<TextInputEditText>(R.id.etEndText).setText("")
        tvResult.text = ""
        tvResult.visibility = android.view.View.GONE
        btnCopy.visibility = android.view.View.GONE
        Toast.makeText(this, "已清空搜索条件和结果,文件选择保留", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // 初始化工具栏 
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)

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
                
                Log.d("SEARCH_DEBUG", "完整内容长度：${content.length}")
                Log.d("SEARCH_DEBUG", "前200字符预览：${content.take(200)}")
                Log.d("SEARCH_ENCODING", "文件编码：${charset.name()}") 
                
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

        // 初始化步骤文本
        textStep1 = findViewById(R.id.text_step1)
        textStep2 = findViewById(R.id.text_step2)
        textStep3 = findViewById(R.id.text_step3)
        applyTextSizeSettings()

        btnCopy.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("搜索结果", foundText)
            clipboard.setPrimaryClip(clip)
            Toast.makeText(this, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
        }
    }

    private lateinit var charset: Charset
    
    private fun readFileWithAutoEncoding(uri: Uri): String {
        return contentResolver.openInputStream(uri)?.use { inputStream ->
            // 重要修改：使用独立缓冲流
            val bufferedStream = inputStream.buffered()
            charset = detectCharset(bufferedStream)
            
            // 重置流到起始位置（确保detectCharset已reset）
            bufferedStream.reset()
            
            val reader = BufferedReader(InputStreamReader(bufferedStream, charset))
            val contentBuilder = StringBuilder()
            val buffer = CharArray(4096)

            var read: Int
            while (reader.read(buffer).also { read = it } != -1) {
                contentBuilder.append(buffer, 0, read)
            }

            val content = contentBuilder.toString()
            Log.d("FILE_CONTENT", "实际读取长度：${content.length}") // 新增关键日志
            content
        } ?: throw IOException("无法打开文件流")
    }

    private fun detectCharset(inputStream: InputStream): Charset {
        val markableStream = if (inputStream.markSupported()) inputStream else inputStream.buffered()
        var attempt = 1

        return try {
            // 增大mark限制到1024字节
            markableStream.mark(1024)
            Log.d("CHAR_DETECT", "开始编码检测,第${attempt}次尝试")
            
            val bomBuffer = ByteArray(4)
            val bytesRead = markableStream.read(bomBuffer)

            val charset = when {
                bytesRead >= 3 && bomBuffer[0] == 0xEF.toByte() && bomBuffer[1] == 0xBB.toByte() && bomBuffer[2] == 0xBF.toByte() -> Charsets.UTF_8
                bytesRead >= 4 && bomBuffer[0] == 0xFF.toByte() && bomBuffer[1] == 0xFE.toByte() 
                    && bomBuffer[2] == 0x00.toByte() && bomBuffer[3] == 0x00.toByte() -> Charset.forName("UTF-32LE")
                bytesRead >= 4 && bomBuffer[0] == 0x00.toByte() && bomBuffer[1] == 0x00.toByte() 
                    && bomBuffer[2] == 0xFE.toByte() && bomBuffer[3] == 0xFF.toByte() -> Charset.forName("UTF-32BE")
                bytesRead >= 2 && bomBuffer[0] == 0xFE.toByte() && bomBuffer[1] == 0xFF.toByte() -> Charset.forName("UTF-16BE")
                bytesRead >= 2 && bomBuffer[0] == 0xFF.toByte() && bomBuffer[1] == 0xFE.toByte() -> Charset.forName("UTF-16LE")
                else -> {
                    // 重要修改：重置流后检测编码
                    markableStream.reset()
                    
                    // 新增调试日志
                    Log.d("CHARSET_DETECT", "开始检测中文编码...")
                    
                    val buffer = ByteArray(1024)
                    val readBytes = markableStream.read(buffer)
                    // 使用ICU库进行更可靠的编码检测
                    val detector = com.ibm.icu.text.CharsetDetector()
                    // 使用实际读取的字节创建正确长度的字节数组
                    val readBuffer = buffer.copyOfRange(0, readBytes)
                    detector.setText(readBuffer)
                    val match = detector.detect()
                    
                    // 优先检查常见编码
                    Log.d("CHAR_DETECT", "第${attempt}次编码尝试: ${match.name}")
                    attempt++
                    val detectedCharset = when (match.name.uppercase()) {
                        "GBK", "GB18030", "GB2312" -> {
                            // 使用检测到的编码进行二次验证
                            val detectedName = match.name.uppercase()
                            val gbCharset = Charset.forName(detectedName)
                            val chinesePattern = "[\u4E00-\u9FFF]".toRegex()  // 扩大汉字范围
                            
                            if (String(buffer, 0, readBytes, gbCharset).contains(chinesePattern)) {
                                gbCharset
                            } else {
                                // 添加调试日志
                                Log.d("CHARSET_VALIDATE", "$detectedName 验证失败,回退到UTF-8")
                                Charset.forName("UTF-8")
                            }
                        }
                        "UTF-8" -> Charset.forName("UTF-8")
                        else -> {
                            // 使用正则表达式匹配中文字符
                            val hasChinese = String(buffer, 0, readBytes, Charset.forName("UTF-8"))
                                .contains("[\u4E00-\u9FA5]".toRegex())
                            
                            when {
                                hasChinese -> {
                                    // 对中文编码进行优先级检查
                                    listOf("GBK", "GB18030", "GB2312", "UTF-8").firstOrNull { encoding ->
                                        runCatching {
                                            String(buffer, 0, readBytes, Charset.forName(encoding))
                                                .contains("[\u4E00-\u9FA5]".toRegex())
                                        }.getOrDefault(false)
                                    }?.let { Charset.forName(it) } ?: Charset.forName("UTF-8")
                                }
                                else -> Charset.forName("UTF-8")  // 默认使用UTF-8
                            }
                        }
                    }
                    
                    Log.d("CHARSET_DETECT", "ICU检测结果: ${match.name} 置信度: ${match.confidence}")
                    detectedCharset
                }
            }
            
            // 关键修复：必须重置流到初始位置
            markableStream.reset()
            Log.d("CHARSET_DETECT", "最终使用编码: $charset")
            charset
        } catch (e: Exception) {
            Log.e("CHARSET_ERROR", "编码检测失败: ${e.message}")
            markableStream.reset()
            Charset.defaultCharset()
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

    private fun applyTextSizeSettings() {
        val prefs = getSharedPreferences("app_settings", MODE_PRIVATE)
        val sizeMode = prefs.getString("text_size", "large") ?: "large"
        
        val type = when (sizeMode) {
            "small" -> Triple(
                R.dimen.size_title_small,
                R.dimen.size_content_small,
                R.dimen.size_button_small
            )
            else -> Triple(
                R.dimen.size_title_large,
                R.dimen.size_content_large,
                R.dimen.size_button_large
            )
        }

        // 步骤标题
        arrayOf(textStep1, textStep2, textStep3).forEach {
            it.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(type.first))
        }

        // 结果文本
        arrayOf(tvResult, tvFileName).forEach {
            it.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(type.second))
        }

        // 操作按钮
        arrayOf(btnSelectFile, btnSearch, btnCopy).forEach {
            it.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(type.third))
        }
    }

    override fun onResume() {
        super.onResume()
        applyTextSizeSettings()
    }

    private fun findTextBetween(content: String, start: String, end: String): String {
        // 添加调试日志
        Log.d("SEARCH_DEBUG", "开始搜索...")
        Log.d("SEARCH_DEBUG", "起始文本: $start")
        Log.d("SEARCH_DEBUG", "结束文本: $end")
        
        // 使用实际检测到的编码转换搜索字符
        val processedStart = start.replace("\\n", "\n").toByteArray(charset).toString(charset)
        val processedEnd = end.replace("\\n", "\n").toByteArray(charset).toString(charset)
        
        val escapedStart = Regex.escape(processedStart)
        val escapedEnd = Regex.escape(processedEnd)
        
        // 构建正则表达式，添加模糊匹配以处理编码差异
        val pattern = Regex(
            """($escapedStart.*?$escapedEnd)""", 
            setOf(RegexOption.DOT_MATCHES_ALL)
        ).also {
            Log.d("SEARCH_DEBUG", "当前正则模式:${it.pattern}")
        }
        
        // 调试输出正则表达式
        Log.d("SEARCH_PATTERN", "使用正则表达式: ${pattern.pattern}")
        //Log.d("SEARCH_RAW", "原始内容预览：${content.take(500)}")
        
        // 执行搜索并保留原始空格
        val result = pattern.find(content)?.groupValues?.get(1) ?: ""
        
        // 调试输出结果
        Log.d("SEARCH_RESULT", "找到内容长度: ${result.length}")
        Log.d("SEARCH_RESULT", "前100字符预览: ${result.take(100)}")
        
        return result
    }
}
