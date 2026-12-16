package com.v2ray.ang.vm

import android.app.Application
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CypherLog
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cypher: the Logs screen's state, mirroring [LogcatViewModel]'s share pattern. The
 * lines come from [CypherLog]'s file (newest last); copy puts them all on the
 * clipboard and share writes them to a cache file served through the FileProvider,
 * so the owner can send the log after a failed connect.
 */
class CypherLogViewModel(application: Application) : BaseViewModel(application) {

    sealed interface CypherLogViewModelEvent : ViewModelEvent {
        data class ShareLog(val uri: Uri, val title: String) : CypherLogViewModelEvent
    }

    private val _logLines = MutableStateFlow<List<String>>(emptyList())
    val logLines: StateFlow<List<String>> = _logLines.asStateFlow()

    private var liveJob: Job? = null

    fun load() {
        viewModelScope.launch(Dispatchers.IO) {
            _logLines.value = CypherLog.readAll(app)
        }
    }

    /**
     * Owner order (2026-12-15): logs are live while the screen is
     * open — poll the log file once a second and publish only real
     * changes, so no exit/re-enter is needed to see new lines.
     */
    fun startLive() {
        if (liveJob?.isActive == true) return
        liveJob = viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                val lines = CypherLog.readAll(app)
                if (lines != _logLines.value) {
                    _logLines.value = lines
                }
                delay(1_000L)
            }
        }
    }

    fun stopLive() {
        liveJob?.cancel()
        liveJob = null
    }

    fun copyAll() {
        val all = _logLines.value.joinToString("\n")
        Utils.setClipboard(app, all)
        toast(R.string.toast_success)
    }

    fun clear() {
        viewModelScope.launch(Dispatchers.IO) {
            CypherLog.clear(app)
            _logLines.value = CypherLog.readAll(app)
            toast(R.string.cypher_logs_cleared)
        }
    }

    fun share(cacheDir: File) {
        viewModelScope.launch(Dispatchers.IO) {
            val logText = _logLines.value.joinToString("\n")
            try {
                val shareDir = File(cacheDir, "shared_logs").apply { mkdirs() }
                shareDir.listFiles()?.forEach { it.delete() }

                val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
                val logFile = File(shareDir, "Cypher_log_$timestamp.txt")
                logFile.writeText(logText, Charsets.UTF_8)

                val uri = FileProvider.getUriForFile(
                    app,
                    "${app.packageName}.cache",
                    logFile
                )
                _viewModelEvent.send(CypherLogViewModelEvent.ShareLog(uri, logFile.name))
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to share Cypher log", e)
                toastError(R.string.toast_failure)
            }
        }
    }
}
