package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R

/**
 * Cypher: the forced-update screen. Shown instead of the home screen when the
 * installed versionCode is below the bot-published minimum — from the cached
 * config on entry (enforced even offline once known), from the connect gate,
 * or from a 404 on this version's owner-config file. There is no dismiss and
 * no bypass from inside the app: the only way out is the update button (the
 * existing in-app updater, latest rolling release above the installed code)
 * or the retry button, which re-fetches the config and hides the screen if
 * the minimum no longer blocks this build.
 */
@Composable
fun CypherForcedUpdateScreen(
    minVersionName: String?,
    onUpdate: () -> Unit,
    onRetry: () -> Unit,
) {
    val colors = cypherColors()
    CypherBackground(colors = colors) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(R.string.cypher_update_required_title),
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                color = colors.title,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                // Human versionName only; never the raw versionCode.
                text = minVersionName?.let { name ->
                    stringResource(R.string.cypher_update_required_body, name)
                } ?: stringResource(R.string.cypher_update_required_body_generic),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.subtitle,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(32.dp))
            Button(
                onClick = onUpdate,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onButton,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.cypher_update_now))
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                onClick = onRetry,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.accent),
            ) {
                Text(text = stringResource(R.string.cypher_update_retry))
            }
        }
    }
}
