package com.example.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.runJournal

@Composable
internal fun JournalControls(onExport: () -> Unit) {
    val journal = LocalContext.current.runJournal
    var open by rememberSaveable { mutableStateOf(false) }
    var marked by rememberSaveable { mutableStateOf(false) }
    Row {
        TextButton(onClick = { open = true }) { Text("运行日志与报错") }
        TextButton(onClick = {
            journal.event("用户标记：开始复现")
            marked = true
        }) { Text(if (marked) "再次标记起点" else "标记复现起点") }
    }
    if (open) {
        var revision by remember { mutableIntStateOf(0) }
        val report by produceState("正在读取…", revision) {
            value = try { journal.report(preview = true) }
            catch (e: java.io.IOException) { "日志读取失败（${e.javaClass.simpleName}）" }
        }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("运行日志与报错") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer { Text(report, fontSize = 12.sp) }
                }
            },
            confirmButton = { TextButton(onClick = onExport) { Text("导出 TXT") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { revision++ }) { Text("刷新") }
                    TextButton(onClick = { open = false }) { Text("关闭") }
                }
            }
        )
    }
}
