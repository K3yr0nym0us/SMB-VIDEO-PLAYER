package com.keyro.tvsamba.ui

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.keyro.tvsamba.R
import com.keyro.tvsamba.data.ConnectionConfig
import com.keyro.tvsamba.data.Favorite
import com.keyro.tvsamba.data.FavoriteStore
import com.keyro.tvsamba.data.SessionStore
import com.keyro.tvsamba.data.WatchProgress
import com.keyro.tvsamba.data.WatchStore
import com.keyro.tvsamba.databinding.FragmentBrowserBinding
import com.keyro.tvsamba.smb.SmbConnection
import com.keyro.tvsamba.smb.SmbEntry
import com.keyro.tvsamba.smb.SmbPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BrowserFragment : Fragment() {
    private var _binding: FragmentBrowserBinding? = null
    private val binding get() = requireNotNull(_binding)

    private lateinit var config: ConnectionConfig
    private lateinit var sessionStore: SessionStore
    private lateinit var favoriteStore: FavoriteStore
    private lateinit var watchStore: WatchStore
    private lateinit var directoryAdapter: DirectoryAdapter

    private var currentPath = ""
    private var currentEntries = emptyList<SmbEntry>()
    private var currentContinue = emptyList<WatchProgress>()
    private var favorites = mutableListOf<Favorite>()
    private var loadJob: Job? = null
    private var loadGeneration = 0
    private var firstResume = true
    private var isLoading = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentBrowserBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        sessionStore = SessionStore(requireContext())
        favoriteStore = FavoriteStore(requireContext())
        watchStore = WatchStore(requireContext())

        val savedConfig = sessionStore.load()
        if (savedConfig == null) {
            (activity as? MainActivity)?.showLogin()
            return
        }
        if (savedConfig.share.isBlank()) {
            (activity as? MainActivity)?.showSharePicker()
            return
        }
        config = savedConfig

        setupLists()
        setupControls()
        updateConnectionLabel()
        binding.entriesList.requestFocus()
        loadFavorites()
        loadPath("")
    }

    override fun onResume() {
        super.onResume()
        // onViewCreated ya carga favoritos y la ruta; evitar el trabajo duplicado
        // en el primer resume (solo se refresca al volver de otra pantalla).
        if (firstResume) {
            firstResume = false
            return
        }
        if (::watchStore.isInitialized && ::config.isInitialized) {
            currentContinue = watchStore.load(config)
            refreshDirectoryData()
            focusFirstEntry()
        }
    }

    private fun setupLists() {
        directoryAdapter =
            DirectoryAdapter(
                onFavoriteClick = { favorite -> loadPath(favorite.path) },
                onContinueClick = { progress -> openVideo(progress.path, progress.title) },
                onContinueLongClick = { progress -> confirmRemoveContinue(progress) },
                onEntryClick = { entry ->
                    if (entry.isDirectory) openFolder(entry) else openEntry(entry)
                },
            )

        val grid = GridLayoutManager(requireContext(), 4)
        grid.spanSizeLookup =
            object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    val type = directoryAdapter.getItemViewType(position)
                    return when (type) {
                        DirectoryAdapter.TYPE_DIVIDER,
                        DirectoryAdapter.TYPE_HEADER,
                        DirectoryAdapter.TYPE_LOADING,
                        -> 4
                        else -> 1
                    }
                }
            }.apply {
                isSpanIndexCacheEnabled = true
                isSpanGroupIndexCacheEnabled = true
            }
        binding.entriesList.layoutManager = grid
        binding.entriesList.setHasFixedSize(true)
        binding.entriesList.adapter = directoryAdapter
    }

    private fun setupControls() {
        binding.refreshButton.setOnClickListener { loadPath(currentPath) }
        binding.favoriteButton.setOnClickListener { toggleFavorite() }
        binding.changeConnectionButton.setOnClickListener { confirmChangeConnection() }

        binding.root.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_MENU && event.action == KeyEvent.ACTION_DOWN) {
                toggleFavorite()
                true
            } else {
                false
            }
        }
    }

    private fun updateConnectionLabel() {
        val path = SmbPaths.normalize(currentPath)
        binding.connectionText.text =
            if (path.isEmpty()) {
                "\\${config.share}"
            } else {
                "\\${config.share}\\$path"
            }
    }

    private fun loadPath(path: String) {
        val request = ++loadGeneration
        loadJob?.cancel()
        setLoading(true)

        loadJob =
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val entries =
                        withContext(Dispatchers.IO) {
                            val connection = SmbConnection.getInstance()
                            if (!connection.isConnectedTo(config)) connection.connect(config)
                            try {
                                connection.list(path)
                            } catch (error: Exception) {
                                connection.connect(config)
                                connection.list(path)
                            }
                        }
                    if (request != loadGeneration) return@launch

                    currentPath = SmbPaths.normalize(path)
                    currentEntries = entries.filter { it.isDirectory || it.isVideo }
                    currentContinue = watchStore.load(config)
                    setLoading(false)
                    updateConnectionLabel()
                    updateFavoriteButton()
                    focusFirstEntry()

                    if (currentEntries.isEmpty()) {
                        binding.statusText.setText(R.string.empty_folder)
                        binding.statusText.visibility = View.VISIBLE
                    } else {
                        binding.statusText.visibility = View.GONE
                    }
                } catch (error: Throwable) {
                    if (request != loadGeneration) return@launch
                    setLoading(false)
                    android.util.Log.e("BrowserFragment", "No se pudo cargar $path", error)
                    binding.statusText.setText(R.string.player_connection_error)
                    binding.statusText.visibility = View.VISIBLE
                }
            }
    }

    fun handleBack(): Boolean {
        if (currentPath.isNotEmpty()) {
            goUp()
        } else {
            confirmExit()
        }
        return true
    }

    private fun goUp() {
        loadPath(SmbPaths.parent(currentPath))
    }

    private fun openFolder(entry: SmbEntry) {
        loadPath(SmbPaths.join(currentPath, entry.name))
    }

    private fun openEntry(entry: SmbEntry) {
        if (!entry.isVideo) {
            Toast.makeText(requireContext(), R.string.video_only, Toast.LENGTH_SHORT).show()
            return
        }

        openVideo(SmbPaths.join(currentPath, entry.name), entry.name)
    }

    private fun openVideo(
        path: String,
        title: String,
    ) {
        val intent =
            Intent(requireContext(), PlayerActivity::class.java)
                .putExtra(PlayerActivity.EXTRA_PATH, path)
                .putExtra(PlayerActivity.EXTRA_TITLE, title)

        val parent = SmbPaths.parent(path)
        if (parent == currentPath) {
            val videos = currentEntries.filter { it.isVideo }
            val index = videos.indexOfFirst { SmbPaths.join(currentPath, it.name) == path }
            if (index >= 0 && videos.size > 1) {
                intent.putStringArrayListExtra(
                    PlayerActivity.EXTRA_PLAYLIST_PATHS,
                    ArrayList(videos.map { SmbPaths.join(currentPath, it.name) }),
                )
                intent.putStringArrayListExtra(
                    PlayerActivity.EXTRA_PLAYLIST_TITLES,
                    ArrayList(videos.map { it.name }),
                )
                intent.putExtra(PlayerActivity.EXTRA_PLAYLIST_INDEX, index)
            }
        }

        startActivity(intent)
    }

    private fun loadFavorites() {
        favorites = favoriteStore.load(config).toMutableList()
        // Datos locales: se muestran aunque el directorio tarde en cargar.
        currentContinue = watchStore.load(config)
        refreshDirectoryData()
        updateFavoriteButton()
    }

    private fun refreshDirectoryData() {
        if (::directoryAdapter.isInitialized) {
            directoryAdapter.submitData(
                favorites = favorites,
                entries = if (isLoading) emptyList() else currentEntries,
                continueWatching = currentContinue,
                loading = isLoading,
            )
        }
    }

    private fun toggleFavorite() {
        val existing = favorites.firstOrNull { it.path == currentPath }
        if (existing != null) {
            favorites.remove(existing)
            Toast.makeText(requireContext(), R.string.favorite_removed, Toast.LENGTH_SHORT).show()
        } else {
            favorites.add(
                Favorite(
                    path = currentPath,
                    label = SmbPaths.displayName(currentPath, config.share),
                ),
            )
            Toast.makeText(requireContext(), R.string.favorite_added, Toast.LENGTH_SHORT).show()
        }

        favoriteStore.save(config, favorites)
        loadFavorites()
    }

    private fun updateFavoriteButton() {
        val isFavorite = favorites.any { it.path == currentPath }
        binding.favoriteButton.setImageResource(
            if (isFavorite) R.drawable.ic_star else R.drawable.ic_star_outline,
        )
        binding.favoriteButton.contentDescription =
            getString(
                if (isFavorite) R.string.remove_favorite else R.string.add_favorite,
            )
    }

    private fun focusFirstEntry() {
        val list = binding.entriesList
        list.post {
            val count = directoryAdapter.itemCount
            var target = RecyclerView.NO_POSITION
            for (position in 0 until count) {
                val type = directoryAdapter.getItemViewType(position)
                if (type != DirectoryAdapter.TYPE_DIVIDER &&
                    type != DirectoryAdapter.TYPE_HEADER &&
                    type != DirectoryAdapter.TYPE_LOADING
                ) {
                    target = position
                    break
                }
            }
            if (target == RecyclerView.NO_POSITION) {
                binding.favoriteButton.requestFocus()
                return@post
            }
            list.scrollToPosition(target)
            list.post {
                val holder = list.findViewHolderForAdapterPosition(target)
                (holder?.itemView ?: list.getChildAt(0) ?: list).requestFocus()
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        // El spinner vive como una fila dentro de la lista de navegación:
        // "Continuar viendo" y los favoritos permanecen visibles.
        isLoading = loading
        if (loading) binding.statusText.visibility = View.GONE
        refreshDirectoryData()
    }

    private fun confirmChangeConnection() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.change_connection_title)
            .setMessage(R.string.change_connection_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.change_connection) { _, _ -> changeConnection() }
            .show()
    }

    private fun confirmRemoveContinue(progress: WatchProgress) {
        val dialog =
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.remove_continue_title)
                .setMessage(getString(R.string.remove_continue_message, progress.title))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.remove_continue_confirm) { _, _ ->
                    watchStore.remove(config, progress.path)
                    currentContinue = watchStore.load(config)
                    refreshDirectoryData()
                    Toast.makeText(requireContext(), R.string.continue_removed, Toast.LENGTH_SHORT).show()
                }
                .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
        }
        dialog.show()
    }

    private fun confirmExit() {
        val dialog =
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.exit_app_title)
                .setMessage(R.string.exit_app_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.exit_app) { _, _ ->
                    clearAppCache()
                    requireActivity().finish()
                }
                .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
        }
        dialog.show()
    }

    private fun clearAppCache() {
        val context = context ?: return
        runCatching { context.cacheDir?.deleteRecursively() }
        runCatching { context.externalCacheDir?.deleteRecursively() }
    }

    private fun changeConnection() {
        SmbConnection.getInstance().close()
        sessionStore.clear()
        (activity as? MainActivity)?.showLogin()
    }

    override fun onDestroyView() {
        loadJob?.cancel()
        super.onDestroyView()
        _binding = null
    }
}
