package com.example.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.ai.LocalModel

@Composable
fun OfflineModelControls() {
    val model by LocalModel.state.collectAsState()
    val percent = model.percent
    when {
        percent != null -> Text(
            text = "Downloading ${model.filePosition}... $percent%  (keep the app open)",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary
        )

        model.installed -> {
            Text(
                text = "GUI-Owl 1.5 2B is ready. The first step also loads the model.",
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedButton(onClick = { LocalModel.delete() }, modifier = Modifier.fillMaxWidth()) {
                Text("Delete model")
            }
        }

        else -> Button(
            onClick = { LocalModel.download() },
            modifier = Modifier.fillMaxWidth().testTag("local_model_download")
        ) {
            Text("Download model (about 1.7 GB, use Wi-Fi)")
        }
    }
    model.note?.let {
        Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}
