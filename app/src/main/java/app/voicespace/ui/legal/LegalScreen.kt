package app.voicespace.ui.legal

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.voicespace.ui.theme.Rift
import app.voicespace.ui.theme.Unbounded

enum class LegalDoc(val key: String, val title: String) {
    PRIVACY("privacy", "Privacy Policy"),
    TERMS("terms", "Terms of Use"),
    GUIDELINES("guidelines", "Community Guidelines");

    companion object { fun from(key: String) = entries.firstOrNull { it.key == key } ?: PRIVACY }
}

/** Shows one of the bundled legal documents (assets/legal, a small Markdown subset). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegalScreen(doc: LegalDoc, onBack: () -> Unit) {
    val context = LocalContext.current
    val lines = remember(doc) {
        runCatching { context.assets.open("legal/${doc.key}.md").bufferedReader().readLines() }.getOrDefault(listOf("Couldn't open this document."))
            .filter { it.isNotBlank() }.drop(1) // the first line is the title, shown in the bar
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(doc.title) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
        )
        LazyColumn(Modifier.padding(horizontal = 20.dp)) {
            items(lines) { line ->
                when {
                    line.startsWith("## ") -> Text(
                        line.removePrefix("## "), fontFamily = Unbounded, fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleMedium, color = Rift.Cyan,
                        modifier = Modifier.padding(top = 18.dp, bottom = 6.dp).semantics { heading() },
                    )
                    line.startsWith("- ") -> Row(Modifier.padding(start = 4.dp, bottom = 6.dp)) {
                        Text("•  ", color = Rift.Violet)
                        Text(inline(line.removePrefix("- ")), style = MaterialTheme.typography.bodyMedium)
                    }
                    else -> Text(inline(line), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 10.dp))
                }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(24.dp)) }
        }
    }
}

/** **bold** spans. */
private fun inline(text: String): AnnotatedString = buildAnnotatedString {
    var bold = false
    text.split("**").forEach { part ->
        if (bold) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(part) } else append(part)
        bold = !bold
    }
}
