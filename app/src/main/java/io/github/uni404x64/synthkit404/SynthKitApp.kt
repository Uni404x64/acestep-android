package io.github.uni404x64.synthkit404

import android.app.Application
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

    override fun onCreate() {
        super.onCreate()
        instance = this
        CrashLog.install(this)
        settings = AppSettings(this)
        models = ModelStore(this, settings)
        downloader = ModelDownloader(this, models)
        engine = EngineController(this, settings, models)
        queue = GenerationQueue(this, engine, settings)
        player = TrackPlayer(this)
        ui = UiPrefs(this)
        workspace = WorkspaceStore(this)
        library = LibraryStore { queue.libraryDir }
        settings.value.let { s ->
            workspace.migrate(ModelCatalog.isTurbo(ModelCatalog.ditInUse(s.ditModel, s.packId)))
        }
        CrashLog.context = { engine.tail(30) }
    }

    companion object {
        lateinit var instance: SynthKitApp private set
    }
}
