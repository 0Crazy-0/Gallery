package org.fossify.gallery.activities

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.fossify.commons.activities.BaseComposeActivity
import org.fossify.commons.activities.DonationActivity
import org.fossify.commons.activities.FAQActivity
import org.fossify.commons.activities.LicenseActivity
import org.fossify.commons.compose.extensions.enableEdgeToEdgeSimple
import org.fossify.commons.compose.lists.SimpleColumnScaffold
import org.fossify.commons.compose.settings.SettingsGroup
import org.fossify.commons.compose.settings.SettingsHorizontalDivider
import org.fossify.commons.compose.settings.SettingsListItem
import org.fossify.commons.compose.settings.SettingsTitleTextComponent
import org.fossify.commons.compose.theme.AppThemeSurface
import org.fossify.commons.extensions.copyToClipboard
import org.fossify.commons.extensions.launchViewIntent
import org.fossify.commons.extensions.shareTextIntent
import org.fossify.commons.helpers.APP_FAQ
import org.fossify.commons.helpers.APP_ICON_IDS
import org.fossify.commons.helpers.APP_LAUNCHER_NAME
import org.fossify.commons.helpers.APP_LICENSES
import org.fossify.commons.models.FAQItem
import org.fossify.gallery.BuildConfig
import org.fossify.gallery.R

class AboutActivity : BaseComposeActivity() {

