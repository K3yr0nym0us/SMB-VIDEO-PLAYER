package com.keyro.tvsamba.ui

import android.os.Bundle
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.keyro.tvsamba.data.SessionStore
import com.keyro.tvsamba.databinding.ActivityMainBinding
import com.keyro.tvsamba.smb.SmbConnection

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (savedInstanceState == null) {
            val config = SessionStore(this).load()
            when {
                config == null -> showLogin()
                config.share.isBlank() -> showSharePicker()
                else -> showBrowser()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        SmbConnection.getInstance().acquireKeepAlive()
    }

    override fun onStop() {
        SmbConnection.getInstance().releaseKeepAlive()
        super.onStop()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent?,
    ): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK &&
            System.currentTimeMillis() - PlayerActivity.lastPlayerFinishedAt > 500L
        ) {
            val current = supportFragmentManager.findFragmentById(binding.container.id)
            if (current is BrowserFragment && current.handleBack()) return true
        }
        return super.onKeyDown(keyCode, event)
    }

    fun showLogin() {
        showFragment(LoginFragment())
    }

    fun showSharePicker() {
        showFragment(SharePickerFragment())
    }

    fun showBrowser() {
        showFragment(BrowserFragment())
    }

    private fun showFragment(fragment: Fragment) {
        supportFragmentManager.popBackStack(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
        supportFragmentManager.beginTransaction()
            .replace(binding.container.id, fragment)
            .commitAllowingStateLoss()
    }
}
