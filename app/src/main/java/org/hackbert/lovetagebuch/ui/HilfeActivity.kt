package org.hackbert.lovetagebuch.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import org.hackbert.lovetagebuch.R

class HilfeActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hilfe)
        setUpToolbar(findViewById(R.id.toolbar), getString(R.string.help_toolbar))

        findViewById<View>(R.id.btnNummerGegenKummer).setOnClickListener { openLink(Intent.ACTION_DIAL, "tel:116111") }
        findViewById<View>(R.id.btnTelefonSeelsorge).setOnClickListener { openLink(Intent.ACTION_DIAL, "tel:08001110111") }
        findViewById<View>(R.id.btnBugReport).setOnClickListener {
            openLink(Intent.ACTION_VIEW, "https://hackbert.org/kontakt")
        }
    }
}
