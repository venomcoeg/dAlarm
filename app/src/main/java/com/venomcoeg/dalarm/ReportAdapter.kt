package com.venomcoeg.dalarm

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.venomcoeg.dalarm.model.ReportItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ReportAdapter : RecyclerView.Adapter<ReportAdapter.ReportViewHolder>() {
    private var allReports: List<ReportItem> = emptyList()
    private var visibleReports: List<ReportItem> = emptyList()
    private var selectedCategory: String? = null

    fun submitReports(reports: List<ReportItem>) {
        allReports = reports.sortedByDescending { it.timestamp }
        applyFilter()
    }

    fun setCategoryFilter(category: String?) {
        selectedCategory = category
        applyFilter()
    }

    fun currentFilter(): String? = selectedCategory

    private fun applyFilter() {
        visibleReports = allReports.filter { selectedCategory == null || it.kategori == selectedCategory }
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ReportViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_report, parent, false)
        return ReportViewHolder(view)
    }

    override fun onBindViewHolder(holder: ReportViewHolder, position: Int) {
        holder.bind(visibleReports[position])
    }

    override fun getItemCount(): Int = visibleReports.size

    class ReportViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val categoryBadge: TextView = itemView.findViewById(R.id.reportCategory)
        private val title: TextView = itemView.findViewById(R.id.reportTitle)
        private val reporter: TextView = itemView.findViewById(R.id.reportReporter)
        private val reporterId: TextView = itemView.findViewById(R.id.reportReporterId)
        private val eventTime: TextView = itemView.findViewById(R.id.reportEventTime)
        private val detail: TextView = itemView.findViewById(R.id.reportDetail)

        fun bind(report: ReportItem) {
            val (label, colorRes) = categoryStyle(report.kategori)
            categoryBadge.text = label
            categoryBadge.background = GradientDrawable().apply {
                cornerRadius = 24f
                setColor(ContextCompat.getColor(itemView.context, colorRes))
            }
            categoryBadge.setTextColor(
                ContextCompat.getColor(
                    itemView.context,
                    if (report.kategori == CATEGORY_WARNING) R.color.category_warning_text
                    else R.color.category_badge_text
                )
            )
            title.text = report.judulRingkas
            reporter.text = "${report.pelaporNama.ifBlank { "Warga" }} · ${report.nomorRumahBlok.ifBlank { "-" }}"
            reporterId.text = "ID Pelapor: ${report.pelaporUid.ifBlank { "tidak tersedia" }}"
            eventTime.text = "Kejadian: ${report.waktuKejadian}  •  ${formatTimestamp(report.timestamp)}"
            detail.text = report.detailIsi
        }

        private fun formatTimestamp(timestamp: Long): String =
            SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(timestamp))

        private fun categoryStyle(category: String): Pair<String, Int> = when (category) {
            CATEGORY_THEFT -> "Pencurian" to R.color.category_theft
            CATEGORY_HELP -> "Pertolongan" to R.color.category_emergency
            CATEGORY_WARNING -> "Waspada" to R.color.category_warning
            CATEGORY_GATHERING -> "Kumpulan" to R.color.category_group
            else -> "Info" to R.color.category_info
        }
    }

    companion object {
        const val CATEGORY_THEFT = "pencurian"
        const val CATEGORY_HELP = "pertolongan"
        const val CATEGORY_WARNING = "waspada"
        const val CATEGORY_GATHERING = "kumpulan"
        const val CATEGORY_INFO = "info"

        val CATEGORY_CODES = listOf(
            CATEGORY_THEFT,
            CATEGORY_HELP,
            CATEGORY_WARNING,
            CATEGORY_GATHERING,
            CATEGORY_INFO
        )

        fun label(category: String): String = when (category) {
            CATEGORY_THEFT -> "Pencurian"
            CATEGORY_HELP -> "Pertolongan"
            CATEGORY_WARNING -> "Waspada"
            CATEGORY_GATHERING -> "Kumpulan"
            else -> "Info"
        }
    }
}
