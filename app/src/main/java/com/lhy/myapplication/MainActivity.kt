package com.lhy.myapplication

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.*

// DataStore 声明
private val Context.dataStore by preferencesDataStore(name = "UriScheduler")

data class UriItem(
    val id: String = UUID.randomUUID().toString(),
    val uriString: String
)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 【关键】App 启动时自动发送列表中的所有 URI
        autoSendScheduledUris()

        enableEdgeToEdge()
        setContent {
            MyAppContent { uri ->
                trySendUri(uri, false)
            }
        }
    }

    private fun autoSendScheduledUris() {
        // 在后台线程读取并清空
        lifecycleScope.launchWhenCreated {
            val savedUris = readScheduledUris()
            if (savedUris.isNotEmpty()) {
                savedUris.forEach { item ->
                    trySendUri(item.uriString, true)
                }
            }
        }
    }

    private fun trySendUri(uriString: String, checkTime: Boolean) {
        val now = Calendar.getInstance()
        val hour = now.get(Calendar.HOUR_OF_DAY)

        val shouldSend = when {
            // 早晨 7:00 ～ 9:00（含 7 点，不含 9 点）
            hour in 7..8 && uriString.contains("海智中心") -> true
            // 下午 17:00 ～ 20:00（含 17 点，不含 20 点）
            hour in 17..19 && uriString.contains("西溪璞园") -> true
            else -> false
        }

        if (!shouldSend && checkTime) {
            // 可选：调试时可加日志或 Toast，正式版建议移除
            Toast.makeText(this, "当前时间不满足发送条件，已跳过", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString))
            try {
                startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(this, "无法打开该 URI", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "URI 格式错误: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    // --- DataStore 操作 ---
    suspend fun readScheduledUris(): List<UriItem> {
        val prefs = dataStore.data.first()
        return prefs[URIS_KEY]?.split("||")?.mapNotNull { str ->
            str.split("::").takeIf { it.size == 2 }?.let { parts ->
                UriItem(parts[0], parts[1])
            }
        } ?: emptyList()
    }

     suspend fun saveScheduledUris(uris: List<UriItem>) {
        val serialized = uris.joinToString("||") { "${it.id}::${it.uriString}" }
        dataStore.edit { settings ->
            settings[URIS_KEY] = serialized
        }
    }

    private suspend fun clearScheduledUris() {
        dataStore.edit { settings ->
            settings.remove(URIS_KEY)
        }
    }

    companion object {
        private val URIS_KEY = stringPreferencesKey("scheduled_uris")
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MyAppContent(onSendUri: (String) -> Unit) {
    val context = LocalContext.current
    var inputUri by remember { mutableStateOf("") }
    var uriList by remember { mutableStateOf<List<UriItem>>(emptyList()) }

    // 初始化：从 DataStore 读取
    LaunchedEffect(Unit) {
        uriList = runBlocking {
            (context as MainActivity).readScheduledUris()
        }
    }

    // 保存列表到 DataStore
    fun saveList() {
        runBlocking {
            (context as MainActivity).saveScheduledUris(uriList)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = inputUri,
            onValueChange = { inputUri = it },
            label = { Text("输入 URI") },
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onSendUri(inputUri) },
                enabled = inputUri.isNotBlank()
            ) {
                Text("发送")
            }

            Button(
                onClick = {
                    if (inputUri.isNotBlank()) {
                        uriList = uriList + UriItem(uriString = inputUri)
                        saveList()
                        inputUri = ""
                    }
                }
            ) {
                Text("添加到启动列表")
            }
        }

        Text("启动时自动发送列表 (${uriList.size} 项)", style = MaterialTheme.typography.titleMedium)

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(uriList) { index, item ->
                SwipeToDismissRow(
                    onDelete = {
                        uriList = uriList.toMutableList().apply { removeAt(index) }
                        saveList()
                    },
                    onMoveUp = {
                        if (index > 0) {
                            val newList = uriList.toMutableList()
                            newList[index] = uriList[index - 1]
                            newList[index - 1] = item
                            uriList = newList
                            saveList()
                        }
                    },
                    onMoveDown = {
                        if (index < uriList.size - 1) {
                            val newList = uriList.toMutableList()
                            newList[index] = uriList[index + 1]
                            newList[index + 1] = item
                            uriList = newList
                            saveList()
                        }
                    },
                    uri = item.uriString
                )
            }
        }
    }
}

@Composable
fun SwipeToDismissRow(
    uri: String,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    var showActions by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = { showActions = !showActions }
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = uri, style = MaterialTheme.typography.bodyMedium)

            if (showActions) {
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(onClick = onMoveUp) { Text("↑") }
                    FilledTonalButton(onClick = onMoveDown) { Text("↓") }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "删除")
                    }
                }
            }
        }
    }
}