package com.venomcoeg.dalarm

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.venomcoeg.dalarm.alarm.NotificationHelper
import com.venomcoeg.dalarm.model.ReportItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ReportAdapter : RecyclerView.Adapter<ReportAdapter.ReportViewHolder>() {
    private var allReports: List<ReportItem> = emptyList()
    private var visibleReports: List<ReportItem> = emptyList()
    private var selectedCategory: String = CATEGORY_DARURAT

    fun submitReports(reports: List<ReportItem>) {
        allReports = reports.sortedByDescending { it.timestamp }
        applyFilter()
    }

    fun setCategoryFilter(category: String) {
        selectedCategory = category
        applyFilter()
    }

    fun currentFilter(): String = selectedCategory

    private fun applyFilter() {
        visibleReports = allReports.filter { report ->
            when (selectedCategory) {
                CATEGORY_DARURAT -> NotificationHelper.isUrgentCategory(report.kategori)
                CATEGORY_INFO -> !NotificationHelper.isUrgentCategory(report.kategori)
                else -> report.kategori == selectedCategory
            }
        }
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
            val urgent = NotificationHelper.isUrgentCategory(report.kategori) ||
                report.criterion.isNotBlank()
            val (label, colorRes) = if (urgent) {
                "DARURAT" to R.color.category_darurat
            } else {
                "INFO" to R.color.category_info
            }
            categoryBadge.text = label
            categoryBadge.background = GradientDrawable().apply {
                cornerRadius = 24f
                setColor(ContextCompat.getColor(itemView.context, colorRes))
            }
            categoryBadge.setTextColor(
                ContextCompat.getColor(itemView.context, R.color.category_badge_text)
            )
            title.text = if (urgent) {
                report.criterion.trim().takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT)
                    ?: report.judulRingkas.ifBlank { "DARURAT" }
            } else {
                report.judulRingkas.ifBlank { "INFO" }
            }
            reporter.text = "${report.pelaporNama.ifBlank { "Warga" }} · ${report.nomorRumahBlok.ifBlank { "-" }}"
            reporterId.text = "ID Pelapor: ${report.pelaporUid.ifBlank { "tidak tersedia" }}"
            eventTime.text = "Kejadian: ${report.waktuKejadian}  •  ${formatTimestamp(report.timestamp)}"
            detail.text = report.detailIsi
        }

        private fun formatTimestamp(timestamp: Long): String =
            SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(timestamp))
    }

    companion object {
        const val CATEGORY_DARURAT = NotificationHelper.CATEGORY_DARURAT
        const val CATEGORY_INFO = NotificationHelper.CATEGORY_INFO

        val CATEGORY_CODES = listOf(CATEGORY_DARURAT, CATEGORY_INFO)

        fun label(category: String): String = when (category) {
            CATEGORY_DARURAT -> "DARURAT"
            CATEGORY_INFO -> "INFO"
            else -> category.uppercase(Locale.ROOT)
        }
    }
}
