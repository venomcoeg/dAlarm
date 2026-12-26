package com.venomcoeg.dalarm.util

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.venomcoeg.dalarm.R

/** Shared "Powered By DadungKawuk" footer with a link to the dAlarm releases page. */
object PoweredByFooter {
    const val RELEASES_URL = "https://github.com/venomcoeg/dAlarm/releases"
    private const val BRAND = "DadungKawuk"
    private const val FOOTER_TEXT = "Powered By $BRAND"

    fun bind(view: TextView) {
        val context = view.context
        val brandStart = FOOTER_TEXT.indexOf(BRAND)
        val brandEnd = brandStart + BRAND.length
        val styledText = SpannableString(FOOTER_TEXT).apply {
            setSpan(
                ForegroundColorSpan(ContextCompat.getColor(context, R.color.app_link)),
                brandStart,
                brandEnd,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            setSpan(
                StyleSpan(Typeface.BOLD),
                brandStart,
                brandEnd,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            setSpan(
                UnderlineSpan(),
                brandStart,
                brandEnd,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        view.text = styledText
        view.setOnClickListener { openReleases(view) }
    }

    private fun openReleases(view: TextView) {
        val context = view.context
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_URL)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                context,
                "Tidak ada aplikasi browser untuk membuka halaman rilis dAlarm.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
