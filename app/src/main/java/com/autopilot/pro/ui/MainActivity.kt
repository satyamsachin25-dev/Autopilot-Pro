package com.autopilot.pro.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.autopilot.pro.core.service.ServiceHealthState
import com.autopilot.pro.data.local.ActivityLogEntity
import com.autopilot.pro.data.local.AutomationTask
import com.autopilot.pro.data.local.ProxyProfile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                AutoPilotApp(viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoPilotApp(viewModel: MainViewModel) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Dashboard", "Tasks", "Proxies", "Logs")

    val health by viewModel.healthState.collectAsState()
    val tasks by viewModel.tasks.collectAsState()
    val proxies by viewModel.proxies.collectAsState()
    val logs by viewModel.logs.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AutoPilot Pro V6", fontWeight = FontWeight.Bold) }
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, label ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = { Text(label.take(1), fontWeight = FontWeight.Bold) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            when (selectedTab) {
                0 -> DashboardScreen(
                    health = health,
                    taskCount = tasks.size,
                    proxyCount = proxies.size,
                    onQuickStart = {
                        val firstId = tasks.firstOrNull()?.id ?: -1L
                        viewModel.startTask(firstId)
                    },
                    onStop = { viewModel.stopService() }
                )
                1 -> TasksScreen(
                    tasks = tasks,
                    onAddTask = { title, urls -> viewModel.addTask(title, urls) },
                    onRunTask = { viewModel.startTask(it.id) },
                    onDeleteTask = { viewModel.deleteTask(it) }
                )
                2 -> ProxiesScreen(
                    proxies = proxies,
                    onAddProxy = { name, host, port -> viewModel.addProxy(name, host, port) },
                    onDeleteProxy = { viewModel.deleteProxy(it) }
                )
                3 -> LogsScreen(
                    logs = logs,
                    onClear = { viewModel.clearLogs() }
                )
            }
        }
    }
}

@Composable
fun DashboardScreen(
    health: ServiceHealthState,
    taskCount: Int,
    proxyCount: Int,
    onQuickStart: () -> Unit,
    onStop: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (health.isRunning) "Engine Status: RUNNING" else "Engine Status: IDLE",
                style = MaterialTheme.typography.titleMedium,
                color = if (health.isRunning) Color(0xFF4CAF50) else Color(0xFFFFB74D),
                fontWeight = FontWeight.Bold
            )
            Text("Privilege Mode: ${health.privilegeMode.name}")
            Text("Battery: ${health.batteryPercent}%  |  RAM: ${health.ramUsagePercent}%")
            Text("Saved Tasks: $taskCount  |  Proxies: $proxyCount")
            Text(health.statusMessage, style = MaterialTheme.typography.bodySmall)
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            onClick = onQuickStart,
            modifier = Modifier.weight(1f),
            enabled = !health.isRunning
        ) {
            Text("Start Engine")
        }
        Button(
            onClick = onStop,
            modifier = Modifier.weight(1f),
            enabled = health.isRunning,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))
        ) {
            Text("Stop Engine")
        }
    }
}

@Composable
fun TasksScreen(
    tasks: List<AutomationTask>,
    onAddTask: (String, String) -> Unit,
    onRunTask: (AutomationTask) -> Unit,
    onDeleteTask: (AutomationTask) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var urls by remember { mutableStateOf("") }

    OutlinedTextField(
        value = title,
        onValueChange = { title = it },
        label = { Text("Task Name") },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(8.dp))
    OutlinedTextField(
        value = urls,
        onValueChange = { urls = it },
        label = { Text("Target URLs (comma or newline separated)") },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(8.dp))
    Button(
        onClick = {
            onAddTask(title, urls)
            title = ""
            urls = ""
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("Add Task")
    }

    Spacer(modifier = Modifier.height(12.dp))

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(tasks, key = { it.id }) { task ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(task.title, fontWeight = FontWeight.Bold)
                    Text("Mode: ${task.mode.name} | Tabs: ${task.tabCount}", style = MaterialTheme.typography.bodySmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onRunTask(task) }) { Text("Run") }
                        OutlinedButton(onClick = { onDeleteTask(task) }) { Text("Delete") }
                    }
                }
            }
        }
    }
}

@Composable
fun ProxiesScreen(
    proxies: List<ProxyProfile>,
    onAddProxy: (String, String, Int) -> Unit,
    onDeleteProxy: (ProxyProfile) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("8080") }

    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Proxy Label (e.g. US-Res-1)") },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            label = { Text("Host / IP") },
            modifier = Modifier.weight(2f)
        )
        OutlinedTextField(
            value = portText,
            onValueChange = { portText = it },
            label = { Text("Port") },
            modifier = Modifier.weight(1f)
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
    Button(
        onClick = {
            val port = portText.toIntOrNull() ?: 8080
            onAddProxy(name, host, port)
            name = ""
            host = ""
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("Add Proxy")
    }

    Spacer(modifier = Modifier.height(12.dp))

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(proxies, key = { it.id }) { proxy ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(proxy.name, fontWeight = FontWeight.Bold)
                        Text("${proxy.host}:${proxy.port} (${proxy.latencyMs}ms)", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = { onDeleteProxy(proxy) }) {
                        Text("Remove")
                    }
                }
            }
        }
    }
}

@Composable
fun LogsScreen(
    logs: List<ActivityLogEntity>,
    onClear: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Activity Logs (${logs.size})", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = onClear) { Text("Clear") }
    }
    Spacer(modifier = Modifier.height(8.dp))

    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(logs, key = { it.id }) { log ->
            val time = formatter.format(Date(log.timestamp))
            Text(
                text = "[$time] [${log.level}] T${log.tabIndex}: ${log.message}",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
