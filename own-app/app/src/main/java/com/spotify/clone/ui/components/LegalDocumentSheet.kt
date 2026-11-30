package com.spotify.clone.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.spotify.clone.BuildConfig
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoSheetDetent
import com.spotify.clone.core.legal.GravitLegalCatalog
import com.spotify.clone.core.legal.LegalDocumentTab

/** Full-height reader for the privacy policy, terms, copyright/DMCA, permissions and licenses. */
@Composable
fun LegalDocumentSheet(
    initialTab: LegalDocumentTab = LegalDocumentTab.PRIVACY,
    onDismiss: () -> Unit
) {
    val c = Echo.colors
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    val clauses = remember(activeTab) { GravitLegalCatalog.clausesFor(activeTab) }

    EchoSheet(onDismiss = onDismiss, title = activeTab.shortTitle, detents = setOf(EchoSheetDetent.Large)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                LegalDocumentTab.entries.forEach { tab ->
                    EchoChip(tab.shortTitle, tab == activeTab, { activeTab = tab })
                }
            }

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
                Text(activeTab.fullTitle, style = Echo.type.title2, color = c.textPrimary)
                Text(
                    "${GravitLegalCatalog.OWNER_NAME} Legal · ${GravitLegalCatalog.EFFECTIVE_DATE}",
                    style = Echo.type.footnote,
                    color = c.textSecondary,
                )
                Text(activeTab.subtitle, style = Echo.type.callout, color = c.textSecondary)

                clauses.forEach { clause ->
                    EchoGroupSection(header = clause.heading) {
                        custom {
                            Text(
                                clause.body,
                                style = Echo.type.callout,
                                color = c.textSecondary,
                                modifier = Modifier.padding(horizontal = Echo.spacing.s4, vertical = Echo.spacing.s3),
                            )
                        }
                    }
                }

                EchoGroupSection(header = "${GravitLegalCatalog.APP_BRAND} by ${GravitLegalCatalog.OWNER_NAME}") {
                    custom {
                        Column(Modifier.padding(horizontal = Echo.spacing.s4, vertical = Echo.spacing.s3), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s1)) {
                            Text(GravitLegalCatalog.COPYRIGHT_NOTICE, style = Echo.type.subhead, color = c.textPrimary)
                            Text(
                                "Legal & DMCA: ${GravitLegalCatalog.LEGAL_EMAIL} · Support: ${GravitLegalCatalog.SUPPORT_EMAIL}\nVersion ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                style = Echo.type.footnote,
                                color = c.textSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}
