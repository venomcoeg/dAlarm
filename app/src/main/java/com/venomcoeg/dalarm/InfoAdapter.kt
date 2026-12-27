package com.venomcoeg.dalarm

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.venomcoeg.dalarm.model.InfoItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class InfoAdapter(
    private val onClick: (InfoItem) -> Unit
) : RecyclerView.Adapter<InfoAdapter.InfoViewHolder>() {
    private var items: List<InfoItem> = emptyList()

    fun submitItems(newItems: List<InfoItem>) {
        items = newItems.sortedByDescending { it.waktuKirim }
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): InfoViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_info, parent, false)
        return InfoViewHolder(view)
    }

    override fun onBindViewHolder(holder: InfoViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class InfoViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val jenis: TextView = itemView.findViewById(R.id.infoJenis)
        private val judul: TextView = itemView.findViewById(R.id.infoJudul)
        private val isi: TextView = itemView.findViewById(R.id.infoIsi)
        private val pengirim: TextView = itemView.findViewById(R.id.infoPengirim)
        private val waktu: TextView = itemView.findViewById(R.id.infoWaktu)

        fun bind(item: InfoItem) {
            jenis.text = item.jenis.ifBlank { "Info Lingkungan" }
            judul.text = item.judul.ifBlank { "Info Lingkungan" }
            isi.text = item.isi
            pengirim.text = "Dari: ${item.pengirimNama.ifBlank { "Warga" }}"
            waktu.text = formatTime(item.waktuKirim)
            itemView.setOnClickListener { onClick(item) }
        }

        private fun formatTime(timestamp: Long): String {
            if (timestamp <= 0L) return ""
            return SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(timestamp))
        }
    }
}
