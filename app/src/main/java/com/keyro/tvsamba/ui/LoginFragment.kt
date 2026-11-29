package com.keyro.tvsamba.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.keyro.tvsamba.R
import com.keyro.tvsamba.data.ConnectionConfig
import com.keyro.tvsamba.data.SessionStore
import com.keyro.tvsamba.databinding.FragmentLoginBinding
import com.keyro.tvsamba.smb.SmbConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LoginFragment : Fragment() {
    private var _binding: FragmentLoginBinding? = null
    private val binding get() = requireNotNull(_binding)
    private lateinit var sessionStore: SessionStore

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentLoginBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        sessionStore = SessionStore(requireContext())

        sessionStore.load()?.let { config ->
            binding.hostInput.setText(config.host)
        }

        binding.connectButton.setOnClickListener { connect() }
        binding.passwordInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                connect()
                true
            } else {
                false
            }
        }
    }

    private fun connect() {
        val host = binding.hostInput.text?.toString()?.trim().orEmpty()
        val password = binding.passwordInput.text?.toString().orEmpty()

        if (host.isBlank()) {
            binding.errorText.setText(R.string.login_error)
            binding.errorText.visibility = View.VISIBLE
            return
        }

        val config =
            ConnectionConfig(
                host = host,
                port = 445,
                share = "",
                username = "",
                password = password,
            )
        setBusy(true)

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val shares =
                    withContext(Dispatchers.IO) {
                        val connection = SmbConnection.getInstance()
                        connection.connect(config)
                        connection.listShares()
                    }

                sessionStore.save(config)
                when {
                    shares.isEmpty() -> {
                        showError(getString(R.string.no_shares_found))
                    }
                    shares.size == 1 -> {
                        val selected =
                            withContext(Dispatchers.IO) {
                                SmbConnection.getInstance().selectShare(shares.first())
                            }
                        sessionStore.save(selected)
                        (activity as? MainActivity)?.showBrowser()
                    }
                    else -> {
                        (activity as? MainActivity)?.showSharePicker()
                    }
                }
            } catch (error: Throwable) {
                showError(error.message ?: getString(R.string.login_error))
            }
        }
    }

    private fun showError(message: String) {
        binding.errorText.text = message
        binding.errorText.visibility = View.VISIBLE
        setBusy(false)
    }

    private fun setBusy(busy: Boolean) {
        binding.connectButton.isEnabled = !busy
        binding.progress.visibility = if (busy) View.VISIBLE else View.GONE
        if (busy) binding.errorText.visibility = View.GONE
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
