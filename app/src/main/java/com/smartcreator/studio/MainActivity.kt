package com.smartcreator.studio

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.smartcreator.studio.branding.BrandingConfig
import com.smartcreator.studio.branding.FaceCamConfig
import com.smartcreator.studio.branding.StudioPreferences
import com.smartcreator.studio.data.ProjectRepository
import com.smartcreator.studio.data.StudioDatabase
import com.smartcreator.studio.data.StudioProjectEntity
import com.smartcreator.studio.data.StudioSettingsStore
import com.smartcreator.studio.drawing.DrawingCanvasEngine
import com.smartcreator.studio.export.GalleryExportManager
import com.smartcreator.studio.presentation.ImageQueueManager
import com.smartcreator.studio.presentation.SlideItem
import com.smartcreator.studio.recording.RecordingEngine
import com.smartcreator.studio.recording.RecordingPhase
import com.smartcreator.studio.recording.ScreenCaptureService
import com.smartcreator.studio.ui.dashboard.DashboardScreen
import com.smartcreator.studio.ui.settings.SettingsScreen
import com.smartcreator.studio.ui.studio.StudioRecordingScreen
import com.smartcreator.studio.ui.theme.StudioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val db = StudioDatabase.getInstance(this)
        val repository = ProjectRepository(this, db.projectDao())
        val settingsStore = StudioSettingsStore(this)
        val exportManager = GalleryExportManager(this)

        setContent {
            val scope = rememberCoroutineScope()
            val projects by repository.observeProjects().collectAsState(initial = emptyList())
            val preferences by settingsStore.preferencesFlow.collectAsState(initial = StudioPreferences())

            val recordingEngine = remember { RecordingEngine(this, lifecycleScope) }
            val recordingState by recordingEngine.state.collectAsState()

            var currentRoute by remember { mutableStateOf("dashboard") }
            var activeProject by remember { mutableStateOf<StudioProjectEntity?>(null) }

            var branding by remember { mutableStateOf(BrandingConfig()) }
            var faceCam by remember { mutableStateOf(FaceCamConfig()) }

            val queueManager = remember { ImageQueueManager() }
            val slidesState = remember { mutableStateListOf<SlideItem>() }
            var currentSlideIndex by remember { mutableStateOf(0) }
            var currentSlideBitmap by remember { mutableStateOf<Bitmap?>(null) }
            var slideLoadToken by remember { mutableStateOf(0) }

            val drawingEngine = remember { DrawingCanvasEngine() }

            LaunchedEffect(currentSlideIndex, slidesState.size, slideLoadToken) {
                val activeSlide = queueManager.currentSlide()
                if (activeSlide == null) {
                    currentSlideBitmap = null
                    return@LaunchedEffect
                }
                // Show cached bitmap immediately for zero-lag sliding
                queueManager.getCachedBitmap(activeSlide)?.let { cached ->
                    currentSlideBitmap = cached
                }
                val decoded = withContext(Dispatchers.IO) {
                    queueManager.decodeBitmap(
                        path = activeSlide.filePath,
                        rotationDegrees = activeSlide.rotationDegrees
                    )
                }
                if (decoded != null) {
                    currentSlideBitmap = decoded
                }
            }

            fun syncSlidesFromQueue() {
                slidesState.clear()
                slidesState.addAll(queueManager.slides)
                currentSlideIndex = queueManager.currentIndex
                slideLoadToken++
            }

            fun persistCurrentProject() {
                val proj = activeProject ?: return
                scope.launch(Dispatchers.IO) {
                    val updated = proj.copy(
                        channelName = branding.channelName,
                        tagline = branding.tagline,
                        footerText = branding.footerText,
                        slideUrisJson = repository.encodePaths(queueManager.slides.map { it.filePath }),
                        lastSlideIndex = queueManager.currentIndex,
                        lastRecordingPath = recordingState.outputFilePath ?: proj.lastRecordingPath
                    )
                    repository.saveProject(updated)
                    withContext(Dispatchers.Main) {
                        activeProject = updated
                    }
                }
            }

            val mediaPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments()
            ) { uris ->
                if (uris.isNotEmpty()) {
                    scope.launch {
                        val added = withContext(Dispatchers.IO) {
                            uris.mapNotNull { uri ->
                                repository.copyMediaToLocalCache(uri)?.let { path ->
                                    SlideItem(id = UUID.randomUUID().toString(), filePath = path)
                                }
                            }
                        }
                        queueManager.addSlides(added)
                        syncSlidesFromQueue()
                        persistCurrentProject()
                    }
                }
            }

            var pendingOutputFile by remember { mutableStateOf<File?>(null) }

            val projectionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { result ->
                val outFile = pendingOutputFile
                if (result.resultCode == Activity.RESULT_OK && result.data != null && outFile != null) {
                    val (w, h) = preferences.resolveDimensions()
                    val hasMicPerm = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                        action = ScreenCaptureService.ACTION_START
                        putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                        putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
                        putExtra(ScreenCaptureService.EXTRA_WIDTH, w)
                        putExtra(ScreenCaptureService.EXTRA_HEIGHT, h)
                        putExtra(ScreenCaptureService.EXTRA_FPS, preferences.fps)
                        putExtra(ScreenCaptureService.EXTRA_BITRATE, preferences.videoBitrateMbps)
                        putExtra(ScreenCaptureService.EXTRA_HEVC, preferences.useHevcIfAvailable)
                        putExtra(ScreenCaptureService.EXTRA_RECORD_MIC, preferences.micEnabled && hasMicPerm)
                        putExtra(ScreenCaptureService.EXTRA_OUTPUT_PATH, outFile.absolutePath)
                    }
                    ContextCompat.startForegroundService(this, serviceIntent)
                } else {
                    recordingEngine.stopRecording {}
                    Toast.makeText(this, "Screen recording permission cancelled", Toast.LENGTH_SHORT).show()
                }
            }

            val runtimePermissionsLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                val cameraGranted = grants[Manifest.permission.CAMERA] == true ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                if (!cameraGranted) {
                    Toast.makeText(this, "Camera permission needed for Face Cam", Toast.LENGTH_SHORT).show()
                }
                val pm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(pm.createScreenCaptureIntent())
            }

            fun requestPermissionsAndLaunchProjection(outFile: File) {
                pendingOutputFile = outFile
                val needed = buildList {
                    if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                        add(Manifest.permission.CAMERA)
                    }
                    if (preferences.micEnabled && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                        add(Manifest.permission.RECORD_AUDIO)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                if (needed.isEmpty()) {
                    val pm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    projectionLauncher.launch(pm.createScreenCaptureIntent())
                } else {
                    runtimePermissionsLauncher.launch(needed.toTypedArray())
                }
            }

            StudioTheme(darkTheme = preferences.darkTheme) {
                when (currentRoute) {
                    "dashboard" -> {
                        DashboardScreen(
                            projects = projects,
                            onCreateProject = { title, channel, tagline ->
                                scope.launch {
                                    val entity = StudioProjectEntity(
                                        id = UUID.randomUUID().toString(),
                                        title = title,
                                        channelName = channel,
                                        tagline = tagline,
                                        footerText = "LIKE · SUBSCRIBE · SHARE",
                                        slideUrisJson = "[]"
                                    )
                                    repository.saveProject(entity)
                                    activeProject = entity
                                    branding = BrandingConfig(channelName = channel, tagline = tagline)
                                    while (queueManager.slides.isNotEmpty()) queueManager.removeSlideAt(0)
                                    syncSlidesFromQueue()
                                    drawingEngine.clearAll()
                                    currentRoute = "studio"
                                }
                            },
                            onOpenProject = { project ->
                                activeProject = project
                                branding = BrandingConfig(
                                    channelName = project.channelName,
                                    tagline = project.tagline,
                                    footerText = project.footerText
                                )
                                val paths = repository.decodePaths(project.slideUrisJson)
                                val restored = paths.map { SlideItem(UUID.randomUUID().toString(), it) }
                                while (queueManager.slides.isNotEmpty()) queueManager.removeSlideAt(0)
                                queueManager.addSlides(restored)
                                queueManager.selectSlide(project.lastSlideIndex)
                                syncSlidesFromQueue()
                                currentRoute = "studio"
                            },
                            onDeleteProject = { project ->
                                scope.launch { repository.deleteProject(project) }
                            },
                            onOpenSettings = { currentRoute = "settings" }
                        )
                    }

                    "settings" -> {
                        SettingsScreen(
                            preferences = preferences,
                            onUpdatePreferences = { updater ->
                                scope.launch { settingsStore.updatePreferences(updater) }
                            },
                            onBack = { currentRoute = if (activeProject != null) "studio" else "dashboard" }
                        )
                    }

                    else -> {
                        StudioRecordingScreen(
                            projectTitle = activeProject?.title ?: "Smart Creator Studio",
                            branding = branding,
                            onUpdateBranding = {
                                branding = it
                                persistCurrentProject()
                            },
                            faceCam = faceCam,
                            onUpdateFaceCam = { faceCam = it },
                            preferences = preferences,
                            slides = slidesState,
                            currentSlideIndex = currentSlideIndex,
                            currentSlideBitmap = currentSlideBitmap,
                            drawingEngine = drawingEngine,
                            recordingState = recordingState,
                            onPickSlides = {
                                mediaPickerLauncher.launch(arrayOf("image/*", "application/pdf"))
                            },
                            onPrevSlide = {
                                queueManager.previousSlide()
                                syncSlidesFromQueue()
                            },
                            onNextSlide = {
                                queueManager.nextSlide()
                                syncSlidesFromQueue()
                            },
                            onStartOrResume = {
                                if (recordingState.phase == RecordingPhase.PAUSED) {
                                    recordingEngine.togglePauseResume()
                                    val resumeIntent = Intent(this, ScreenCaptureService::class.java).apply {
                                        action = ScreenCaptureService.ACTION_RESUME
                                    }
                                    startService(resumeIntent)
                                } else {
                                    recordingEngine.startRecordingWithCountdown(preferences.countdownSeconds) { outFile ->
                                        requestPermissionsAndLaunchProjection(outFile)
                                    }
                                }
                            },
                            onPause = {
                                recordingEngine.togglePauseResume()
                                val pauseIntent = Intent(this, ScreenCaptureService::class.java).apply {
                                    action = ScreenCaptureService.ACTION_PAUSE
                                }
                                startService(pauseIntent)
                            },
                            onConfirmStop = {
                                recordingEngine.stopRecording { path ->
                                    val stopIntent = Intent(this, ScreenCaptureService::class.java).apply {
                                        action = ScreenCaptureService.ACTION_STOP
                                    }
                                    startService(stopIntent)
                                    if (path != null) {
                                        scope.launch {
                                            val file = File(path)
                                            // Wait briefly for MediaMuxer to finish writing MP4
                                            var attempts = 0
                                            while (attempts < 12 && (!file.exists() || file.length() <= 0L)) {
                                                delay(250L)
                                                attempts++
                                            }
                                            val exportedUri = withContext(Dispatchers.IO) {
                                                exportManager.exportVideoToGallery(file)
                                            }
                                            if (exportedUri != null) {
                                                Toast.makeText(
                                                    this@MainActivity,
                                                    "MP4 Saved to Gallery (Movies/SmartCreatorStudio)",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            } else {
                                                Toast.makeText(
                                                    this@MainActivity,
                                                    "Recording stopped; check app storage or grant screen permission.",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                    }
                                    persistCurrentProject()
                                }
                            },
                            onSaveProject = {
                                persistCurrentProject()
                                Toast.makeText(this, "Project saved", Toast.LENGTH_SHORT).show()
                            },
                            onBackToDashboard = { currentRoute = "dashboard" }
                        )
                    }
                }
            }
        }
    }
}
