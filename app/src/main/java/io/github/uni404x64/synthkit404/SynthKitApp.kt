package io.github.uni404x64.synthkit404

import android.app.Activity
import android.app.Application
import android.os.Bundle
import io.github.uni404x64.synthkit404.data.AppSettings
import io.github.uni404x64.synthkit404.data.CrashLog
import io.github.uni404x64.synthkit404.data.LibraryStore
import io.github.uni404x64.synthkit404.data.UiPrefs
import io.github.uni404x64.synthkit404.data.WorkspaceStore
import io.github.uni404x64.synthkit404.engine.EngineController
import io.github.uni404x64.synthkit404.engine.GenerationQueue
import io.github.uni404x64.synthkit404.models.ModelCatalog
import io.github.uni404x64.synthkit404.models.ModelDownloader
import io.github.uni404x64.synthkit404.models.ModelStore
import io.github.uni404x64.synthkit404.player.TrackPlayer

/**
 * App-wide singletons. The engine process, the download queue and the
 * generation queue must outlive any one screen, so they live here.
 */
class SynthKitApp : Application() {
    lateinit var settings: AppSettings private set
    lateinit var models: ModelStore private set
    lateinit var downloader: ModelDownloader private set
    lateinit var engine: EngineController private set
    lateinit var queue: GenerationQueue private set
    lateinit var player: TrackPlayer private set
    lateinit var ui: UiPrefs private set
    lateinit var workspace: WorkspaceStore private set
    lateinit var library: LibraryStore private set

    /** True while any activity is started (visible). The result notification only fires when false. */
    @Volatile var inForeground = false
        private set
    private var startedActivities = 0

    override fun onCreate() {
        super.onCreate()
        instance = this
        CrashLog.install(this)
        settings = AppSettings(this)
        models = ModelStore(this, settings)
        downloader = ModelDownloader(this, models)
        engine = EngineController(this, settings, models)
        downloader.onFileReady = { engine.markModelsChanged() }
        queue = GenerationQueue(this, engine, settings)
        player = TrackPlayer(this)
        ui = UiPrefs(this)
        workspace = WorkspaceStore(this)
        library = LibraryStore { queue.libraryDir }
        settings.value.let { s ->
            workspace.migrate(ModelCatalog.isTurbo(ModelCatalog.ditInUse(s.ditModel, s.packId)))
        }
        CrashLog.context = { engine.tail(30) }
        // One APK for every phone: find out once per version whether this one has a usable Hexagon NPU.
        io.github.uni404x64.synthkit404.engine.NpuCheck.ensure(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { startedActivities++; inForeground = true }
            override fun onActivityStopped(a: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
                inForeground = startedActivities > 0
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    companion object {
        lateinit var instance: SynthKitApp private set
    }
}
