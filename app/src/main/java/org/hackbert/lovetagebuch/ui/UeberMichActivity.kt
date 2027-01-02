package org.hackbert.lovetagebuch.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import org.hackbert.lovetagebuch.BuildConfig
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app

class UeberMichActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ueber_mich)
        setUpToolbar(findViewById(R.id.toolbar), getString(R.string.section_ueber_mich))

        val input: EditText = findViewById(R.id.aboutMeEditText)
        if (savedInstanceState == null) input.setText(app.preferences.aboutMe)
        findViewById<View>(R.id.saveAboutMeButton).setOnClickListener {
            app.preferences.aboutMe = input.text.toString()
            toast(getString(R.string.about_saved))
        }
        findViewById<View>(R.id.websiteCard).setOnClickListener {
            openLink(Intent.ACTION_VIEW, "https://hackbert.org")
        }
        findViewById<TextView>(R.id.versionText).text = getString(R.string.about_version, BuildConfig.VERSION_NAME)
    }
}
