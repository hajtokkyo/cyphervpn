package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.CypherLogViewModel

/**
 * Cypher: the diagnostic log. Every step of a connection — provisioning, the SNI
 * rolled for the entry, each attempt, the exit-IP check with its per-endpoint
 * answers, the Psiphon toggle, errors — is recorded here with a timestamp, newest
 * last, so a failed connect can be read and shared instead of guessed. Same
 * palette and cards as the home screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CypherLogScreen(
    viewModel: CypherLogViewModel,
    onBackClick: () -> Unit,
    onShareLog: () -> Unit,
) {
    val context = LocalContext.current
    val lines by viewModel.logLines.collectAsStateWithLifecycle()
    val colors = cypherColors()
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) { viewModel.startLive() }
    DisposableEffect(Unit) { onDispose { viewModel.stopLive() } }
    // Newest last: follow the log as lines arrive.
    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) listState.scrollToItem(lines.lastIndex)
    }

    CypherBackground(colors = colors) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            // Top bar: back, title, copy / share / clear / refresh.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.card),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_back_24dp),
                        contentDescription = stringResource(R.string.acc_back),
                        tint = colors.title,
                    )
                }
                Text(
                    text = stringResource(R.string.cypher_logs),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.title,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                )
                IconButton(onClick = { viewModel.copyAll() }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_copy),
                        contentDescription = stringResource(R.string.acc_copy_log),
                        tint = colors.title,
                    )
                }
                IconButton(onClick = onShareLog) {
                    Icon(
                        painter = painterResource(R.drawable.ic_share_24dp),
                        contentDescription = stringResource(R.string.acc_share_log),
                        tint = colors.title,
                    )
                }
                IconButton(onClick = { viewModel.clear() }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete_24dp),
                        contentDescription = stringResource(R.string.acc_clear_log),
                        tint = colors.title,
                    )
                }
                IconButton(onClick = { viewModel.load() }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_restore_24dp),
                        contentDescription = stringResource(R.string.acc_refresh),
                        tint = colors.title,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // The log itself: a dark terminal card, monospace lines, scrollable.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.logCard)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                if (lines.isEmpty()) {
                    Text(
                        text = stringResource(R.string.cypher_logs_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.logText,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScrollbar(listState),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // Keyed by position, not by text: two identical lines in one
                        // second are valid log entries and must both render.
                        items(count = lines.size, key = { it }) { index ->
                            val line = lines[index]
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                ),
                                color = colors.logText,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {},
                                        onLongClick = { Utils.setClipboard(context, line) },
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}
