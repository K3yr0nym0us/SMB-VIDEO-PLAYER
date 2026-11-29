package com.keyro.tvsamba.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.keyro.tvsamba.data.ConnectionConfig
import com.keyro.tvsamba.data.SessionStore
import com.keyro.tvsamba.databinding.FragmentSharePickerBinding
import com.keyro.tvsamba.smb.SmbConnection
import com.keyro.tvsamba.smb.SmbEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SharePickerFragment : Fragment() {
    private var _binding: FragmentSharePickerBinding? = null
    private val binding get() = requireNotNull(_binding)

    private lateinit var config: ConnectionConfig
    private lateinit var sessionStore: SessionStore
    private lateinit var adapter: EntryAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentSharePickerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        sessionStore = SessionStore(requireContext())

        val savedConfig = sessionStore.load()
        if (savedConfig == null) {
            (activity as? MainActivity)?.showLogin()
            return
        }
        config = savedConfig

        adapter = EntryAdapter { entry -> selectShare(entry.name) }
        binding.sharesList.layoutManager = LinearLayoutManager(requireContext())
        binding.sharesList.adapter = adapter
        binding.connectionText.text = "\\\\${config.host}"
        binding.changeConnectionButton.setOnClickListener { changeConnection() }

        loadShares()
    }

    private fun loadShares() {
        binding.progress.visibility = View.VISIBLE
        binding.errorText.visibility = View.GONE

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val shares =
                    withContext(Dispatchers.IO) {
                        val connection = SmbConnection.getInstance()
                        if (!connection.isConnectedTo(config)) connection.connect(config)
                        connection.listShares()
                    }

                if (shares.size == 1) {
                    selectShare(shares.first())
                    return@launch
                }

                adapter.submitList(
                    shares.map { SmbEntry(name = it, isDirectory = true, isVideo = false) },
                )
                binding.progress.visibility = View.GONE
                if (shares.isEmpty()) {
                    binding.errorText.setText(com.keyro.tvsamba.R.string.no_shares_found)
                    binding.errorText.visibility = View.VISIBLE
                }
            } catch (error: Throwable) {
                binding.progress.visibility = View.GONE
                binding.errorText.text = error.message ?: getString(com.keyro.tvsamba.R.string.login_error)
                binding.errorText.visibility = View.VISIBLE
            }
        }
    }

    private fun selectShare(shareName: String) {
        binding.progress.visibility = View.VISIBLE
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val selected =
                    withContext(Dispatchers.IO) {
                        SmbConnection.getInstance().selectShare(shareName)
                    }
                sessionStore.save(selected)
                (activity as? MainActivity)?.showBrowser()
            } catch (error: Throwable) {
                binding.progress.visibility = View.GONE
                binding.errorText.text = error.message ?: getString(com.keyro.tvsamba.R.string.login_error)
                binding.errorText.visibility = View.VISIBLE
            }
        }
    }

    private fun changeConnection() {
        SmbConnection.getInstance().close()
        sessionStore.clear()
        (activity as? MainActivity)?.showLogin()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
