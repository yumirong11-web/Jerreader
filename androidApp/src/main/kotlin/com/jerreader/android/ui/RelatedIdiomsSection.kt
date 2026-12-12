package com.jerreader.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jerreader.shared.idiom.IdiomLookupResult
import com.jerreader.shared.idiom.IdiomMatch

/**
 * The translation card's idiom block: only idioms related to the tapped word.
 * Definitions only (examples live on the learning card); one match plus a
 * count when more than two idioms are related. Its actions follow 语境查词:
 * a tinted 复制词条 beside a filled 加入生词本, which becomes a tinted 取消收藏
 * once the idiom is in the notebook. Nothing pops up; the button is the state.
 */
@Composable
internal fun RelatedIdiomsSection(
    result: IdiomLookupResult,
    savedIds: Set<Long>,
    onToggleFavorite: (IdiomMatch, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (result.matches.isEmpty()) return
    val clipboard = LocalClipboardManager.current
    Column(
        modifier = modifier.fillMaxWidth().padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "习语",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        result.matches.forEach { match ->
            val phrase = match.phrase.trimStart('*', '~').trim()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = phrase,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                match.definitions.forEach { definition ->
                    Text(definition, style = MaterialTheme.typography.bodyMedium)
                }
                LearningActions {
                    LearningButton(
                        onClick = {
                            clipboard.setText(
                                AnnotatedString(phrase + "：" + match.definitions.joinToString("；"))
                            )
                        },
                        kind = LearningButtonKind.TINTED
                    ) { Text("复制词条") }
                    if (match.entryId in savedIds) {
                        LearningButton(
                            onClick = { onToggleFavorite(match, false) },
                            kind = LearningButtonKind.TINTED
                        ) { Text("取消收藏") }
                    } else {
                        LearningButton(
                            onClick = { onToggleFavorite(match, true) },
                            kind = LearningButtonKind.FILLED
                        ) { Text("加入生词本") }
                    }
                }
            }
        }
        if (result.total > result.matches.size) {
            Text(
                text = "还有 ${result.total - result.matches.size} 条",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }
}
