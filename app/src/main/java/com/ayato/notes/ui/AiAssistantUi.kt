package com.ayato.notes.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ayato.notes.ai.AiAssistantStatus
import com.ayato.notes.ai.AiOperation
import com.ayato.notes.ai.AiOperationGroup
import com.ayato.notes.ai.AiProviderConfig
import com.ayato.notes.ai.AiResultPlacement

@Composable
internal fun AiAssistantEntryButton(state: EditorUiState, viewModel: EditorViewModel) {
    var menuExpanded by remember { mutableStateOf(false) }
    var operationPickerVisible by rememberSaveable(state.noteId) { mutableStateOf(false) }
    var settingsVisible by rememberSaveable(state.noteId) { mutableStateOf(false) }
    var pendingOperation by remember { mutableStateOf<AiOperation?>(null) }

    IconButton(
        onClick = { menuExpanded = true },
        enabled = !state.isLoading && !state.loadFailed,
        modifier = Modifier.semantics { contentDescription = "AI 总结与改写" }
    ) {
        Icon(Icons.Default.AutoAwesome, contentDescription = null)
    }
    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
        DropdownMenuItem(
            text = { Text("AI 总结与改写") },
            leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
            onClick = {
                menuExpanded = false
                operationPickerVisible = true
            }
        )
        DropdownMenuItem(
            text = { Text("AI 服务设置") },
            leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
            onClick = {
                menuExpanded = false
                settingsVisible = true
            }
        )
    }

    if (operationPickerVisible) {
        AiOperationPickerDialog(
            hasContent = state.body.isNotBlank(),
            onDismiss = { operationPickerVisible = false },
            onSelect = { operation ->
                operationPickerVisible = false
                if (!state.aiAssistant.config.isConfigured) {
                    pendingOperation = operation
                    settingsVisible = true
                } else {
                    viewModel.prepareAiOperation(operation, state.title, state.body)
                }
            }
        )
    }

    if (settingsVisible) {
        AiProviderSettingsDialog(
            state = state.aiAssistant,
            viewModel = viewModel,
            onDismiss = {
                settingsVisible = false
                pendingOperation = null
            },
            onSaved = {
                settingsVisible = false
                pendingOperation?.let { operation ->
                    val latest = viewModel.uiState.value
                    viewModel.prepareAiOperation(operation, latest.title, latest.body)
                }
                pendingOperation = null
            }
        )
    }

    val aiState = state.aiAssistant
    when (aiState.status) {
        AiAssistantStatus.IDLE -> Unit
        AiAssistantStatus.DISCLOSURE_REQUIRED -> AlertDialog(
            onDismissRequest = viewModel::dismissAiAssistant,
            title = { Text("发送到外部 AI 服务？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("操作：${aiState.operation?.label.orEmpty()}")
                    Text("本次会发送当前笔记标题和完整正文，以及所选任务指令，到你配置的 HTTPS 服务：")
                    Text(aiState.config.endpoint, style = MaterialTheme.typography.bodySmall)
                    if (aiState.hasSavedApiKey) {
                        Text("已保存的认证密钥也会随请求发送到这个地址。")
                    }
                    Text("图片、录音和标签不会发送。只有点击“发送并生成”后才会发出请求；未确认时不会上传笔记。")
                    Text("外部服务如何保留或使用已收到的内容由服务提供方决定，请先确认该服务适合接收这篇笔记。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("请求发出后无法从外部服务撤回。")
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmAiOperation) { Text("发送并生成") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissAiAssistant) { Text("取消") }
            }
        )
        AiAssistantStatus.GENERATING -> AlertDialog(
            onDismissRequest = viewModel::dismissAiAssistant,
            title = { Text("正在生成预览") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text("正在将已确认的笔记内容发送到你配置的 AI 服务；结果生成后会先显示预览。")
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissAiAssistant) { Text("关闭") }
            }
        )
        AiAssistantStatus.FAILED -> AlertDialog(
            onDismissRequest = viewModel::dismissAiAssistant,
            title = { Text("AI 操作失败") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(aiState.error ?: "AI 操作失败，请检查设置或网络后重试。")
                    Text("普通笔记的查看、编辑和保存不依赖网络或 AI 服务。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::retryAiOperation) { Text("重新确认并重试") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissAiAssistant) { Text("关闭") }
            }
        )
        AiAssistantStatus.PREVIEW -> AiResultPreviewDialog(
            state = aiState,
            viewModel = viewModel,
            onDismiss = viewModel::dismissAiAssistant
        )
    }
}

