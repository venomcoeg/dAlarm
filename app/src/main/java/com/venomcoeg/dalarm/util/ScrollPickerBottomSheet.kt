package com.venomcoeg.dalarm.util

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.textfield.TextInputEditText
import com.venomcoeg.dalarm.R

/** Modern rounded bottom-sheet list picker with live search ("ala Stok Konter"). */
object ScrollPickerBottomSheet {
    data class Option(val id: String, val name: String)

    fun show(
        context: Context,
        title: String,
        options: List<Option>,
        selectedId: String? = null,
        onSelected: (Option) -> Unit
    ) {
        val dialog = BottomSheetDialog(context)
        val view = LayoutInflater.from(context).inflate(R.layout.bottom_sheet_picker, null)
        val titleView = view.findViewById<TextView>(R.id.pickerTitle)
        val searchInput = view.findViewById<TextInputEditText>(R.id.pickerSearchInput)
        val emptyView = view.findViewById<TextView>(R.id.pickerEmptyView)
        val recyclerView = view.findViewById<RecyclerView>(R.id.pickerRecyclerView)

        titleView.text = title
        val adapter = OptionAdapter(
            selectedId = selectedId,
            selectedColor = ContextCompat.getColor(context, R.color.app_link),
            defaultColor = resolveTextColor(context, android.R.attr.textColorPrimary),
            onPick = { option ->
                onSelected(option)
                dialog.dismiss()
            }
        )
        recyclerView.layoutManager = LinearLayoutManager(context)
        recyclerView.adapter = adapter
        recyclerView.setHasFixedSize(false)

        fun applyFilter(query: String) {
            val clean = query.trim()
            val filtered = if (clean.isEmpty()) {
                options
            } else {
                options.filter { it.name.contains(clean, ignoreCase = true) }
            }
            adapter.submit(filtered)
            emptyView.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        }

        searchInput.doAfterTextChanged { editable ->
            applyFilter(editable?.toString().orEmpty())
        }
        applyFilter("")

        dialog.setContentView(view)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.setOnShowListener {
            val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            if (sheet != null) {
                sheet.setBackgroundColor(Color.TRANSPARENT)
                val behavior = BottomSheetBehavior.from(sheet)
                behavior.skipCollapsed = true
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
            }
        }
        dialog.show()
    }

    private fun resolveTextColor(context: Context, attr: Int): Int {
        val value = android.util.TypedValue()
        return if (context.theme.resolveAttribute(attr, value, true)) {
            if (value.resourceId != 0) ContextCompat.getColor(context, value.resourceId) else value.data
        } else {
            Color.WHITE
        }
    }

    private class OptionAdapter(
        private val selectedId: String?,
        private val selectedColor: Int,
        private val defaultColor: Int,
        private val onPick: (Option) -> Unit
    ) : RecyclerView.Adapter<OptionAdapter.OptionViewHolder>() {
        private var items: List<Option> = emptyList()

        fun submit(newItems: List<Option>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): OptionViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_picker_option, parent, false)
            return OptionViewHolder(view, onPick)
        }

        override fun onBindViewHolder(holder: OptionViewHolder, position: Int) {
            val item = items[position]
            holder.bind(item)
            holder.text.setTextColor(if (item.id == selectedId) selectedColor else defaultColor)
            holder.text.setTypeface(
                null,
                if (item.id == selectedId) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
            )
        }

        private class OptionViewHolder(
            itemView: View,
            private val onPick: (Option) -> Unit
        ) : RecyclerView.ViewHolder(itemView) {
            val text: TextView = itemView.findViewById(R.id.pickerOptionText)
            private var current: Option? = null

            init {
                itemView.setOnClickListener {
                    current?.let(onPick)
                }
            }

            fun bind(option: Option) {
                current = option
                text.text = option.name
            }
        }
    }
}
