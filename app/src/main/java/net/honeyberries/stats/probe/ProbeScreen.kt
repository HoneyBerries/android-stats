package net.honeyberries.stats.probe

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.honeyberries.stats.ui.BadRed
import net.honeyberries.stats.ui.GoodGreen

/**
 * The "Device support" page. It shows the phone model and Android version, then each sensor
 * check as OK or FAIL. Buttons re-run the checks or copy the report to the clipboard.
 *
 * @param onBack called when the back arrow in the app bar is tapped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProbeScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var results by remember { mutableStateOf<List<ProbeResult>>(emptyList()) }
    // Changing this number re-triggers the LaunchedEffect below (the "Re-run" button).
    var runCount by remember { mutableIntStateOf(0) }
    // True while the checks are running. Starts true because the first run begins right away.
    var running by remember { mutableStateOf(true) }

    // Header text, also used at the top of the copied report.
    val header = "Model: ${Build.MODEL}\nAndroid: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"

    // File reads happen on the IO thread, never the main thread.
    LaunchedEffect(runCount) {
        running = true
        try {
            results = withContext(Dispatchers.IO) { runProbe(context) }
        } finally {
            running = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Device support") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            // The Scaffold in MainActivity already pads for the status bar.
            windowInsets = WindowInsets(0, 0, 0, 0),
        )

        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(header, style = MaterialTheme.typography.titleMedium)

            // Progress bar while the checks run, so an empty list does not look broken.
            if (running) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }

            // One-line summary, shown once the checks have finished.
            if (!running && results.isNotEmpty()) {
                val readable = results.count { it.ok }
                Text(
                    "$readable of ${results.size} checks readable",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            Row(
                modifier = Modifier.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Both buttons are disabled while the checks run; "Copy report" also needs results.
                Button(onClick = { runCount++ }, enabled = !running) { Text("Re-run") }
                Button(enabled = !running && results.isNotEmpty(), onClick = {
                    // Build a plain-text report and put it on the clipboard.
                    val report = buildString {
                        appendLine(header)
                        results.forEach {
                            appendLine("${if (it.ok) "OK  " else "FAIL"} ${it.path}: ${it.detail}")
                        }
                    }
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Stats probe report", report))
                    Toast.makeText(context, "Report copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy report") }
            }

            // Scrollable list of results
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                results.forEach { r ->
                    Column {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                if (r.ok) "OK" else "FAIL",
                                color = if (r.ok) GoodGreen else BadRed,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(r.path, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        }
                        Text(r.detail, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}
