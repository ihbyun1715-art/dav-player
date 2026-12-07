package app.davplayer

import android.app.Application
import app.davplayer.data.ServerRepository
import app.davplayer.media.AudioEffects
import app.davplayer.media.ResumeStore
import app.davplayer.net.Http
import app.davplayer.webdav.ListingCache
import app.davplayer.webdav.WebDavClient

class App : Application() {
    lateinit var servers: ServerRepository
        private set
    lateinit var http: Http
        private set
    lateinit var dav: WebDavClient
        private set
    lateinit var resume: ResumeStore
        private set
    lateinit var listings: ListingCache
        private set
    lateinit var effects: AudioEffects
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        servers = ServerRepository(this)
        http = Http(servers)
        dav = WebDavClient(http)
        resume = ResumeStore(this)
        listings = ListingCache(this)
        effects = AudioEffects(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
