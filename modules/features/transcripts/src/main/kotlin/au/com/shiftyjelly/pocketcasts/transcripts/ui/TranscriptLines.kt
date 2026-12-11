package au.com.shiftyjelly.pocketcasts.transcripts.ui

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import au.com.shiftyjelly.pocketcasts.compose.AppTheme
import au.com.shiftyjelly.pocketcasts.compose.AppThemeWithBackground
import au.com.shiftyjelly.pocketcasts.compose.LocalPodcastColors
import au.com.shiftyjelly.pocketcasts.compose.PodcastColors
import au.com.shiftyjelly.pocketcasts.compose.PodcastColorsParameterProvider
import au.com.shiftyjelly.pocketcasts.compose.components.FadedLazyColumn
import au.com.shiftyjelly.pocketcasts.compose.extensions.verticalScrollBar
import au.com.shiftyjelly.pocketcasts.compose.layout.verticalNavigationBars
import au.com.shiftyjelly.pocketcasts.compose.preview.ThemePreviewParameterProvider
import au.com.shiftyjelly.pocketcasts.compose.theme
import au.com.shiftyjelly.pocketcasts.compose.toolbars.textselection.CustomMenuItemOption
import au.com.shiftyjelly.pocketcasts.compose.toolbars.textselection.ProvideTextSelectionToolbar
import au.com.shiftyjelly.pocketcasts.localization.R
import au.com.shiftyjelly.pocketcasts.models.to.Transcript
import au.com.shiftyjelly.pocketcasts.models.to.TranscriptEntry
import au.com.shiftyjelly.pocketcasts.transcripts.SearchState
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme.ThemeType
import au.com.shiftyjelly.pocketcasts.utils.search.SearchCoordinates
import au.com.shiftyjelly.pocketcasts.utils.search.SearchMatches

