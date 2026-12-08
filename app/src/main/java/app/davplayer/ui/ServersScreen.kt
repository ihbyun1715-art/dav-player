@file:OptIn(ExperimentalMaterial3Api::class)

package app.davplayer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.davplayer.data.Server

@Composable
fun ServersScreen(
    servers: List<Server>,
    onOpen: (Server) -> Unit,
    onSave: (Server) -> Unit,
    onDelete: (Server) -> Unit,
) {
    var editing by remember { mutableStateOf<Server?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Server?>(null) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("DAV 플레이어") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("서버 추가") },
            )
        },
    ) { pad ->
        if (servers.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(pad).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "NAS의 WebDAV 주소를 추가하세요.\n\n예) https://내nas.synology.me:5006\n집 안에서는 http://192.168.0.10:5005",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(pad)) {
                items(servers, key = { it.id }) { s ->
                    ListItem(
                        headlineContent = { Text(s.name) },
                        supportingContent = { Text(s.url, maxLines = 1) },
                        leadingContent = { Icon(Icons.Filled.Storage, contentDescription = null) },
                        trailingContent = {
                            Row {
                                IconButton(onClick = { editing = s }) { Icon(Icons.Filled.Edit, "편집") }
                                IconButton(onClick = { deleting = s }) { Icon(Icons.Filled.Delete, "삭제") }
                            }
                        },
                        modifier = Modifier.clickable { onOpen(s) },
                    )
                }
            }
        }
    }

    if (creating || editing != null) {
        ServerDialog(
            initial = editing,
            onDismiss = { creating = false; editing = null },
            onSave = {
                onSave(it)
                creating = false
                editing = null
            },
        )
    }

    deleting?.let { s ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("서버 삭제") },
            text = { Text("'${s.name}' 서버를 목록에서 지울까요? NAS의 파일은 그대로 남아요.") },
            confirmButton = { TextButton(onClick = { onDelete(s); deleting = null }) { Text("삭제") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("취소") } },
        )
    }
}

@Composable
private fun ServerDialog(initial: Server?, onDismiss: () -> Unit, onSave: (Server) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var url by remember { mutableStateOf(initial?.url ?: "") }
    var user by remember { mutableStateOf(initial?.username ?: "") }
    var pass by remember { mutableStateOf(initial?.password ?: "") }
    var insecure by remember { mutableStateOf(initial?.allowInsecure ?: false) }
    var showPass by remember { mutableStateOf(false) }
    var gentle by remember { mutableStateOf(initial?.gentle ?: false) }
    val parsed = Server.parseBaseUrl(url)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "서버 추가" else "서버 편집") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("이름 (예: 우리집 NAS)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    label = { Text("WebDAV 주소") },
                    placeholder = { Text("https://nas.synology.me:5006/music") },
                    singleLine = true,
                    isError = url.isNotBlank() && parsed == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = user, onValueChange = { user = it },
                    label = { Text("사용자 이름") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = pass, onValueChange = { pass = it },
                    label = { Text("비밀번호") }, singleLine = true,
                    visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPass = !showPass }) {
                            Icon(if (showPass) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "비밀번호 보기")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = gentle, onCheckedChange = { gentle = it })
                    Text("서버 부담 최소화 (지인 서버 등)")
                }
                Text(
                    "하위 폴더 미리 받기를 끄고, 30분 안에 본 폴더는 저장된 목록을 쓰고, 폴더 전체 재생은 천천히 최대 30개 폴더까지만 찾아요. 과도한 요청으로 차단되는 걸 막아줘요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = insecure, onCheckedChange = { insecure = it })
                    Text("자체 서명 인증서 허용")
                }
                if (insecure) {
                    Text(
                        "이 서버에 한해 인증서 검증을 건너뜁니다. 직접 관리하는 NAS처럼 믿을 수 있는 서버에만 켜세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    "Synology: 패키지 센터 → WebDAV Server 설치 후 HTTPS 5006 / HTTP 5005 포트를 사용해요. 주소 뒤에 공유 폴더 이름(/music 등)을 붙이면 그 폴더부터 열려요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsed != null,
                onClick = {
                    val base = initial ?: Server(name = "", url = "", username = "", password = "")
                    onSave(
                        base.copy(
                            name = name.trim().ifBlank { parsed?.host ?: "NAS" },
                            url = url.trim(),
                            username = user.trim(),
                            password = pass,
                            allowInsecure = insecure,
                            gentle = gentle,
                        )
                    )
                },
            ) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
