package com.harrix.gallery

import com.github.ajalt.reprint.core.Reprint
import com.squareup.picasso.Downloader
import com.squareup.picasso.Picasso
import okhttp3.Request
import okhttp3.Response
import org.fossify.commons.FossifyApp
import com.harrix.gallery.extensions.config
import com.harrix.gallery.helpers.applyDefaultSettings

class App : FossifyApp() {

    override val isAppLockFeatureAvailable = true

    override fun onCreate() {
        applyDefaultSettings(this)
        // Harrix Gallery is distributed independently; never run the upstream sideload
        // detector or show its "corrupt app / download original" prompt.
        config.appSideloadingStatus = 2
        super.onCreate()
        Reprint.initialize(this)
        Picasso.setSingletonInstance(Picasso.Builder(this).downloader(object : Downloader {
            override fun load(request: Request) = Response.Builder().build()

            override fun shutdown() {}
        }).build())
    }
}
