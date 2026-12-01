package com.smartcreator.studio

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import android.graphics.BitmapFactory
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val Ink = Color(0xFF111318)
private val Panel = Color(0xFF1C2029)
private val Accent = Color(0xFF7C5CFC)
private data class Stroke(val points: List<Offset>, val color: Color, val width: Float)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Ink, surface = Panel)) { StudioApp() } }
    }
}

@Composable
private fun StudioApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var channel by remember { mutableStateOf("SMART GYAN ACADEMY") }
    var footer by remember { mutableStateOf("LIKE  •  SUBSCRIBE  •  SHARE") }
    var images by remember { mutableStateOf(listOf<Uri>()) }
    var current by remember { mutableIntStateOf(0) }
    var faceCam by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var penMode by remember { mutableStateOf(false) }
    var eraseMode by remember { mutableStateOf(false) }
    var penColor by remember { mutableStateOf(Color.Red) }
    var penWidth by remember { mutableFloatStateOf(7f) }
    var faceSize by remember { mutableFloatStateOf(120f) }
    var faceX by remember { mutableFloatStateOf(0f) }
    var faceY by remember { mutableFloatStateOf(0f) }
    var showBrand by remember { mutableStateOf(true) }
    var showFooter by remember { mutableStateOf(true) }
    val strokes = remember { mutableStateListOf<Stroke>() }
    var activePoints by remember { mutableStateOf(listOf<Offset>()) }
    var status by remember { mutableStateOf("Ready to create") }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { picked ->
        if (picked.isNotEmpty()) { images = images + picked; current = images.lastIndex; status = "${images.size} slides loaded" }
    }
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) status = "Logo selected: ${uri.lastPathSegment ?: "image"} (branding preview placeholder)"
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        faceCam = granted
        status = if (granted) "Camera permission granted" else "Camera permission denied"
    }

    Surface(Modifier.fillMaxSize(), color = Ink) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(42.dp).background(Accent, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.School, null, tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(channel, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("EDUCATIONAL VIDEO STUDIO", color = Color.LightGray, fontSize = 9.sp, letterSpacing = 1.sp)
                }
                IconButton(onClick = { logoPicker.launch("image/*") }) { Icon(Icons.Default.AddPhotoAlternate, "Add logo", tint = Color.White) }
                IconButton(onClick = { showBrand = !showBrand }) { Icon(Icons.Default.Tune, "Branding", tint = Color.White) }
            }
            if (showBrand) {
                OutlinedTextField(value = channel, onValueChange = { channel = it }, label = { Text("Channel name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(3f).fillMaxHeight().background(Color(0xFFF5F5F5), RoundedCornerShape(12.dp))) {
                    if (images.isNotEmpty()) {
                        val bitmap = remember(images[current]) { runCatching {
                            context.contentResolver.openInputStream(images[current])?.use { BitmapFactory.decodeStream(it) }
                        }.getOrNull() }
                        if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                        else Text("Unable to preview image", Modifier.align(Alignment.Center), color = Color.DarkGray)
                    } else {
                        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Collections, null, tint = Color.Gray, modifier = Modifier.size(42.dp))
                            Text("PRESENTATION AREA", color = Color.DarkGray, fontWeight = FontWeight.Bold)
                            Text("Add images or PDF slides", color = Color.Gray, fontSize = 11.sp)
                            Button(onClick = { imagePicker.launch("image/*") }) { Text("Import Images") }
                        }
                    }
                    Canvas(Modifier.fillMaxSize().pointerInput(penMode, eraseMode, penColor, penWidth) {
                        detectDragGestures(
                            onDragStart = { activePoints = listOf(it) },
                            onDrag = { change, _ -> activePoints = activePoints + change.position },
                            onDragEnd = {
                                if (activePoints.isNotEmpty()) {
                                    if (eraseMode) {
                                        val p = activePoints.last()
                                        strokes.removeAll { stroke -> stroke.points.any { (it - p).getDistance() < 35f } }
                                    } else strokes.add(Stroke(activePoints, penColor, penWidth))
                                }
                                activePoints = emptyList()
                            }
                        )
                    }) {
                        (strokes.toList() + listOfNotNull(if (activePoints.isNotEmpty()) Stroke(activePoints, penColor, penWidth) else null)).forEach { s ->
                            if (s.points.size > 1) {
                                val path = Path().apply { moveTo(s.points.first().x, s.points.first().y); s.points.drop(1).forEach { lineTo(it.x, it.y) } }
                                drawPath(path, s.color, style = androidx.compose.ui.graphics.drawscope.Stroke(s.width, cap = StrokeCap.Round))
                            }
                        }
                    }
                    if (images.isNotEmpty()) {
                        Text("${current + 1}/${images.size}", Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(.65f), RoundedCornerShape(8.dp)).padding(7.dp), color = Color.White, fontSize = 11.sp)
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth().weight(1f).background(Panel, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        if (faceCam) CameraPreview(Modifier.fillMaxSize())
                        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Face, null, tint = Color.White, modifier = Modifier.size(30.dp))
                            Text("FACE CAM", color = Color.White, fontSize = 10.sp)
                            TextButton(onClick = {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) faceCam = true
                                else cameraPermission.launch(Manifest.permission.CAMERA)
                            }) { Text("Enable") }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.PhotoLibrary, null, tint = Color.White)
                            Text("SLIDES", color = Color.White, fontSize = 10.sp)
                            Text("${images.size} images", color = Color.LightGray, fontSize = 9.sp)
                            Row {
                                IconButton(onClick = { if (images.isNotEmpty()) current = (current - 1).coerceAtLeast(0) }) { Icon(Icons.Default.ChevronLeft, null, tint = Color.White) }
                                IconButton(onClick = { if (images.isNotEmpty()) current = (current + 1).coerceAtMost(images.lastIndex) }) { Icon(Icons.Default.ChevronRight, null, tint = Color.White) }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AssistChip(onClick = { imagePicker.launch("image/*") }, label = { Text("Images") }, leadingIcon = { Icon(Icons.Default.AddPhotoAlternate, null) })
                AssistChip(onClick = { penMode = !penMode; eraseMode = false }, label = { Text(if (penMode) "Pen ON" else "Pen") }, leadingIcon = { Icon(Icons.Default.Edit, null) })
                AssistChip(onClick = { eraseMode = !eraseMode; penMode = false }, label = { Text(if (eraseMode) "Eraser ON" else "Eraser") }, leadingIcon = { Icon(Icons.Default.AutoFixNormal, null) })
                AssistChip(onClick = { strokes.clear() }, label = { Text("Clear ink") }, leadingIcon = { Icon(Icons.Default.Delete, null) })
                AssistChip(onClick = { faceSize = (faceSize + 20f).coerceAtMost(220f) }, label = { Text("Face size +") }, leadingIcon = { Icon(Icons.Default.Face, null) })
                AssistChip(onClick = { showFooter = !showFooter }, label = { Text("Footer") }, leadingIcon = { Icon(Icons.Default.TextFields, null) })
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(listOf(Color.Red, Color.Blue, Color(0xFF00A86B), Color.Yellow, Color.Black, Color.Magenta)) { _, c ->
                    Box(Modifier.size(25.dp).background(c, CircleShape).border(1.dp, Color.White, CircleShape).pointerInput(c) { detectTapGestures { penColor = c } })
                }
                item { Text("Pen width", color = Color.White, modifier = Modifier.padding(5.dp)) }
                item { Slider(value = penWidth, onValueChange = { penWidth = it }, valueRange = 2f..18f, modifier = Modifier.width(110.dp)) }
            }
            if (showFooter) OutlinedTextField(value = footer, onValueChange = { footer = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Footer text") })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(status, color = Color.LightGray, fontSize = 10.sp, modifier = Modifier.weight(1f))
                Button(onClick = { recording = !recording; status = if (recording) "Recording UI state ON (capture engine not yet connected)" else "Recording stopped" }, colors = ButtonDefaults.buttonColors(containerColor = if (recording) Color.Red else Accent)) {
                    Icon(if (recording) Icons.Default.Stop else Icons.Default.FiberManualRecord, null)
                    Spacer(Modifier.width(5.dp)); Text(if (recording) "STOP" else "REC")
                }
            }
        }
    }
}

@Composable
private fun CameraPreview(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    AndroidView(modifier = modifier, factory = { ctx ->
        val view = PreviewView(ctx)
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            runCatching {
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, preview)
            }
        }, ContextCompat.getMainExecutor(ctx))
        view
    })
}