@Composable
private fun AiOperationPickerDialog(
    hasContent: Boolean,
    onDismiss: () -> Unit,
    onSelect: (AiOperation) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI 总结与改写") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                AiOperationGroup.entries.forEach { group ->
                    Text(
                        group.label,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    AiOperation.entries.filter { it.group == group }.forEach { operation ->
                        TextButton(
                            onClick = { onSelect(operation) },
                            enabled = hasContent,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(operation.label, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                if (!hasContent) {
                    Text("先在正文中写入内容，AI 操作才可用。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } }
    )
}

@Composable
private fun AiProviderSettingsDialog(
    state: com.ayato.notes.ai.AiAssistantUiState,
    viewModel: EditorViewModel,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    var endpoint by rememberSaveable(state.config.endpoint) { mutableStateOf(state.config.endpoint) }
    var model by rememberSaveable(state.config.model) { mutableStateOf(state.config.model) }
    var apiKey by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI 服务设置") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("使用兼容 Chat Completions 格式的服务；地址和模型由你选择，不预设或绑定单一厂商。笔记正文只在每次确认外发后发送；服务方的数据保留和使用方式以其政策为准。")
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it; error = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("HTTPS API 地址") },
                    placeholder = { Text("https://服务地址/v1/chat/completions") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it; error = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("模型名称") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it; error = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("API 密钥（可选）") },
                    placeholder = { Text(if (state.hasSavedApiKey) "留空保留已保存的密钥" else "仅在服务要求时填写") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                Text(
                    if (state.hasSavedApiKey) "密钥已使用 Android Keystore 加密保存在本机应用私有目录；不会进入 NoteFlow ZIP 备份。"
                    else "密钥保存在本机加密区域，不写入源码或笔记备份。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (state.hasSavedApiKey) {
                    TextButton(onClick = { viewModel.clearAiApiKey(); apiKey = "" }) {
                        Text("删除本机已保存密钥")
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = viewModel.saveAiProviderSettings(AiProviderConfig(endpoint, model), apiKey)
                if (error == null) {
                    apiKey = ""
                    onSaved()
                }
            }) { Text("保存设置") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun AiResultPreviewDialog(
    state: com.ayato.notes.ai.AiAssistantUiState,
    viewModel: EditorViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val operation = state.operation
    val isSummary = operation?.group == AiOperationGroup.SUMMARY

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${operation?.label ?: "AI"}预览") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.sourceTitle.isNotBlank()) {
                    Text("原文标题：${state.sourceTitle}", style = MaterialTheme.typography.bodySmall)
                }
                Text("原文正文（尚未修改）", style = MaterialTheme.typography.titleSmall)
                Text(state.sourceBody, style = MaterialTheme.typography.bodySmall)
                Text("AI 结果", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Text(state.result, style = MaterialTheme.typography.bodyMedium)
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text(
                    "只有选择下面的写入方式后，结果才会进入笔记；你也可以复制或放弃。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { viewModel.applyAiResult(AiResultPlacement.REPLACE) }) {
                    Text(if (isSummary) "替换原文" else "接受改写并替换原文")
                }
                TextButton(onClick = { viewModel.applyAiResult(AiResultPlacement.APPEND) }) {
                    Text(if (isSummary) "写入正文（保留原文）" else "插入改写（保留原文）")
                }
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("NoteFlow AI 结果", state.result))
                    viewModel.dismissAiAssistant()
                }) { Text("复制结果") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("放弃") } }
    )
}
