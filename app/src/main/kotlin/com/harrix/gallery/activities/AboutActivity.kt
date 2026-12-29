package com.harrix.gallery.activities

import android.content.Intent
import android.os.Bundle
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.isRPlus
import org.fossify.commons.models.FAQItem
import com.harrix.gallery.BuildConfig
import com.harrix.gallery.R
import com.harrix.gallery.databinding.ActivityHarrixAboutBinding
import com.harrix.gallery.helpers.applyHxScreenChrome
import com.harrix.gallery.helpers.hxPalette
import com.harrix.gallery.helpers.roundedDrawable

/**
 * App-owned About screen so the upstream library's Fossify-branded support, social
 * and donation links are not exposed anywhere in Harrix Gallery.
 */
class AboutActivity : SimpleActivity() {

    private val binding by viewBinding(ActivityHarrixAboutBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(
            padTopSystem = listOf(binding.aboutAppbar),
            padBottomSystem = listOf(binding.aboutScroll)
        )
        setupMaterialScrollListener(binding.aboutScroll, binding.aboutAppbar)

        binding.aboutVersion.text = getString(R.string.about_version, BuildConfig.VERSION_NAME)
        binding.aboutFaqHolder.setOnClickListener { openFaq() }
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.aboutAppbar, NavigationIcon.Arrow)
        updateAboutColors()
    }

    private fun updateAboutColors() {
        val palette = hxPalette()
        val density = resources.displayMetrics.density
        applyHxScreenChrome(binding.aboutCoordinator, binding.aboutAppbar, binding.aboutToolbar)
        binding.aboutTitle.setTextColor(palette.text)
        binding.aboutVersion.setTextColor(palette.muted)
        binding.aboutDescription.setTextColor(palette.fill(palette.text, 0.76f))
        binding.aboutFaqTitle.setTextColor(palette.text)
        binding.aboutFaqHint.setTextColor(palette.muted)
        binding.aboutLicensesNote.setTextColor(palette.fill(palette.text, 0.56f))
        binding.aboutFaqHolder.background = palette.roundedDrawable(
            fillColor = palette.surfaceFill(0.90f),
            cornerRadiusPx = 24f * density,
            strokeColor = palette.border,
            strokeWidthPx = density,
        )
    }

    private fun openFaq() {
        val faqItems = arrayListOf(
            FAQItem(R.string.faq_3_title, R.string.faq_3_text),
            FAQItem(R.string.faq_12_title, R.string.faq_12_text),
            FAQItem(R.string.faq_7_title, R.string.faq_7_text),
            FAQItem(R.string.faq_14_title, R.string.faq_14_text),
            FAQItem(R.string.faq_1_title, R.string.faq_1_text),
            FAQItem(R.string.faq_5_title, R.string.faq_5_text),
            FAQItem(R.string.faq_4_title, R.string.faq_4_text),
            FAQItem(R.string.faq_6_title, R.string.faq_6_text),
            FAQItem(R.string.faq_8_title, R.string.faq_8_text),
            FAQItem(R.string.faq_10_title, R.string.faq_10_text),
            FAQItem(R.string.faq_11_title, R.string.faq_11_text),
            FAQItem(R.string.faq_13_title, R.string.faq_13_text),
            FAQItem(R.string.faq_15_title, R.string.faq_15_text),
            FAQItem(R.string.faq_2_title, R.string.faq_2_text),
            FAQItem(R.string.faq_18_title, R.string.faq_18_text),
        )
        if (isRPlus() && !isExternalStorageManager()) {
            faqItems.add(0, FAQItem(R.string.faq_16_title, "${getString(R.string.faq_16_text)} ${getString(R.string.faq_16_text_extra)}"))
            faqItems.add(1, FAQItem(R.string.faq_17_title, R.string.faq_17_text))
            faqItems.removeAll { it.text == R.string.faq_7_text || it.text == R.string.faq_14_text || it.text == R.string.faq_8_text }
        }
        startActivity(
            Intent(this, org.fossify.commons.activities.FAQActivity::class.java).apply {
                putExtra("app_faq", faqItems)
            }
        )
    }
}
