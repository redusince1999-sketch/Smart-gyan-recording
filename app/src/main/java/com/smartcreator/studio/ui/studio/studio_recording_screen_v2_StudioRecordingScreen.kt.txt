package com.smartcreator.studio.ui.studio

import android.graphics.Bitmap
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.smartcreator.studio.branding.BrandingConfig
import com.smartcreator.studio.branding.CameraShape
import com.smartcreator.studio.branding.DrawingTool
import com.smartcreator.studio.branding.FaceCamConfig
import com.smartcreator.studio.branding.StudioPreferences
import com.smartcreator.studio.drawing.DrawingCanvasEngine
import com.smartcreator.studio.drawing.DrawingStroke
import com.smartcreator.studio.drawing.StrokePoint
import com.smartcreator.studio.presentation.SlideItem
import com.smartcreator.studio.recording.CameraPreviewManager
import com.smartcreator.studio.recording.RecordingPhase
import com.smartcreator.studio.recording.RecordingSessionState
import kotlin.math.roundToInt

@Composable
fun StudioRecordingScreen(
    projectTitle: String,
    branding: BrandingConfig,
    onUpdateBranding: (BrandingConfig) -> Unit,
    faceCam: FaceCamConfig,
    onUpdateFaceCam: (FaceCamConfig) -> Unit,
    preferences: StudioPreferences,
    slides: List<SlideItem>,
    currentSlideIndex: Int,
    currentSlideBitmap: Bitmap?,
    drawingEngine: DrawingCanvasEngine,
    recordingState: RecordingSessionState,
    onPickSlides: () -> Unit,
    onPrevSlide: () -> Unit,
    onNextSlide: () -> Unit,
    onStartOrResume: () -> Unit,
    onPause: () -> Unit,
    onConfirmStop: () -> Unit,
    onSaveProject: () -> Unit,
    onBackToDashboard: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraManager = remember { CameraPreviewManager(context) }

    var activeTool: DrawingTool by remember { mutableStateOf(DrawingTool.PEN) }
    var strokeTick: Int by remember { mutableStateOf(0) }
    var slideZoom: Float by remember { mutableFloatStateOf(1f) }
    var slidePan: Offset by remember { mutableStateOf(Offset.Zero) }
    var showBrandingDialog: Boolean by remember { mutableStateOf(false) }
    var showStopConfirmDialog: Boolean by remember { mutableStateOf(false) }

    val livePoints = remember { mutableStateListOf<StrokePoint>() }

    DisposableEffect(faceCam.useFrontCamera, faceCam.zoomRatio, faceCam.visible) {
        onDispose {
            if (!faceCam.visible) cameraManager.unbind()
        }
    }

    val (outW: Int, outH: Int) = preferences.resolveDimensions()
    val aspectRatioFloat: Float = outW.toFloat() / outH.toFloat().coerceAtLeast(1f)

    val currentPhase: RecordingPhase = recordingState.phase
    val currentElapsedMillis: Long = recordingState.elapsedMillis
    val currentCountdownValue: Int = recordingState.countdownValue

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0C10))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBackToDashboard) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }
                Text(
                    text = projectTitle,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(150.dp)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = onSaveProject) {
                    Icon(Icons.Default.Save, contentDescription = "Save Project", tint = Color(0xFF94A3B8))
                }
                val isRec: Boolean = currentPhase == RecordingPhase.RECORDING
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isRec) Color(0xFF3A1216) else Color(0xFF1A202C))
                        .border(
                            1.dp,
                            if (isRec) Color(0xFFEF4444) else Color(0xFF2B3344),
                            RoundedCornerShape(999.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isRec) Color(0xFFEF4444) else Color(0xFF64748B))
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isRec) "REC" else currentPhase.name,
                        color = if (isRec) Color(0xFFFCA5A5) else Color(0xFFCBD5E1),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(aspectRatioFloat.coerceIn(0.45f, 1.8f))
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF0E121A))
                    .border(1.dp, Color(0xFF232A38), RoundedCornerShape(20.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (branding.showHeader) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(preferences.headerBgColor())
                            .border(1.dp, Color(0xFF232A38), RoundedCornerShape(14.dp))
                            .clickable { showBrandingDialog = true }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF1D2433)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Channel Logo",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = branding.channelName,
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = branding.tagline,
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFF3A1216))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "REC",
                                color = Color(0xFFF87171),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFEF4444))
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(0.72f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFFF8FAFC))
                            .pointerInput(slideZoom) {
                                detectTransformGestures { _, pan: Offset, zoom: Float, _ ->
                                    slideZoom = (slideZoom * zoom).coerceIn(1f, 4f)
                                    slidePan = if (slideZoom > 1f) slidePan + pan else Offset.Zero
                                }
                            }
                    ) {
                        if (currentSlideBitmap != null) {
                            Image(
                                bitmap = currentSlideBitmap.asImageBitmap(),
                                contentDescription = "Slide",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .offset {
                                        IntOffset(slidePan.x.roundToInt(), slidePan.y.roundToInt())
                                    }
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AddPhotoAlternate,
                                    contentDescription = null,
                                    tint = Color(0xFF64748B),
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "MAIN SLIDE / SCREEN",
                                    color = Color(0xFF0F172A),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "PDF · Image · Screen · Drawing",
                                    color = Color(0xFF475569),
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(activeTool) {
                                    detectDragGestures(
                                        onDragStart = { offset: Offset ->
                                            if (activeTool == DrawingTool.ERASER) {
                                                drawingEngine.eraseNear(offset)
                                                strokeTick++
                                            } else {
                                                livePoints.clear()
                                                livePoints.add(StrokePoint(offset.x, offset.y))
                                                strokeTick++
                                            }
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            val pos: Offset = change.position
                                            if (activeTool == DrawingTool.ERASER) {
                                                drawingEngine.eraseNear(pos)
                                                strokeTick++
                                            } else {
                                                livePoints.add(StrokePoint(pos.x, pos.y))
                                                strokeTick++
                                            }
                                        },
                                        onDragEnd = {
                                            if (activeTool != DrawingTool.ERASER && livePoints.isNotEmpty()) {
                                                drawingEngine.addStroke(
                                                    DrawingStroke(
                                                        id = "st_${System.nanoTime()}",
                                                        tool = activeTool,
                                                        colorHex = if (activeTool == DrawingTool.HIGHLIGHTER) 0xFFFACC15 else 0xFFEF4444,
                                                        strokeWidth = if (activeTool == DrawingTool.HIGHLIGHTER) 18f else 6f,
                                                        alpha = if (activeTool == DrawingTool.HIGHLIGHTER) 0.35f else 1f,
                                                        points = livePoints.toList()
                                                    )
                                                )
                                                livePoints.clear()
                                                strokeTick++
                                            }
                                        }
                                    )
                                }
                        ) {
                            @Suppress("UNUSED_EXPRESSION")
                            strokeTick
                            drawingEngine.strokes.forEach { st: DrawingStroke ->
                                if (st.points.size >= 2) {
                                    val p = Path().apply {
                                        moveTo(st.points.first().x, st.points.first().y)
                                        for (i in 1 until st.points.size) {
                                            lineTo(st.points[i].x, st.points[i].y)
                                        }
                                    }
                                    drawPath(
                                        path = p,
                                        color = drawingEngine.effectiveColor(st),
                                        style = Stroke(
                                            width = st.strokeWidth,
                                            cap = StrokeCap.Round,
                                            join = StrokeJoin.Round
                                        )
                                    )
                                }
                            }
                            if (livePoints.size >= 2) {
                                val p = Path().apply {
                                    moveTo(livePoints.first().x, livePoints.first().y)
                                    for (i in 1 until livePoints.size) {
                                        lineTo(livePoints[i].x, livePoints[i].y)
                                    }
                                }
                                drawPath(
                                    path = p,
                                    color = if (activeTool == DrawingTool.HIGHLIGHTER) Color(0x66FACC15) else Color(0xFFEF4444),
                                    style = Stroke(
                                        width = if (activeTool == DrawingTool.HIGHLIGHTER) 18f else 6f,
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (activeTool == DrawingTool.PEN) Color(0xFF1E293B) else Color(0xCC0F172A))
                                    .clickable { activeTool = DrawingTool.PEN }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Brush, contentDescription = "Pen", tint = Color.White, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Pen", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }

                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (activeTool == DrawingTool.ERASER) Color(0xFF1E293B) else Color(0xCC0F172A))
                                    .clickable { activeTool = DrawingTool.ERASER }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Eraser", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(0.28f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(0.42f)
                                .fillMaxWidth()
                                .clip(
                                    when (faceCam.shape) {
                                        CameraShape.CIRCLE -> CircleShape
                                        CameraShape.RECTANGLE -> RoundedCornerShape(4.dp)
                                        CameraShape.ROUNDED -> RoundedCornerShape(16.dp)
                                    }
                                )
                                .background(Color(0xFF161B26))
                                .border(
                                    width = faceCam.borderWidthDp.dp,
                                    color = Color(faceCam.borderColorHex),
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .pointerInput(faceCam.locked) {
                                    if (!faceCam.locked) {
                                        detectDragGestures { change, dragAmount: Offset ->
                                            change.consume()
                                            onUpdateFaceCam(
                                                faceCam.copy(
                                                    offsetRatioX = (faceCam.offsetRatioX + dragAmount.x / 300f).coerceIn(-0.6f, 0.4f),
                                                    offsetRatioY = (faceCam.offsetRatioY + dragAmount.y / 300f).coerceIn(-0.5f, 0.8f)
                                                )
                                            )
                                        }
                                    }
                                }
                        ) {
                            if (faceCam.visible) {
                                AndroidView(
                                    factory = { ctx ->
                                        PreviewView(ctx).apply {
                                            scaleType = PreviewView.ScaleType.FILL_CENTER
                                            cameraManager.bindPreview(
                                                lifecycleOwner = lifecycleOwner,
                                                previewView = this,
                                                useFrontCamera = faceCam.useFrontCamera,
                                                zoomRatio = faceCam.zoomRatio
                                            )
                                        }
                                    },
                                    update = { pv: PreviewView ->
                                        cameraManager.bindPreview(
                                            lifecycleOwner = lifecycleOwner,
                                            previewView = pv,
                                            useFrontCamera = faceCam.useFrontCamera,
                                            zoomRatio = faceCam.zoomRatio
                                        )
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .background(Color(0x88000000), RoundedCornerShape(10.dp))
                                    .padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Default.Person, contentDescription = "Face Cam", tint = Color.White, modifier = Modifier.size(22.dp))
                                Text("FACE CAM", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }

                            IconButton(
                                onClick = { onUpdateFaceCam(faceCam.copy(useFrontCamera = !faceCam.useFrontCamera)) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(28.dp)
                            ) {
                                Icon(Icons.Default.Cameraswitch, contentDescription = "Flip Camera", tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(0.58f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF161B26))
                                .border(1.dp, Color(0xFF262E3D), RoundedCornerShape(16.dp))
                                .clickable { onPickSlides() }
                                .padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Image Queue", tint = Color(0xFFCBD5E1), modifier = Modifier.size(22.dp))
                            Text(
                                text = "IMAGE QUEUE",
                                color = Color(0xFFCBD5E1),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (slides.isEmpty()) "0" else "${currentSlideIndex + 1}/${slides.size}",
                                color = Color(0xFF60A5FA),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(
                                    onClick = onPrevSlide,
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Default.ChevronLeft, contentDescription = "Previous Slide", tint = Color.White)
                                }
                                IconButton(
                                    onClick = onNextSlide,
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Default.ChevronRight, contentDescription = "Next Slide", tint = Color.White)
                                }
                            }
                        }
                    }
                }

                if (branding.showFooter) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(preferences.footerBgColor())
                            .border(1.dp, Color(0xFF232A38), RoundedCornerShape(14.dp))
                            .clickable { showBrandingDialog = true }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = branding.footerText,
                            color = preferences.footerColor(),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = preferences.footerFontSizeSp.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = branding.footerSubtext,
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$outW × $outH",
                        color = Color(0xFF22C55E),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = preferences.aspectPreset.label,
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (currentPhase == RecordingPhase.COUNTDOWN) {
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(CircleShape)
                        .background(Color(0xCC000000)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = currentCountdownValue.toString(),
                        color = Color.White,
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF141821))
                .border(1.dp, Color(0xFF232A38), RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalIconButton(
                    onClick = {
                        drawingEngine.undo()
                        strokeTick++
                    },
                    enabled = drawingEngine.canUndo
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                }
                FilledTonalIconButton(
                    onClick = {
                        drawingEngine.redo()
                        strokeTick++
                    },
                    enabled = drawingEngine.canRedo
                ) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (currentPhase == RecordingPhase.IDLE || currentPhase == RecordingPhase.PAUSED) {
                    Button(
                        onClick = onStartOrResume,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = if (currentPhase == RecordingPhase.IDLE) Icons.Default.FiberManualRecord else Icons.Default.PlayArrow,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (currentPhase == RecordingPhase.IDLE) "Start" else "Resume", fontWeight = FontWeight.Bold)
                    }
                } else if (currentPhase == RecordingPhase.RECORDING) {
                    Button(
                        onClick = onPause,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEAB308)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Pause, contentDescription = null, tint = Color.Black)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Pause", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }

                if (currentPhase != RecordingPhase.IDLE) {
                    Button(
                        onClick = { showStopConfirmDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Stop", fontWeight = FontWeight.Bold)
                    }
                }
            }

            Text(
                text = "${currentElapsedMillis / 1000}s",
                color = Color(0xFF94A3B8),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    if (showBrandingDialog) {
        val initialChannel: String = branding.channelName
        val initialTagline: String = branding.tagline
        val initialFooter: String = branding.footerText

        var channelInput: String by remember(initialChannel) { mutableStateOf(initialChannel) }
        var taglineInput: String by remember(initialTagline) { mutableStateOf(initialTagline) }
        var footerInput: String by remember(initialFooter) { mutableStateOf(initialFooter) }

        AlertDialog(
            onDismissRequest = { showBrandingDialog = false },
            title = { Text("Channel Header & Footer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = channelInput,
                        onValueChange = { newVal: String -> channelInput = newVal },
                        label = { Text("Channel Name") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = taglineInput,
                        onValueChange = { newVal: String -> taglineInput = newVal },
                        label = { Text("Tagline") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = footerInput,
                        onValueChange = { newVal: String -> footerInput = newVal },
                        label = { Text("Footer Text") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val nextBranding = BrandingConfig(
                        channelName = channelInput.ifBlank { "YOUR CHANNEL NAME" },
                        tagline = taglineInput,
                        logoUri = branding.logoUri,
                        headerBgColorHex = branding.headerBgColorHex,
                        headerAlpha = branding.headerAlpha,
                        showHeader = branding.showHeader,
                        footerText = footerInput.ifBlank { "LIKE · SUBSCRIBE · SHARE" },
                        footerSubtext = branding.footerSubtext,
                        footerBgColorHex = branding.footerBgColorHex,
                        footerTextColorHex = branding.footerTextColorHex,
                        footerFontSizeSp = branding.footerFontSizeSp,
                        showFooter = branding.showFooter,
                        watermarkText = branding.watermarkText
                    )
                    onUpdateBranding(nextBranding)
                    showBrandingDialog = false
                }) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBrandingDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showStopConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showStopConfirmDialog = false },
            title = { Text("Stop Recording?") },
            text = { Text("Finalize and save the current recording session?") },
            confirmButton = {
                Button(
                    onClick = {
                        showStopConfirmDialog = false
                        onConfirmStop()
                    }
                ) {
                    Text("Stop & Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirmDialog = false }) {
                    Text("Continue Recording")
                }
            }
        )
    }
}