    private var firstVersionClickTS = 0L
    private var clicksSinceFirstClick = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdgeSimple()
        setContent {
            AppThemeSurface {
                val faqItems = remember {
                    @Suppress("UNCHECKED_CAST", "DEPRECATION")
                    (intent.getSerializableExtra(APP_FAQ) as? ArrayList<FAQItem>).orEmpty()
                }
                val titleStartPadding = remember { Modifier.padding(start = 40.dp) }
                val versionText = remember {
                    String.format(
                        getString(org.fossify.commons.R.string.version_placeholder),
                        BuildConfig.VERSION_NAME
                    )
                }

                SimpleColumnScaffold(
                    title = stringResource(id = org.fossify.commons.R.string.about),
                    goBack = ::finish
                ) {
                    if (faqItems.isNotEmpty()) {
                        SettingsGroup(
                            title = {
                                SettingsTitleTextComponent(
                                    modifier = titleStartPadding,
                                    text = stringResource(id = org.fossify.commons.R.string.support)
                                )
                            }
                        ) {
                            AboutListItem(
                                text = stringResource(id = org.fossify.commons.R.string.frequently_asked_questions),
                                icon = org.fossify.commons.R.drawable.ic_help_outline_vector,
                                click = ::launchFAQActivity
                            )
                        }
                        SettingsHorizontalDivider()
                    }

                    SettingsGroup(
                        title = {
                            SettingsTitleTextComponent(
                                modifier = titleStartPadding,
                                text = stringResource(id = org.fossify.commons.R.string.help_us)
                            )
                        }
                    ) {
                        AboutListItem(
                            text = stringResource(id = org.fossify.commons.R.string.invite_friends),
                            icon = org.fossify.commons.R.drawable.ic_share_outline_vector,
                            click = ::onInviteClick
                        )
                        AboutListItem(
                            text = stringResource(id = org.fossify.commons.R.string.donate_to_fossify),
                            icon = org.fossify.commons.R.drawable.ic_donate_outline_vector,
                            click = ::onDonateClick
                        )
                    }

                    SettingsHorizontalDivider()

                    SettingsGroup(
                        title = {
                            SettingsTitleTextComponent(
                                modifier = titleStartPadding,
                                text = stringResource(id = org.fossify.commons.R.string.social)
                            )
                        }
                    ) {
                        SettingsListItem(
                            text = stringResource(id = org.fossify.commons.R.string.github),
                            icon = org.fossify.commons.R.drawable.ic_github_vector,
                            tint = MaterialTheme.colorScheme.onSurface,
                            isImage = true,
                            click = ::onGithubClick
                        )
                    }

                    SettingsHorizontalDivider()

                    SettingsGroup(
                        title = {
                            SettingsTitleTextComponent(
                                modifier = titleStartPadding,
                                text = stringResource(id = org.fossify.commons.R.string.other)
                            )
                        }
                    ) {
                        AboutListItem(
                            text = stringResource(id = org.fossify.commons.R.string.privacy_policy),
                            icon = org.fossify.commons.R.drawable.ic_policy_outline_vector,
                            click = ::onPrivacyPolicyClick
                        )
                        AboutListItem(
                            text = stringResource(id = org.fossify.commons.R.string.third_party_licences),
                            icon = org.fossify.commons.R.drawable.ic_article_outline_vector,
                            click = ::onLicenseClick
                        )
                        AboutListItem(
                            text = versionText,
                            icon = org.fossify.commons.R.drawable.ic_info_outline_vector,
                            click = ::onVersionClick
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun AboutListItem(
        text: String,
        icon: Int,
        click: () -> Unit
    ) {
        SettingsListItem(
            text = text,
            icon = icon,
            maxLines = 2,
            click = click
        )
    }

    private fun launchFAQActivity() {
        @Suppress("UNCHECKED_CAST", "DEPRECATION")
        val faqItems = (intent.getSerializableExtra(APP_FAQ) as? ArrayList<FAQItem>) ?: return
        Intent(applicationContext, FAQActivity::class.java).apply {
            putExtra(APP_ICON_IDS, intent.getIntegerArrayListExtra(APP_ICON_IDS) ?: arrayListOf<Int>())
            putExtra(APP_LAUNCHER_NAME, intent.getStringExtra(APP_LAUNCHER_NAME).orEmpty())
            putExtra(APP_FAQ, faqItems)
            startActivity(this)
        }
    }

    private fun onInviteClick() {
        val text = String.format(
            getString(org.fossify.commons.R.string.share_text),
            getString(R.string.app_name),
            FORK_GITHUB_URL
        )
        shareTextIntent(text)
    }

    private fun onDonateClick() {
        startActivity(Intent(applicationContext, DonationActivity::class.java))
    }

    private fun onGithubClick() {
        launchViewIntent(FORK_GITHUB_URL)
    }

    private fun onPrivacyPolicyClick() {
        launchViewIntent(PRIVACY_POLICY_URL)
    }

    private fun onLicenseClick() {
        Intent(applicationContext, LicenseActivity::class.java).apply {
            putExtra(APP_ICON_IDS, intent.getIntegerArrayListExtra(APP_ICON_IDS) ?: arrayListOf<Int>())
            putExtra(APP_LAUNCHER_NAME, intent.getStringExtra(APP_LAUNCHER_NAME).orEmpty())
            putExtra(APP_LICENSES, intent.getLongExtra(APP_LICENSES, 0L))
            startActivity(this)
        }
    }

    private fun onVersionClick() {
        if (firstVersionClickTS == 0L) {
            firstVersionClickTS = System.currentTimeMillis()
            Handler(Looper.getMainLooper()).postDelayed({
                firstVersionClickTS = 0L
                clicksSinceFirstClick = 0
            }, EASTER_EGG_TIME_LIMIT)
        }

        clicksSinceFirstClick++
        if (clicksSinceFirstClick >= EASTER_EGG_REQUIRED_CLICKS) {
            firstVersionClickTS = 0L
            clicksSinceFirstClick = 0
            val fullVersion = "Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\nPackage: $packageName"
            copyToClipboard(fullVersion)
        }
    }

    companion object {
        private const val FORK_GITHUB_URL = "https://github.com/0Crazy-0/Gallery"
        private const val PRIVACY_POLICY_URL = "https://github.com/0Crazy-0/Gallery/blob/main/PRIVACY.md"
        private const val EASTER_EGG_TIME_LIMIT = 3000L
        private const val EASTER_EGG_REQUIRED_CLICKS = 3
    }
}
