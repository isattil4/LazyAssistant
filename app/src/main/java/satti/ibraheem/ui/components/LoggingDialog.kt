package satti.ibraheem.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import satti.ibraheem.R
import satti.ibraheem.model.AppLogEntry
import satti.ibraheem.model.LogLevel
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.util.AppToast
import satti.ibraheem.util.ClipboardUtil

@Composable
fun LoggingDialog(
    logs: List<AppLogEntry>,
    currentLogLevel: LogLevel,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()

    var selectedFilterLevel by remember(currentLogLevel) { mutableStateOf<LogLevel?>(currentLogLevel) }
    var searchQuery by remember { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf("") }
    var autoScroll by remember { mutableStateOf(true) }

    LaunchedEffect(searchQuery) {
        if (searchQuery.isEmpty()) {
            debouncedQuery = ""
        } else {
            delay(150L)
            debouncedQuery = searchQuery
        }
    }

    val filteredLogs = remember(logs, selectedFilterLevel, debouncedQuery) {
        val activeFilter = selectedFilterLevel
        logs.filter { entry ->
            val matchesLevel = activeFilter == null || entry.level.priority >= activeFilter.priority
            val matchesSearch = debouncedQuery.isBlank() ||
                entry.message.contains(debouncedQuery, ignoreCase = true) ||
                entry.tag.contains(debouncedQuery, ignoreCase = true) ||
                (entry.details?.contains(debouncedQuery, ignoreCase = true) == true)
            matchesLevel && matchesSearch
        }
    }

    LaunchedEffect(filteredLogs.size, autoScroll) {
        if (autoScroll && filteredLogs.isNotEmpty()) {
            val targetIndex = filteredLogs.lastIndex
            val lastVisibleIndex = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (lastVisibleIndex == -1 || targetIndex - lastVisibleIndex > 12 || listState.isScrollInProgress) {
                listState.scrollToItem(targetIndex)
            } else {
                listState.animateScrollToItem(targetIndex)
            }
        }
    }

    BackHandler(enabled = true) {
        onDismiss()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(20f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .fillMaxHeight()
                    .testTag("app_logging_dialog"),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp,
                border = BorderStroke(1.dp, PulseBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    LoggingDialogTopBar(
                        filteredCount = filteredLogs.size,
                        totalCount = logs.size,
                        onCopyLogs = {
                            val allText = filteredLogs.joinToString("\n") {
                                "[${it.formattedTime}] [${it.level.label}] ${it.tag}: ${it.message}${if (it.details != null) " - ${it.details}" else ""}"
                            }
                            ClipboardUtil.copyText(context, "LazyAss Logs", allText)
                            AppToast.show(
                                context,
                                context.getString(R.string.logging_copied_toast, filteredLogs.size)
                            )
                        },
                        onDismiss = onDismiss
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.logging_search_placeholder),
                                fontSize = 12.sp,
                                color = TextMutedDark
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                tint = TextMutedDark,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        Icons.Default.ClearAll,
                                        contentDescription = stringResource(R.string.logging_clear_search_cd),
                                        tint = TextMutedDark,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PulseCyan,
                            unfocusedBorderColor = PulseBorder,
                            focusedTextColor = TextPrimaryDark,
                            unfocusedTextColor = TextPrimaryDark,
                            cursorColor = PulseCyan
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("logs_search_input")
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.logging_level_label),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = TextMutedDark,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                        )

                        LevelFilterChip(
                            label = stringResource(R.string.logging_level_all),
                            isSelected = selectedFilterLevel == null,
                            color = PulseCyan,
                            onClick = { selectedFilterLevel = null }
                        )

                        LogLevel.entries.forEach { level ->
                            val isSelected = selectedFilterLevel == level
                            val chipColor = when (level) {
                                LogLevel.VERBOSE -> Color.Gray
                                LogLevel.DEBUG -> PulseCyan
                                LogLevel.INFO -> PulseEmerald
                                LogLevel.WARN -> PulseAmber
                                LogLevel.ERROR -> PulseRose
                            }

                            LevelFilterChip(
                                label = level.label,
                                isSelected = isSelected,
                                color = chipColor,
                                onClick = {
                                    selectedFilterLevel = if (isSelected) null else level
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(PulseCardBgElevated)
                            .border(1.dp, PulseBorder, RoundedCornerShape(8.dp))
                    ) {
                        if (filteredLogs.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(
                                        if (logs.isEmpty()) {
                                            R.string.logging_empty
                                        } else {
                                            R.string.logging_no_match
                                        }
                                    ),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = TextMutedDark,
                                        fontStyle = FontStyle.Italic
                                    )
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(filteredLogs, key = { it.id }) { log ->
                                    LogEntryRow(log)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    LoggingDialogBottomBar(
                        autoScroll = autoScroll,
                        onClearLogs = onClearLogs,
                        onToggleAutoScroll = { autoScroll = !autoScroll },
                        onDismiss = onDismiss
                    )
                }
            }
        }
    }
}
