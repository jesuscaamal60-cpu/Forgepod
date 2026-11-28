package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.ArtworkResolution
import com.example.model.IPodModel
import com.example.model.IPodPreferences
import com.example.model.OutputAudioFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    preferences: IPodPreferences,
    onSelectModel: (IPodModel) -> Unit,
    onSelectFormat: (OutputAudioFormat) -> Unit,
    onSelectSampleRate: (Int) -> Unit,
    onSelectArtworkRes: (ArtworkResolution) -> Unit,
    onToggleOrganizeFolders: (Boolean) -> Unit,
    onToggleHideConverted: (Boolean) -> Unit,
    onToggleFastConversion: (Boolean) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            ),
            title = {
                Column {
                    Text("Perfil iPod y Calidad", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "Estándares de exportación y compatibilidad",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. iPod Device Profile
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Headphones, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Modelo de iPod objetivo", style = MaterialTheme.typography.titleMedium)
                        }
                        IPodModel.entries.forEach { model ->
                            val selected = preferences.iPodModel == model
                            Surface(
                                onClick = { onSelectModel(model) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ipod_model_${model.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = selected, onClick = { onSelectModel(model) })
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(model.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Text(model.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Default Output Format & Sample Rate
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Formato predeterminado de exportación", style = MaterialTheme.typography.titleMedium)
                        OutputAudioFormat.entries.forEach { fmt ->
                            val selected = preferences.defaultOutputFormat == fmt
                            Surface(
                                onClick = { onSelectFormat(fmt) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("default_format_${fmt.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = selected, onClick = { onSelectFormat(fmt) })
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(fmt.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Text(fmt.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }

                        Text("Frecuencia de muestreo", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilterChip(
                                selected = preferences.targetSampleRateHz == 44_100,
                                onClick = { onSelectSampleRate(44_100) },
                                label = { Text("44.1 kHz (CD)") },
                                modifier = Modifier.testTag("pref_rate_44100")
                            )
                            FilterChip(
                                selected = preferences.targetSampleRateHz == 48_000,
                                onClick = { onSelectSampleRate(48_000) },
                                label = { Text("48 kHz (Máximo iPod)") },
                                modifier = Modifier.testTag("pref_rate_48000")
                            )
                        }
                    }
                }

                // 3. Cover Art Resolution & Appearance
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Resolución de carátula (JPEG Baseline)", style = MaterialTheme.typography.titleMedium)
                        ArtworkResolution.entries.forEach { res ->
                            val selected = preferences.artworkResolution == res
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { onSelectArtworkRes(res) },
                                    modifier = Modifier.testTag("art_res_${res.pixels}")
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(res.label, style = MaterialTheme.typography.bodyMedium)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.CreateNewFolder, contentDescription = null)
                                Column {
                                    Text(
                                        text = "Carpetas Artista / Álbum",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "Guarda en Music/PodForge/Artista/Álbum/",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = preferences.organizeByArtistAlbum,
                                onCheckedChange = onToggleOrganizeFolders,
                                modifier = Modifier.testTag("organize_folders_switch")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.VisibilityOff, contentDescription = null)
                                Column {
                                    Text(
                                        text = "Ocultar archivos convertidos",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "Oculta las pistas originales ya convertidas y deja solo las versiones compatibles con iPod",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = preferences.hideConvertedFiles,
                                onCheckedChange = onToggleHideConverted,
                                modifier = Modifier.testTag("hide_converted_switch")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.Speed, contentDescription = null)
                                Column {
                                    Text(
                                        text = "Conversión rápida en paralelo",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "Convierte varias canciones a la vez en memoria y omite recodificar M4A ya compatibles",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = preferences.fastConversionMode,
                                onCheckedChange = onToggleFastConversion,
                                modifier = Modifier.testTag("fast_conversion_switch")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.DarkMode, contentDescription = null)
                                Text("Tema Hi-Fi Oscuro", style = MaterialTheme.typography.titleSmall)
                            }
                            Switch(
                                checked = preferences.darkTheme,
                                onCheckedChange = onToggleDarkTheme,
                                modifier = Modifier.testTag("dark_theme_switch")
                            )
                        }
                    }
                }

                // 4. Technical Compatibility Note
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("¿Cómo optimiza PodForge tu música?", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "• MP3 y AIFF usan etiquetas ID3v2.3 en UTF-16LE (las más estables en iPod Classic/Nano, evitando errores de acentos o carátulas invisibles de ID3v2.4).\n• M4A escribe átomos nativos iTunes/MP4 (©nam, ©ART, ©alb, aART, trkn, covr).\n• Las carátulas se recortan en 1:1 y se guardan en JPEG Baseline no progresivo para evitar bloqueos en iPod antiguos.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
