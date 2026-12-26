package com.bqsqwad.ai.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bqsqwad.ai.core.CodronTour

/** A50: first-run tour card (same steps as the website's WorkspaceTour). */
@Composable
fun CodronTourCard(canChat: Boolean, onTab: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(CodronTour.PREFS, Context.MODE_PRIVATE) }
    var step by remember { mutableStateOf(if (CodronTour.shouldShow(prefs.getString(CodronTour.KEY, null), canChat)) 0 else -1) }
    if (step < 0) return
    val s = CodronTour.STEPS[step]
    val last = step == CodronTour.STEPS.size - 1
    fun finish() {
        prefs.edit().putString(CodronTour.KEY, "done").apply()
        step = -1
        onTab("agent")
    }
    fun go(i: Int) { step = CodronTour.clamp(i); onTab(CodronTour.STEPS[step].tab) }
    Card(modifier.fillMaxWidth().padding(12.dp).semantics { paneTitle = "Quick tour" }, elevation = CardDefaults.cardElevation(6.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Quick tour · ${step + 1} of ${CodronTour.STEPS.size}", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(s.title, fontWeight = FontWeight.SemiBold)
                    Text(s.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { finish() }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Close the tour") }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { finish() }) { Text("Skip") }
                Spacer(Modifier.weight(1f))
                if (step > 0) OutlinedButton(onClick = { go(step - 1) }) { Text("Back") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { if (last) finish() else go(step + 1) }) { Text(if (last) "Start building" else "Next") }
            }
        }
    }
}
