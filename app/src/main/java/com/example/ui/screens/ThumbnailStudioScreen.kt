package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.ThumbnailGalleryStore
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ThumbnailStudioScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf("") }
    var gallery by remember { mutableStateOf<List<File>>(emptyList()) }
    var feedback by remember { mutableStateOf("As capas aprovadas ficam salvas na galeria do N LIVE. Em Android 10 ou superior, também são copiadas para a galeria do celular.") }

    LaunchedEffect(context) {
        gallery = ThumbnailGalleryStore.listApproved(context)
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val saved = ThumbnailGalleryStore.saveApproved(context, uri)
                gallery = ThumbnailGalleryStore.listApproved(context)
                feedback = when {
                    saved == null -> "Não foi possível salvar a imagem. Nenhuma aprovação foi registrada."
                    saved.savedToDeviceGallery -> "Capa aprovada e salva na galeria do N LIVE e na galeria de imagens do celular."
                    else -> "Capa salva na galeria do N LIVE. Para exportar à galeria do celular, é necessária uma versão mais recente do Android."
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f)) {
                Text("Criar Miniaturas", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Estúdio de capas com inteligência artificial", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Descreva a capa que deseja criar") },
            placeholder = { Text("Ex.: capa de live de jogo, com visual épico...") },
            minLines = 3,
            maxLines = 5
        )

        Button(
            onClick = { },
            enabled = false,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null)
            Text("Gerar capa com IA", modifier = Modifier.padding(start = 8.dp))
        }
        Text(
            "A geração por IA ainda precisa receber um mecanismo gratuito e sustentável. O botão ficará disponível quando essa integração estiver pronta; não vamos simular uma geração.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedButton(
            onClick = { imagePicker.launch("image/*") },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.Image, contentDescription = null)
            Text("Importar imagem para a galeria", modifier = Modifier.padding(start = 8.dp))
        }

        Text(feedback, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Minha galeria de capas", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("${gallery.size} imagem(ns)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (gallery.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Sua galeria ainda está vazia", fontWeight = FontWeight.SemiBold)
                    Text("As imagens aprovadas serão guardadas aqui.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 145.dp),
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(gallery, key = { it.name }) { file ->
                    Card(shape = RoundedCornerShape(12.dp)) {
                        Column {
                            AsyncImage(
                                model = file,
                                contentDescription = "Capa salva",
                                modifier = Modifier.fillMaxWidth().height(112.dp),
                                contentScale = ContentScale.Crop
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Salva", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                                androidx.compose.material3.IconButton(
                                    onClick = {
                                        scope.launch {
                                            val removed = ThumbnailGalleryStore.delete(context, file.name)
                                            gallery = ThumbnailGalleryStore.listApproved(context)
                                            feedback = if (removed) {
                                                "Imagem removida das galerias."
                                            } else {
                                                "Não foi possível remover todas as cópias da imagem."
                                            }
                                        }
                                    }
                                ) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Excluir capa")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
