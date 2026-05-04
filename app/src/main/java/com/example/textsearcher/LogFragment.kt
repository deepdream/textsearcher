package com.example.textsearcher

import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class LogFragment : Fragment(R.layout.fragment_log) {

    private var rvLog: RecyclerView? = null
    private var adapter: LogAdapter? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        try {
            rvLog = view.findViewById(R.id.rvLog)
            adapter = LogAdapter()
            rvLog?.layoutManager = LinearLayoutManager(requireContext())
            rvLog?.adapter = adapter

            view.findViewById<Button>(R.id.btnClearLog).setOnClickListener {
                LogManager.clear()
                LogManager.i("Log", "日志已清空")
            }

            LogManager.setOnChangeListener { adapter?.submitList(LogManager.getEntries()); rvLog?.scrollToPosition((adapter?.itemCount ?: 1) - 1) }
            adapter?.submitList(LogManager.getEntries())
        } catch (e: Exception) {
            LogManager.e("LogFragment", "初始化失败: ${e.message}")
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        LogManager.setOnChangeListener(null)
        rvLog = null
        adapter = null
    }

    private inner class LogAdapter : RecyclerView.Adapter<LogAdapter.VH>() {
        private var entries: List<LogManager.Entry> = emptyList()

        fun submitList(list: List<LogManager.Entry>) {
            entries = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            return VH(layoutInflater.inflate(R.layout.item_log, parent, false))
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.bind(entries[position])
        }

        override fun getItemCount() = entries.size

        inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val tvTime: TextView = itemView.findViewById(R.id.tvLogTime)
            private val tvLevel: TextView = itemView.findViewById(R.id.tvLogLevel)
            private val tvTag: TextView = itemView.findViewById(R.id.tvLogTag)
            private val tvMessage: TextView = itemView.findViewById(R.id.tvLogMessage)

            fun bind(entry: LogManager.Entry) {
                tvTime.text = entry.formattedTime
                tvLevel.text = entry.level.label
                tvTag.text = entry.tag
                tvMessage.text = entry.message

                val ctx = itemView.context
                when (entry.level) {
                    LogManager.Level.ERROR -> {
                        tvLevel.setBackgroundColor(ContextCompat.getColor(ctx, R.color.md_theme_light_error))
                        tvMessage.setTextColor(ContextCompat.getColor(ctx, R.color.md_theme_light_error))
                        tvMessage.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    }
                    LogManager.Level.WARN -> {
                        tvLevel.setBackgroundColor(ContextCompat.getColor(ctx, R.color.md_theme_light_tertiary))
                        tvMessage.setTextColor(ContextCompat.getColor(ctx, R.color.md_theme_light_tertiary))
                        tvMessage.setTypeface(Typeface.DEFAULT, Typeface.NORMAL)
                    }
                    else -> {
                        tvLevel.setBackgroundColor(ContextCompat.getColor(ctx, R.color.md_theme_light_secondary))
                        tvMessage.setTextColor(ContextCompat.getColor(ctx, R.color.md_theme_light_onSurface))
                        tvMessage.setTypeface(Typeface.DEFAULT, Typeface.NORMAL)
                    }
                }
            }
        }
    }
}
