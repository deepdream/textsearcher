package com.example.textsearcher

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.textsearcher.webdav.WebDavClient
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

class OperationsFragment : Fragment() {

    private var selectedFileUri: Uri? = null
    private var selectedWebDavPath: String? = null
    private var selectedWebDavName: String? = null
    private var fileSource: String = "local"
    private var foundText: String = ""

    private lateinit var btnSelectFile: Button
    private lateinit var btnSearch: Button
    private lateinit var btnCopy: Button
    private lateinit var btnClear: Button
    private lateinit var tvResult: TextView
    private lateinit var tvFileName: TextView
    private lateinit var searchProgressBar: ProgressBar
    private lateinit var charset: Charset

    private val filePickerResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                // Remember this file for next time
                requireActivity().getSharedPreferences("app_settings", Context.MODE_PRIVATE)
                    .edit().putString("last_local_dir", uri.toString()).apply()
                
                try {
                    requireActivity().contentResolver.openInputStream(uri)?.use { stream ->
                        val buffer = ByteArray(128)
                        if (stream.read(buffer) == -1) {
                            throw IOException(getString(R.string.empty_file))
                        }
                    }
                    selectedFileUri = uri
                    selectedWebDavPath = null
                    selectedWebDavName = null
                    tvFileName.text = getString(R.string.file_selected_prefix, getFileName(uri))
                    tvFileName.visibility = View.VISIBLE
                    Toast.makeText(requireContext(), R.string.file_selected_toast, Toast.LENGTH_SHORT).show()
                    LogManager.i("File", "已选择本地文件: ${getFileName(uri)}")
                } catch (e: Exception) {
                    selectedFileUri = null
                    tvFileName.visibility = View.GONE
                    val msg = getString(R.string.file_not_readable_prefix, e.message ?: getString(R.string.unknown_error))
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                    LogManager.e("File", msg)
                }
            }
        }
    }

    private val webdavPickerResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val path = result.data?.getStringExtra("webdav_path")
            val name = result.data?.getStringExtra("webdav_name")
            if (path != null) {
                selectedWebDavPath = path
                selectedWebDavName = name ?: path.substringAfterLast('/')
                selectedFileUri = null
                tvFileName.text = getString(R.string.file_selected_prefix, selectedWebDavName)
                tvFileName.visibility = View.VISIBLE
                Toast.makeText(requireContext(), R.string.file_selected_toast, Toast.LENGTH_SHORT).show()
                LogManager.i("File", "已选择WebDAV文件: $selectedWebDavName ($path)")
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_operations, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        tvFileName = view.findViewById(R.id.tvFileName)
        btnSelectFile = view.findViewById(R.id.btnSelectFile)
        btnSearch = view.findViewById(R.id.btnSearch)
        btnCopy = view.findViewById(R.id.btnCopy)
        tvResult = view.findViewById(R.id.tvResult)
        searchProgressBar = view.findViewById(R.id.searchProgressBar)
        btnClear = view.findViewById(R.id.btnClear)

        val rgFileSource = view.findViewById<RadioGroup>(R.id.rgFileSource)
        rgFileSource.setOnCheckedChangeListener { _, checkedId ->
            fileSource = if (checkedId == R.id.rbSourceWebDav) "webdav" else "local"
            selectedFileUri = null
            selectedWebDavPath = null
            selectedWebDavName = null
            tvFileName.visibility = View.GONE
            tvResult.text = ""
            tvResult.visibility = View.GONE
            btnCopy.visibility = View.GONE
            LogManager.d("File", "切换到${if (fileSource == "webdav") "WebDAV" else "本地"}文件源")
        }

        btnSelectFile.setOnClickListener {
            if (fileSource == "webdav") {
                val client = WebDavClient(requireContext())
                if (!client.isConfigured()) {
                    Toast.makeText(requireContext(), R.string.webdav_not_configured, Toast.LENGTH_LONG).show()
                    LogManager.w("WebDAV", "未配置WebDAV连接信息")
                    return@setOnClickListener
                }
                LogManager.i("WebDAV", "打开WebDAV文件浏览器")
                val intent = Intent(requireContext(), WebDavFilePickerActivity::class.java)
                webdavPickerResult.launch(intent)
            } else {
                LogManager.i("File", "打开本地文件选择器")
                val prefs = requireActivity().getSharedPreferences("app_settings", Context.MODE_PRIVATE)
                val lastDir = prefs.getString("last_local_dir", null)
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/plain", "application/epub+zip", "application/octet-stream"))
                    lastDir?.let { uriStr ->
                        try { putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse(uriStr)) } catch (_: Exception) {}
                    }
                }
                filePickerResult.launch(intent)
            }
        }

        btnSearch.setOnClickListener {
            val startText = view.findViewById<TextInputEditText>(R.id.etStartText).text.toString()
            val endText = view.findViewById<TextInputEditText>(R.id.etEndText).text.toString()

            if (selectedFileUri == null && selectedWebDavPath == null) {
                Toast.makeText(requireContext(), R.string.no_file_selected, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (startText.isEmpty() || endText.isEmpty()) {
                Toast.makeText(requireContext(), R.string.input_required, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            LogManager.i("Search", "开始搜索: '$startText' ... '$endText'")

            btnSearch.isEnabled = false
            searchProgressBar.visibility = View.VISIBLE
            tvResult.visibility = View.GONE
            btnCopy.visibility = View.GONE

            if (selectedFileUri != null) {
                try {
                    val content = readFileWithAutoEncoding(selectedFileUri!!)
                    LogManager.i("Search", "文件读取完成, 大小: ${content.length} 字符, 编码: ${charset.name()}")
                    performSearch(content, startText, endText)
                } catch (e: Exception) {
                    val msg = getString(R.string.search_failed_prefix, e.message ?: "")
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    LogManager.e("Search", msg)
                } finally {
                    searchProgressBar.visibility = View.GONE
                    btnSearch.isEnabled = true
                }
            } else {
                lifecycleScope.launch {
                    try {
                        val content = readWebDavFile(selectedWebDavPath!!)
                        LogManager.i("Search", "WebDAV文件读取完成, 大小: ${content.length} 字符, 编码: ${charset.name()}")
                        performSearch(content, startText, endText)
                    } catch (e: Exception) {
                        val msg = getString(R.string.search_failed_prefix, e.message ?: "")
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                        LogManager.e("Search", msg)
                    } finally {
                        searchProgressBar.visibility = View.GONE
                        btnSearch.isEnabled = true
                    }
                }
            }
        }

        btnCopy.setOnClickListener {
            val clipboard = requireActivity().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("搜索结果", foundText)
            clipboard.setPrimaryClip(clip)
            Toast.makeText(requireContext(), R.string.copied_toast, Toast.LENGTH_SHORT).show()
        }

        btnClear.setOnClickListener {
            view.findViewById<TextInputEditText>(R.id.etStartText).setText("")
            view.findViewById<TextInputEditText>(R.id.etEndText).setText("")
            tvResult.text = ""
            tvResult.visibility = View.GONE
            btnCopy.visibility = View.GONE
            Toast.makeText(requireContext(), R.string.clear_toast, Toast.LENGTH_SHORT).show()
        }

        applyTextSizeSettings(view)
    }

    override fun onResume() {
        super.onResume()
        view?.let { applyTextSizeSettings(it) }
    }

    private fun applyTextSizeSettings(view: View) {
        val prefs = requireActivity().getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val sizeMode = prefs.getString("text_size", "large") ?: "large"
        val type = when (sizeMode) {
            "small" -> Triple(R.dimen.size_title_small, R.dimen.size_content_small, R.dimen.size_button_small)
            else -> Triple(R.dimen.size_title_large, R.dimen.size_content_large, R.dimen.size_button_large)
        }
        arrayOf(view.findViewById<TextView>(R.id.text_step1),
            view.findViewById<TextView>(R.id.text_step2),
            view.findViewById<TextView>(R.id.text_step3)).forEach {
            it.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(type.first))
        }
        arrayOf(tvResult, tvFileName).forEach {
            it.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(type.second))
        }
        arrayOf(btnSelectFile, btnSearch, btnCopy, btnClear).forEach {
            it.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(type.third))
        }
    }

    private suspend fun readWebDavFile(path: String): String {
        val client = WebDavClient(requireContext())
        return client.getInputStream(path).use { inputStream ->
            charStreamReader(inputStream)
        }
    }

    private fun readFileWithAutoEncoding(uri: Uri): String {
        return requireActivity().contentResolver.openInputStream(uri)?.use { inputStream ->
            if (isEpub(uri)) {
                LogManager.i("EPUB", "检测到EPUB格式")
                readEpubContent(uri)
            } else {
                charStreamReader(inputStream)
            }
        } ?: throw IOException("无法打开文件流")
    }

    private fun charStreamReader(inputStream: java.io.InputStream): String {
        val bufferedStream = if (inputStream.markSupported()) inputStream
        else java.io.BufferedInputStream(inputStream).also { it.mark(65536) }
        charset = detectCharset(bufferedStream)
        bufferedStream.reset()
        val reader = BufferedReader(InputStreamReader(bufferedStream, charset))
        val contentBuilder = StringBuilder()
        val buffer = CharArray(4096)
        var read: Int
        while (reader.read(buffer).also { read = it } != -1) {
            contentBuilder.append(buffer, 0, read)
        }
        return contentBuilder.toString()
    }

    private fun isEpub(uri: Uri): Boolean {
        val name = getFileName(uri).lowercase()
        return name.endsWith(".epub")
    }

    private fun readEpubContent(uri: Uri): String {
        val contentResolver = requireActivity().contentResolver
        val inputStream = contentResolver.openInputStream(uri) ?: throw IOException("无法打开EPUB")
        return inputStream.use { extractEpubText(it) }
    }

    private fun extractEpubText(inputStream: java.io.InputStream): String {
        val sb = StringBuilder()
        val zip = ZipInputStream(inputStream)

        // Find container.xml to get OPF path
        var opfPath: String? = null
        var entry = zip.nextEntry
        while (entry != null) {
            if (entry.name == "META-INF/container.xml") {
                val containerXml = String(zip.readBytes(), Charsets.UTF_8)
                val rootfileMatch = Regex("""full-path="([^"]+)"""").find(containerXml)
                opfPath = rootfileMatch?.groupValues?.get(1)
                break
            }
            entry = zip.nextEntry
        }
        zip.closeEntry()

        if (opfPath == null) {
            LogManager.w("EPUB", "未找到OPF文件路径, 回退到全部XHTML提取")
        }

        // Collect spine item paths from OPF
        val spinePaths = mutableListOf<String>()
        if (opfPath != null) {
            val opfDir = opfPath.substringBeforeLast('/').let { if (it.isEmpty()) "" else "$it/" }
            entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == opfPath) {
                    val opfXml = String(zip.readBytes(), Charsets.UTF_8)
                    // Extract hrefs from spine items
                    val idrefs = Regex("""idref="([^"]+)"""").findAll(opfXml).map { it.groupValues[1] }.toList()
                    val items = Regex("""<item[^>]*id="([^"]*)"[^>]*href="([^"]*)"[^>]*/>""").findAll(opfXml)
                        .associate { it.groupValues[1] to it.groupValues[2] }
                    for (idref in idrefs) {
                        items[idref]?.let { spinePaths.add(opfDir + it) }
                    }
                    break
                }
                entry = zip.nextEntry
            }
            zip.closeEntry()
        }

        if (spinePaths.isEmpty()) {
            LogManager.i("EPUB", "使用全部XHTML文件")
        }

        // Reset and extract text from spine files
        val newZip = ZipInputStream(requireActivity().contentResolver.openInputStream(selectedFileUri!!) ?: return sb.toString())
        entry = newZip.nextEntry
        val foundPaths = mutableSetOf<String>()
        while (entry != null) {
            val name = entry.name
            val shouldExtract = if (spinePaths.isNotEmpty()) {
                spinePaths.any { name.endsWith(it) || it.endsWith(name) || name == it }
            } else {
                (name.endsWith(".xhtml") || name.endsWith(".html") || name.endsWith(".htm")) && !name.contains('/')
            }
            if (shouldExtract) {
                if (foundPaths.add(name)) {
                    val html = String(newZip.readBytes(), Charsets.UTF_8)
                    val text = html.replace(Regex("<[^>]+>"), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                    if (text.isNotEmpty()) {
                        sb.append(text).append("\n\n")
                    }
                }
            }
            entry = newZip.nextEntry
        }
        newZip.close()

        LogManager.i("EPUB", "提取完成: ${sb.length} 字符")
        charset = Charsets.UTF_8
        return sb.toString().trim()
    }

    private fun performSearch(content: String, startText: String, endText: String) {
        foundText = findTextBetween(content, startText, endText)

        if (foundText.isNotEmpty()) {
            tvResult.text = foundText
            tvResult.visibility = View.VISIBLE
            btnCopy.visibility = View.VISIBLE
            LogManager.i("Search", "搜索成功, 结果长度: ${foundText.length}")
        } else {
            val hasStart = content.contains(startText)
            val hasEnd = content.contains(endText)
            val errorMsg = when {
                !hasStart && !hasEnd -> getString(R.string.both_not_found)
                !hasStart -> getString(R.string.start_not_found)
                !hasEnd -> getString(R.string.end_not_found)
                else -> getString(R.string.no_content_between)
            }
            Toast.makeText(requireContext(), errorMsg, Toast.LENGTH_LONG).show()
            LogManager.w("Search", errorMsg)
            tvResult.visibility = View.GONE
            btnCopy.visibility = View.GONE
        }
    }

    private fun detectCharset(inputStream: java.io.InputStream): Charset {
        val markableStream = if (inputStream.markSupported()) inputStream else inputStream.buffered()
        return try {
            markableStream.mark(1024)
            val bomBuffer = ByteArray(4)
            val bytesRead = markableStream.read(bomBuffer)
            val detected = when {
                bytesRead >= 3 && bomBuffer[0] == 0xEF.toByte() && bomBuffer[1] == 0xBB.toByte() && bomBuffer[2] == 0xBF.toByte() -> Charsets.UTF_8
                bytesRead >= 4 && bomBuffer[0] == 0xFF.toByte() && bomBuffer[1] == 0xFE.toByte() && bomBuffer[2] == 0x00.toByte() && bomBuffer[3] == 0x00.toByte() -> Charset.forName("UTF-32LE")
                bytesRead >= 4 && bomBuffer[0] == 0x00.toByte() && bomBuffer[1] == 0x00.toByte() && bomBuffer[2] == 0xFE.toByte() && bomBuffer[3] == 0xFF.toByte() -> Charset.forName("UTF-32BE")
                bytesRead >= 2 && bomBuffer[0] == 0xFE.toByte() && bomBuffer[1] == 0xFF.toByte() -> Charset.forName("UTF-16BE")
                bytesRead >= 2 && bomBuffer[0] == 0xFF.toByte() && bomBuffer[1] == 0xFE.toByte() -> Charset.forName("UTF-16LE")
                else -> {
                    markableStream.reset()
                    val buffer = ByteArray(1024)
                    val readBytes = markableStream.read(buffer)
                    val detector = com.ibm.icu.text.CharsetDetector()
                    detector.setText(buffer.copyOfRange(0, readBytes))
                    val match = detector.detect()
                    when (match.name.uppercase()) {
                        "GBK", "GB18030", "GB2312" -> {
                            val gbCharset = Charset.forName(match.name.uppercase())
                            if (String(buffer, 0, readBytes, gbCharset).contains("[\u4E00-\u9FFF]".toRegex())) gbCharset
                            else Charsets.UTF_8
                        }
                        "UTF-8" -> Charsets.UTF_8
                        else -> Charsets.UTF_8
                    }
                }
            }
            markableStream.reset()
            LogManager.d("Charset", "检测到编码: ${detected.name()}")
            detected
        } catch (e: Exception) {
            markableStream.reset()
            Charsets.UTF_8
        }
    }

    private fun getFileName(uri: Uri): String {
        return try {
            when (uri.scheme) {
                "file" -> uri.lastPathSegment ?: "未知文件"
                "content" -> requireActivity().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
                        if (nameIndex != -1) cursor.getString(nameIndex)?.takeIf { it.isNotBlank() } ?: "未知文件" else "未知文件"
                    } else "未知文件"
                } ?: (uri.path?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "未知文件")
                else -> uri.path?.substringAfterLast('/') ?: "未知文件"
            }
        } catch (e: Exception) { "未知文件" }
    }

    private fun findTextBetween(content: String, start: String, end: String): String {
        try {
            val processedStart = start.replace("\\n", "\n").toByteArray(charset).toString(charset)
            val processedEnd = end.replace("\\n", "\n").toByteArray(charset).toString(charset)
            val pattern = Regex("""(${Regex.escape(processedStart)}.*?${Regex.escape(processedEnd)})""", setOf(RegexOption.DOT_MATCHES_ALL))
            return pattern.find(content)?.groupValues?.get(1) ?: ""
        } catch (e: Exception) {
            return ""
        }
    }
}