@Composable
internal fun TranscriptLines(
    transcript: Transcript.Text,
    searchState: SearchState,
    modifier: Modifier = Modifier,
    isContentObscured: Boolean = false,
    highlightState: HighlightState = HighlightState(),
    fillPlayedWords: Boolean = false,
    onCurrentWordLineBottom: ((CurrentWordLine) -> Unit)? = null,
    isFollowScrolling: () -> Boolean = { false },
    onEntryClick: ((TranscriptEntry, Int) -> Unit)? = null,
    state: LazyListState = rememberLazyListState(),
    theme: TranscriptTheme = TranscriptTheme.default(MaterialTheme.theme.colors),
    onHighlightText: (() -> Unit)? = null,
    onBookmarkText: ((String) -> Unit)? = null,
) {
    val customMenuItems = remember(onBookmarkText != null) {
        buildList {
            if (onBookmarkText != null) {
                add(CustomMenuItemOption.Bookmark)
            }
            // Only show the share option on older versions of Android, as the new versions
            // have a share feature built into the copy
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                add(CustomMenuItemOption.Share)
            }
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
            .then(if (isContentObscured) Modifier.obsureContent() else Modifier),
    ) {
        ProvideTextSelectionToolbar(
            customMenuItems = customMenuItems,
            onHighlightText = onHighlightText,
            onBookmarkText = onBookmarkText,
        ) {
            SelectionContainer {
                FadedLazyColumn(
                    state = state,
                    modifier = Modifier.verticalScrollBar(
                        scrollState = state,
                        thumbColor = theme.secondaryElement,
                        contentPadding = PaddingValues(bottom = 64.dp),
                    ),
                ) {
                    item {
                        if (transcript.isGenerated) {
                            GeneratedTranscriptHeader(
                                theme = theme,
                                modifier = Modifier.padding(bottom = 16.dp),
                            )
                        } else {
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    itemsIndexed(transcript.entries, key = { index, _ -> index }) { index, entry ->
                        TranscriptLine(
                            entryIndex = index,
                            entry = entry,
                            searchState = searchState,
                            highlightState = highlightState,
                            fillPlayedWords = fillPlayedWords,
                            onCurrentWordLineBottom = onCurrentWordLineBottom,
                            isFollowScrolling = isFollowScrolling,
                            theme = theme,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(entry.padding())
                                .then(
                                    if (onEntryClick != null && entry is TranscriptEntry.Text && entry.startTimeMs >= 0) {
                                        Modifier.clickable { onEntryClick(entry, index) }
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                    }
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .windowInsetsBottomHeight(WindowInsets.verticalNavigationBars),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GeneratedTranscriptHeader(
    theme: TranscriptTheme,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.transcript_generated_header),
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = theme.primaryText,
        )
        Box(
            modifier = Modifier
                .background(theme.secondaryElement)
                .width(48.dp)
                .height(1.dp),
        )
    }
}

@Composable
private fun TranscriptLine(
    entryIndex: Int,
    entry: TranscriptEntry,
    searchState: SearchState,
    highlightState: HighlightState,
    fillPlayedWords: Boolean,
    onCurrentWordLineBottom: ((CurrentWordLine) -> Unit)?,
    isFollowScrolling: () -> Boolean,
    theme: TranscriptTheme,
    modifier: Modifier = Modifier,
) {
    val entryText = entry.text()
    val isEntryHighlighted = entryIndex == highlightState.entryIndex
    val wordTimings = (entry as? TranscriptEntry.Text)?.words.orEmpty()

    val searchHighlights = remember(entryIndex, entryText, searchState) {
        val searchTermLength = searchState.searchTerm.length
        searchState
            .matches
            .matchingCoordinates[entryIndex]
            ?.map { start -> start to start + searchTermLength }
            ?.filter { (start, end) -> isValidHighlightRange(start, end, entryText.length) }
            .orEmpty()
    }

    // Highlight the current word within the sentence, falling back to the whole entry when no
    // fragment resolves so a current sentence never goes dark.
    val wordIndex = highlightState.wordIndex
    val highlightWord = if (isEntryHighlighted && wordIndex != null && wordTimings.isNotEmpty()) {
        wordTimings[wordIndex.coerceAtMost(wordTimings.lastIndex)]
            .takeIf { it.charOffsetStart in 0..<it.charOffsetEnd && it.charOffsetEnd <= entryText.length }
    } else {
        null
    }
    val textColor = if (isEntryHighlighted && highlightWord == null && !fillPlayedWords) theme.highlightText else theme.primaryText

    // With the fill on, the paragraph being read is lit from its start through the current word,
    // and every other paragraph is left in the normal text color.
    val fill = rememberWordFill(
        target = if (fillPlayedWords) highlightWord?.charOffsetEnd ?: 0 else 0,
        isFollowScrolling = isFollowScrolling,
    )

    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    if (fillPlayedWords && highlightWord != null && onCurrentWordLineBottom != null) {
        val layout = textLayout
        if (layout != null && highlightWord.charOffsetEnd <= layout.layoutInput.text.length) {
            val line = layout.getLineForOffset((highlightWord.charOffsetEnd - 1).coerceAtLeast(0))
            val currentLine = CurrentWordLine(entryIndex = entryIndex, bottomPx = layout.getLineBottom(line))
            val latestOnCurrentWordLineBottom by rememberUpdatedState(onCurrentWordLineBottom)
            LaunchedEffect(currentLine) {
                latestOnCurrentWordLineBottom(currentLine)
            }
        }
    }

    Text(
        text = buildAnnotatedString {
            append(entryText)
            if (fillPlayedWords) {
                fill.applyTo(this, entryText.length, normalColor = theme.primaryText, fillColor = theme.highlightText)
            } else if (highlightWord != null) {
                addStyle(
                    SpanStyle(color = theme.highlightText),
                    highlightWord.charOffsetStart,
                    highlightWord.charOffsetEnd,
                )
            }
            searchHighlights.forEach { (startIndex, endIndex) ->
                val highlightCoordinates = SearchCoordinates(line = entryIndex, match = startIndex)
                val style = if (highlightCoordinates == searchState.matches.selectedCoordinate) {
                    theme.searchHighlightSpanStyle
                } else {
                    theme.searchDefaultSpanStyle
                }
                addStyle(style, startIndex, endIndex)
            }
        },
        style = entry.textStyle(),
        color = textColor,
        onTextLayout = { textLayout = it },
        modifier = modifier,
    )
}

/**
 * Where the line holding the word being spoken ends, measured from the top of its entry, so a
 * paragraph taller than the screen can scroll to follow it.
 */
internal data class CurrentWordLine(
    val entryIndex: Int,
    val bottomPx: Float,
)

/**
 * The lit part of a paragraph, `[0, end)`. When `end` moves, the characters between the old and
 * the new end cross-fade: newly spoken words fade into the fill color, and a finished paragraph
 * fades back out.
 */
@Stable
private class WordFill(end: Int) {
    var from by mutableIntStateOf(end)
    var to by mutableIntStateOf(end)
    val progress = Animatable(1f)

    fun applyTo(
        builder: AnnotatedString.Builder,
        length: Int,
        normalColor: Color,
        fillColor: Color,
    ) {
        val solidEnd = minOf(from, to).coerceIn(0, length)
        val fadeEnd = maxOf(from, to).coerceIn(0, length)
        if (solidEnd > 0) {
            builder.addStyle(SpanStyle(color = fillColor), 0, solidEnd)
        }
        if (fadeEnd > solidEnd) {
            val isFilling = to > from
            val color = lerp(
                start = if (isFilling) normalColor else fillColor,
                stop = if (isFilling) fillColor else normalColor,
                fraction = progress.value,
            )
            builder.addStyle(SpanStyle(color = color), solidEnd, fadeEnd)
        }
    }
}

/**
 * Fades each change of the fill, except while the list is scrolling: on a paragraph change or a
 * line scroll the colors switch at once, so the scroll is the only motion. Same rule as iOS.
 */
@Composable
private fun rememberWordFill(
    target: Int,
    isFollowScrolling: () -> Boolean,
): WordFill {
    val fill = remember { WordFill(target) }
    val latestIsFollowScrolling by rememberUpdatedState(isFollowScrolling)
    LaunchedEffect(target) {
        if (target == fill.to) return@LaunchedEffect
        // Start from where the last change was heading, so a quick change never steps back.
        fill.from = fill.to
        fill.to = target
        fill.progress.snapTo(0f)
        // The follow scroll for this word starts a frame or two after the word changes, once
        // the line it sits on is known. Wait for it so a scroll that's about to start counts.
        repeat(FOLLOW_SCROLL_SETTLE_FRAMES) { withFrameNanos { } }
        if (latestIsFollowScrolling()) {
            fill.progress.snapTo(1f)
        } else {
            fill.progress.animateTo(1f, tween(durationMillis = FILL_FADE_DURATION_MS, easing = LinearEasing))
        }
        fill.from = target
    }
    return fill
}

// Shorter than a typical word, so the fill never trails the speech.
private const val FILL_FADE_DURATION_MS = 200
private const val FOLLOW_SCROLL_SETTLE_FRAMES = 2

private fun Modifier.obsureContent(): Modifier {
    return if (Build.VERSION.SDK_INT >= 31) {
        blur(6.dp, BlurredEdgeTreatment.Unbounded)
    } else {
        alpha(0.1f)
    }
}

private fun TranscriptEntry.text() = when (this) {
    is TranscriptEntry.Text -> value
    is TranscriptEntry.Speaker -> name
}

private fun TranscriptEntry.textStyle() = when (this) {
    is TranscriptEntry.Text -> SimpleTextStyle
    is TranscriptEntry.Speaker -> SpeakerTextStyle
}

private fun TranscriptEntry.padding() = when (this) {
    is TranscriptEntry.Text -> SimplePadding
    is TranscriptEntry.Speaker -> SpeakerPadding
}

private fun isValidHighlightRange(start: Int, end: Int, maxLength: Int): Boolean {
    return start < end && start >= 0 && end <= maxLength
}

private val SimpleTextStyle = TextStyle(
    fontSize = 16.sp,
    lineHeight = 16.sp * 1.5f,
    fontWeight = FontWeight.Medium,
    fontFamily = TranscriptTheme.RobotoSerifFontFamily,
)
private val SpeakerTextStyle = SimpleTextStyle.copy(
    fontSize = 12.sp,
    lineHeight = 12.sp * 1.5f,
)

private val SimplePadding = PaddingValues(bottom = 16.dp)
private val SpeakerPadding = PaddingValues(bottom = 12.dp, top = 16.dp)

@Preview
@Composable
private fun TranscriptLinesNonGeneratedPreview() {
    AppThemeWithBackground(ThemeType.DARK) {
        Column {
            TranscriptLines(
                transcript = Transcript.TextPreview.copy(isGenerated = false),
                searchState = SearchState.Empty,
            )
        }
    }
}

@Preview
@Composable
private fun TranscriptLinesObsucredPreview() {
    AppThemeWithBackground(ThemeType.DARK) {
        Column {
            TranscriptLines(
                transcript = Transcript.TextPreview.copy(isGenerated = false),
                searchState = SearchState.Empty,
                isContentObscured = true,
            )
        }
    }
}

@Preview
@Composable
private fun TranscriptLinesPreview(
    @PreviewParameter(ThemePreviewParameterProvider::class) theme: ThemeType,
) {
    AppThemeWithBackground(theme) {
        Column {
            TranscriptLines(
                transcript = Transcript.TextPreview.copy(isGenerated = true),
                searchState = remember { SearchStatePreview },
            )
        }
    }
}

@Preview
@Composable
private fun TranscriptLinesPlayerPreview(
    @PreviewParameter(PodcastColorsParameterProvider::class) podcastColors: PodcastColors,
) {
    AppTheme(ThemeType.ROSE) {
        CompositionLocalProvider(LocalPodcastColors provides podcastColors) {
            val transcriptTheme = rememberTranscriptTheme()
            Column(
                modifier = Modifier.background(transcriptTheme.background),
            ) {
                TranscriptLines(
                    transcript = Transcript.TextPreview.copy(isGenerated = true),
                    searchState = remember { SearchStatePreview },
                    theme = transcriptTheme,
                )
            }
        }
    }
}

private val SearchStatePreview: SearchState
    get() {
        val searchTerm = "lorem"
        return SearchState(
            isSearchOpen = false,
            searchTerm = searchTerm,
            matches = SearchMatches(
                selectedCoordinate = SearchCoordinates(
                    line = 0,
                    match = TranscriptEntry.PreviewList[0].text().lastIndexOf(searchTerm, ignoreCase = true),
                ),
                matchingCoordinates = TranscriptEntry.PreviewList
                    .mapIndexedNotNull { index, entry ->
                        val text = entry.text()
                        val startIndices = searchTerm.toRegex(RegexOption.IGNORE_CASE)
                            .findAll(text)
                            .map { it.range.first }
                            .toList()
                            .takeIf { it.isNotEmpty() }
                        startIndices?.let { index to it }
                    }
                    .toMap(),
            ),
        )
    }
