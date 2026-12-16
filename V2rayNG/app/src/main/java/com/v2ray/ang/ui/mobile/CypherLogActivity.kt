package com.v2ray.ang.ui.mobile

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.main.component.CypherLogScreen
import com.v2ray.ang.vm.CypherLogViewModel
import kotlinx.coroutines.launch

/**
 * Cypher: the diagnostic connection log, opened from Settings.
 *
 * This deliberately does not use Android logcat: [CypherLogScreen] reads
 * CypherLog's own persisted connection record, so the Settings entry shows
 * the same real lines the owner can copy/share after a failed connect.
 */
class CypherLogActivity : BaseComponentActivity() {

    private val viewModel: CypherLogViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    if (event is CypherLogViewModel.CypherLogViewModelEvent.ShareLog) {
                        handleShareLog(event.uri, event.title)
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        CypherLogScreen(
            viewModel = viewModel,
            onBackClick = { finish() },
            onShareLog = { viewModel.share(cacheDir) },
        )
    }

    private fun handleShareLog(uri: Uri, title: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TITLE, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(contentResolver, title, uri)
        }
        startActivity(Intent.createChooser(shareIntent, getString(R.string.cypher_logs)))
    }
}
