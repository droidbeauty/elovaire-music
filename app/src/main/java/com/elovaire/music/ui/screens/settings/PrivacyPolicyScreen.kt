package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.privacyPolicyCopy

@Composable
internal fun PrivacyPolicyScreen(
    appLanguage: AppLanguage,
    bottomPadding: Dp,
    onBack: () -> Unit,
) {
    val copy = remember(appLanguage) { privacyPolicyCopy(appLanguage) }
    val listState = rememberLazyListState()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val topInset = backTopBarInset(maxWidth, copy.title)
        LazyColumn(
            state = listState,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxSize()
                .ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(
                start = ElovaireSpacing.screenHorizontalPadding,
                end = ElovaireSpacing.screenHorizontalPadding,
                top = topInset + ElovaireSpacing.detailListTopGap,
                bottom = bottomPadding + 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.sectionVerticalGap),
        ) {
            itemsIndexed(
                items = copy.sections,
                key = { index, section -> "${section.title}-$index" },
            ) { _, section ->
                androidx.compose.foundation.layout.Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = section.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = section.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        PinnedBackTopBar(
            compactTitleLineHeight = true,
            title = copy.title,
            onBack = onBack,
            modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter),
        )
        FastScrollbar(
            state = listState,
            topInset = topInset + 8.dp,
            bottomInset = bottomPadding,
        )
    }
}
