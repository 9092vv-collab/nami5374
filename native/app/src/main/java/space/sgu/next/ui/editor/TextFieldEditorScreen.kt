package space.sgu.next.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextFieldEditorScreen(
    title: String,
    hint: String = "",
    initialValue: String,
    monospace: Boolean = false,
    onSave: (String) -> Unit,
    onBack: () -> Unit,
) {
    var text by remember(title, initialValue) { mutableStateOf(initialValue) }
    val dirty = text != initialValue
    val clipboard = LocalClipboardManager.current

    fun commitAndBack() {
        if (dirty) onSave(text)
        onBack()
    }

    BackHandler(onBack = ::commitAndBack)

    val lineCount = if (text.isEmpty()) 0 else text.count { it == '\n' } + 1

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = title,
                subtitle = "${text.length}자 · ${lineCount}줄" + if (dirty) " · 수정됨" else "",
                onBack = ::commitAndBack,
                actions = {
                    if (dirty) {
                        TextButton(onClick = { onBack() }) {
                            Text("취소", color = NamiColors.Sub)
                        }
                    }
                    IconButton(onClick = { clipboard.setText(AnnotatedString(text)) }) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "복사", tint = NamiColors.Ink)
                    }
                    IconButton(
                        onClick = {
                            onSave(text)
                            onBack()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = "저장",
                            tint = if (dirty) NamiColors.Accent else NamiColors.Ink,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                },
            )
        },
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding(), start = 16.dp, end = 16.dp, bottom = 16.dp),
        ) {
            if (hint.isNotBlank()) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Sub,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = if (monospace) {
                    MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
                } else {
                    MaterialTheme.typography.bodyMedium
                },
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = NamiColors.Card,
                    focusedContainerColor = NamiColors.Card,
                    unfocusedBorderColor = NamiColors.Line,
                    focusedBorderColor = NamiColors.Ink,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "뒤로 가기 또는 ✓ 버튼으로 자동 저장됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Sub,
                )
                Text(
                    text = "${text.length}자",
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Sub,
                )
            }
        }
    }
}
