package com.example.textsearcher

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.textsearcher.webdav.WebDavClient
import com.example.textsearcher.webdav.WebDavFileItem
import com.example.textsearcher.LogManager
import kotlinx.coroutines.launch

class WebDavFilePickerActivity : AppCompatActivity() {

    private lateinit var rvFiles: RecyclerView
    private lateinit var tvCurrentPath: TextView
    private lateinit var btnUpDir: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var tvEmpty: TextView
    private lateinit var client: WebDavClient

    private var currentPath = "/"
    private val adapter = FileAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_webdav_picker)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        rvFiles = findViewById(R.id.rvFiles)
        tvCurrentPath = findViewById(R.id.tvCurrentPath)
        btnUpDir = findViewById(R.id.btnUpDir)
        progressBar = findViewById(R.id.progressBar)
        tvEmpty = findViewById(R.id.tvEmpty)

        client = WebDavClient(this)

        if (!client.isConfigured()) {
            Toast.makeText(this, R.string.webdav_not_configured, Toast.LENGTH_LONG).show()
            LogManager.w("WebDAV", "打开文件选择器失败: 未配置连接信息")
            finish()
            return
        }

        val prefs = getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        currentPath = prefs.getString("last_webdav_dir", "/") ?: "/"

        LogManager.i("WebDAV", "打开文件选择器, 路径: $currentPath")
        rvFiles.layoutManager = LinearLayoutManager(this)
        rvFiles.adapter = adapter

        toolbar.setNavigationOnClickListener { finish() }

        btnUpDir.setOnClickListener { navigateUp() }

        loadDirectory(currentPath)
    }

    private fun navigateUp() {
        val path = currentPath.trimEnd('/')
        if (path.isEmpty() || path == "/") return
        val parentPath = path.substringBeforeLast('/').ifEmpty { "/" }
        currentPath = parentPath
        loadDirectory(currentPath)
    }

    private fun loadDirectory(path: String) {
        progressBar.visibility = View.VISIBLE
        rvFiles.visibility = View.GONE
        tvEmpty.visibility = View.GONE

        tvCurrentPath.text = path
        btnUpDir.isEnabled = path != "/"
        LogManager.d("WebDAV", "加载目录: $path")

        // Remember this directory
        getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            .edit().putString("last_webdav_dir", path).apply()

        lifecycleScope.launch {
            try {
                val files = client.listFiles(path)
                if (files.isEmpty()) {
                    tvEmpty.text = getString(R.string.dir_empty)
                    tvEmpty.visibility = View.VISIBLE
                    rvFiles.visibility = View.GONE
                } else {
                    adapter.submitList(files)
                    rvFiles.visibility = View.VISIBLE
                    tvEmpty.visibility = View.GONE
                }
            } catch (e: Exception) {
                tvEmpty.text = getString(R.string.load_failed_prefix, e.message ?: "")
                tvEmpty.visibility = View.VISIBLE
                rvFiles.visibility = View.GONE
                LogManager.e("WebDAV", "加载目录失败: ${e.message}")
                Toast.makeText(this@WebDavFilePickerActivity, getString(R.string.webdav_connect_failed_prefix, e.message ?: ""), Toast.LENGTH_SHORT).show()
            } finally {
                progressBar.visibility = View.GONE
            }
        }
    }

    private inner class FileAdapter :
        RecyclerView.Adapter<FileAdapter.ViewHolder>() {

        private var files: List<WebDavFileItem> = emptyList()

        fun submitList(list: List<WebDavFileItem>) {
            files = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): ViewHolder {
            val view = layoutInflater.inflate(R.layout.item_webdav_file, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(files[position])
        }

        override fun getItemCount(): Int = files.size

        inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val ivIcon: ImageView = itemView.findViewById(R.id.ivFileIcon)
            private val tvName: TextView = itemView.findViewById(R.id.tvFileName)
            private val tvType: TextView = itemView.findViewById(R.id.tvFileType)

            fun bind(item: WebDavFileItem) {
                if (item.isDirectory) {
                    ivIcon.setImageResource(R.drawable.ic_folder)
                    tvType.text = getString(R.string.file_type_dir)
                } else {
                    ivIcon.setImageResource(R.drawable.ic_file)
                    tvType.text = getString(R.string.file_type_file)
                }
                tvName.text = item.name

                itemView.setOnClickListener {
                    if (item.isDirectory) {
                        currentPath = item.path
                        loadDirectory(currentPath)
                    } else {
                        LogManager.i("WebDAV", "选中文件: ${item.name} (${item.path})")
                        val resultIntent = Intent()
                        resultIntent.putExtra("webdav_path", item.path)
                        resultIntent.putExtra("webdav_name", item.name)
                        setResult(RESULT_OK, resultIntent)
                        finish()
                    }
                }
            }
        }
    }
}
