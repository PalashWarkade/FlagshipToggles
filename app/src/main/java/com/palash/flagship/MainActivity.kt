package com.palash.flagship

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val vm: MainVm by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (androidx.compose.foundation.isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                App(vm)
            }
        }
    }
}

@Composable
fun App(vm: MainVm) {
    var tab by remember { mutableIntStateOf(0) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf("Connect" to Icons.Default.Home, "Toggles" to Icons.Default.Settings,
                    "Hunter" to Icons.Default.Search, "Console" to Icons.Default.Edit)
                    .forEachIndexed { i, (n, ic) ->
                        NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(ic, n) }, label = { Text(n) })
                    }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp)) {
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            when (tab) {
                0 -> ConnectScreen(vm)
                1 -> TogglesScreen(vm)
                2 -> HunterScreen(vm)
                else -> ConsoleScreen(vm)
            }
        }
    }
}

@Composable
fun ConnectScreen(vm: MainVm) {
    var port by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(24.dp))
        Text("Flagship Toggles", style = MaterialTheme.typography.headlineMedium)
        Text("Status: ${vm.status}", style = MaterialTheme.typography.titleMedium)
        Text(
            "One-time setup:\n" +
                "1. Connect to Wi-Fi. Enable Developer options, then turn on Wireless debugging.\n" +
                "2. Open this app in split-screen or a floating window (so the dialog stays open).\n" +
                "3. In Wireless debugging tap 'Pair device with pairing code'.\n" +
                "4. Type the pairing port and code below and tap Pair, then Connect."
        )
        OutlinedTextField(port, { port = it }, label = { Text("Pairing port") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(code, { code = it }, label = { Text("Pairing code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.pair(port, code) }, enabled = !vm.busy) { Text("Pair") }
            Button(onClick = { vm.connect() }, enabled = !vm.busy) { Text(if (vm.connected) "Reconnect" else "Connect") }
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Switch(vm.autoReapply, { vm.setAutoReapply(it) })
            Spacer(Modifier.width(8.dp)); Text("Reapply my enabled toggles on connect")
        }
    }
}

@Composable
fun TogglesScreen(vm: MainVm) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.refreshStates() }, enabled = vm.connected) { Text("Refresh") }
                OutlinedButton(onClick = { vm.reapply() }, enabled = vm.connected) { Text("Reapply enabled") }
            }
            if (!vm.connected) Text("Connect first (Connect tab).", color = MaterialTheme.colorScheme.error)
        }
        items(vm.all, key = { it.id }) { t ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(t.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Switch(vm.states[t.id] == true, { vm.set(t, it) }, enabled = vm.connected && !vm.busy)
                    }
                    Text(t.desc, style = MaterialTheme.typography.bodySmall)
                    Text(t.confidence.label, style = MaterialTheme.typography.labelSmall)
                    vm.notes[t.id]?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                    if (t.custom) TextButton(onClick = { vm.removeCustom(t) }) { Text("Remove") }
                }
            }
        }
    }
}

@Composable
fun HunterScreen(vm: MainVm) {
    var filter by remember { mutableStateOf("") }
    var scanMode by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Find the real flags: 1) Take Snapshot A. 2) In system Settings, change the feature you want " +
                "(e.g. a blur or fingerprint animation option). 3) Take Snapshot B. Changed keys appear below; tap one to make a toggle.",
            style = MaterialTheme.typography.bodySmall
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.takeSnapshot(true) }, enabled = vm.connected && !vm.busy) { Text(if (vm.snapA != null) "A ✓" else "Snapshot A") }
            Button(onClick = { vm.takeSnapshot(false) }, enabled = vm.connected && !vm.busy) { Text(if (vm.snapB != null) "B ✓" else "Snapshot B") }
        }
        OutlinedTextField(filter, { filter = it }, label = { Text("Filter (blur, gauss, oplus, anim, ripple, finger…)") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Switch(scanMode, { scanMode = it }); Spacer(Modifier.width(8.dp)); Text(if (scanMode) "Keyword scan of snapshot" else "Diff A → B")
        }
        if (scanMode) {
            LazyColumn { items(vm.scan(filter.ifBlank { "oplus" })) { (k, v) ->
                Text("$k = $v", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp)) } }
        } else {
            val d = vm.diff().filter { filter.isBlank() || it.first.contains(filter, true) || it.third?.contains(filter, true) == true }
            LazyColumn {
                items(d) { (k, o, n) ->
                    Column(Modifier.fillMaxWidth().clickable { vm.makeToggle(k, o, n) }.padding(vertical = 4.dp)) {
                        Text(k, style = MaterialTheme.typography.labelLarge)
                        Text("${o ?: "(none)"}  →  ${n ?: "(removed)"}", style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
fun ConsoleScreen(vm: MainVm) {
    var cmd by remember { mutableStateOf("getprop | grep -iE 'oplus|blur|gauss'") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(cmd, { cmd = it }, label = { Text("adb shell command") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = { vm.run(cmd) }, enabled = vm.connected && !vm.busy) { Text("Run") }
        SelectionContainer { Text(vm.consoleOut, modifier = Modifier.verticalScroll(rememberScrollState())) }
    }
}
