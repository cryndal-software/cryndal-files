/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.viewmodel

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cryndal.files.data.ApkInstallController
import com.cryndal.files.data.Dbg
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.MediaCategory
import com.cryndal.files.data.MediaCategoryScanner
import com.cryndal.files.data.MountInfo
import com.cryndal.files.data.PrivilegedEntry
import com.cryndal.files.data.PrivilegedFs
import com.cryndal.files.data.RootHelper
import com.cryndal.files.data.UpdateChecker
import com.cryndal.files.data.UpdateInfo
import com.cryndal.files.service.FileTaskManager
import com.cryndal.files.shizuku.ShizukuManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class HomeStats(
    val internalSub: String = "N/A",
    val internalRatio: Float = 0f,
    val diskName: String = "disk",
    val diskPath: String? = null,
    val diskSub: String = "N/A",
    val diskRatio: Float = 0f,
    val appSub: String = "N/A",
    val audioSub: String = "N/A",
    val docSub: String = "N/A",
    val imageSub: String = "N/A",
    val recentSub: String = "N/A",
    val videoSub: String = "N/A",
    val downloadSub: String = "N/A",
    val homeFolderCount: Int = 0
)

data class BrowserPageState(
    val transitionKey: String = "DIR:",
    val dirPath: String = "",
    val depth: Int = 0,
    val categoryMode: MediaCategory? = null,
    val searchMode: Boolean = false,
    val searchBannerText: String = "",
    val entries: List<File> = emptyList(),
    val entryMeta: Map<String, PrivilegedEntry> = emptyMap(),
    val privilegedAccessHint: String? = null,
    val isLoading: Boolean = false
)

data class MainUiState(
    val homeMode: Boolean = true,
    val categoryMode: MediaCategory? = null,
    val currentDir: File = FileUtils.defaultHomeDir(),
    val homeDir: File = FileUtils.defaultHomeDir(),
    val entries: List<File> = emptyList(),
    val entryMeta: Map<String, PrivilegedEntry> = emptyMap(),
    val browserPage: BrowserPageState = BrowserPageState(),
    val selectedPaths: Set<String> = emptySet(),
    val selectionMode: Boolean = false,
    val searchMode: Boolean = false,
    val searchBannerText: String = "",
    val topTitle: String = "Home",
    val topSub: String = "0 folders",
    val crumbTitle: String = "Home",
    val clipboardPaths: List<String> = emptyList(),
    val clipboardCut: Boolean = false,
    val gridMode: Boolean = false,
    val showHidden: Boolean = false,
    val sortMode: Int = 0, // 0=name, 1=size, 2=date, 3=type
    val sortAsc: Boolean = true,
    val themeMode: Int = 0, // 0=system, 1=light, 2=dark
    val hideRoot: Boolean = false,
    val bookmarks: List<String> = emptyList(),
    val homeStats: HomeStats = HomeStats(),
    val hasAccess: Boolean = true,
    val rootEnabled: Boolean = true,
    val rootAvailable: Boolean = false,
    val suVariant: String? = null,
    val mountInfo: MountInfo? = null,
    val privilegedAccessHint: String? = null, // non-null when Android/data or / needs Root/Shizuku
    val showRootManagerDialog: Boolean = false,
    val busyMessage: String? = null,
    val updateProgress: Int? = null,
    val pendingUpdate: UpdateInfo? = null,
    val showStoragePermissionDialog: Boolean = false,
    val showNoRootDialog: Boolean = false,
    val showAboutDialog: Boolean = false,
    val storageInfoText: String? = null,
    val debugLogText: String? = null,
    val toastMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private data class DirCacheKey(
        val path: String,
        val sortMode: Int,
        val sortAsc: Boolean,
        val showHidden: Boolean
    )

    private data class CachedDirSnapshot(
        val entries: List<File>,
        val entryMeta: Map<String, PrivilegedEntry>,
        val mountInfo: MountInfo?,
        val privilegedAccessHint: String?,
        val sub: String
    )

    private val ctx: Context get() = getApplication()
    private val prefs = ctx.getSharedPreferences("files", Context.MODE_PRIVATE)
    private val rootPrefs = ctx.getSharedPreferences("cryndal_files", Context.MODE_PRIVATE)

    private val homeDir: File = FileUtils.defaultHomeDir()

    private val _state = MutableStateFlow(
        MainUiState(
            currentDir = homeDir,
            homeDir = homeDir,
            gridMode = prefs.getBoolean("grid", false),
            showHidden = prefs.getBoolean("showHidden", false),
            sortMode = prefs.getInt("sortMode", 0),
            sortAsc = prefs.getBoolean("sortAsc", true),
            themeMode = prefs.getInt("theme", 0),
            hideRoot = rootPrefs.getBoolean("hide_root", false),
            bookmarks = loadBookmarks(),
            hasAccess = checkAccess(),
            rootEnabled = RootHelper.isRootEnabled()
        )
    )
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    private var lastSearchResults: List<File> = emptyList()
    private val dirSnapshotCache = object : LinkedHashMap<DirCacheKey, CachedDirSnapshot>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<DirCacheKey, CachedDirSnapshot>?): Boolean = size > 40
    }
    private var dirLoadJob: Job? = null
    private var categoryLoadJob: Job? = null
    private var homeStatsJob: Job? = null
    @Volatile private var lastHomeStatsRefreshMs: Long = 0L

    init {
        Dbg.init(ctx)
        RootHelper.init(ctx)
        ShizukuManager.init(ctx)
        Dbg.log("MainViewModel initialized | sdk=${Build.VERSION.SDK_INT} | homeDir=$homeDir")
        if (!checkAccess()) {
            _state.update { it.copy(showStoragePermissionDialog = true) }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val rootOk = RootHelper.isRootActive()
            val suVer = if (rootOk) RootHelper.suVersion() else null
            _state.update {
                it.copy(
                    rootEnabled = RootHelper.isRootEnabled(),
                    rootAvailable = rootOk,
                    suVariant = suVer
                )
            }
        }
        viewModelScope.launch {
            FileTaskManager.events.collect { ev ->
                invalidateDirCache()
                if (ev.success && (ev.kind == com.cryndal.files.service.FileTaskKind.COPY ||
                        ev.kind == com.cryndal.files.service.FileTaskKind.MOVE)
                ) {
                    _state.update { it.copy(clipboardPaths = emptyList(), clipboardCut = false) }
                }
                showToast(ev.message)
                if (ev.openDirAfter != null && ev.success) {
                    loadDir(ev.openDirAfter)
                } else {
                    refreshCurrentDir()
                }
            }
        }
        viewModelScope.launch {
            ShizukuManager.status.collect { st ->
                val cur = _state.value
                if (!cur.homeMode && st.serviceBound && PrivilegedFs.isAndroidDataOrObb(cur.currentDir.absolutePath)) {
                    refreshCurrentDir()
                }
            }
        }
        refreshHomeStats()
        checkUpdates(manual = false)
    }

    fun clearToast() {
        _state.update { it.copy(toastMessage = null) }
    }

    fun showToast(msg: String) {
        _state.update { it.copy(toastMessage = msg) }
    }

    fun checkAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    fun onResumeRefresh() {
        val access = checkAccess()
        ShizukuManager.refreshStatus()
        if (ShizukuManager.isRunning() && ShizukuManager.hasPermission()) {
            ShizukuManager.bindServiceIfReady()
        }
        _state.update { it.copy(hasAccess = access) }
        if (access) {
            if (_state.value.homeMode) refreshHomeStats(force = false, settleDelayMs = 0L)
            else refreshCurrentDir()
        }
    }

    fun dismissStoragePermissionDialog() {
        _state.update { it.copy(showStoragePermissionDialog = false) }
    }

    // ---------- Root Manager & Shizuku ----------

    fun setShowRootManagerDialog(show: Boolean) {
        _state.update { it.copy(showRootManagerDialog = show) }
    }

    fun toggleRootEnabled(enabled: Boolean) {
        RootHelper.setRootEnabled(ctx, enabled)
        _state.update { it.copy(rootEnabled = enabled) }
        if (enabled) {
            testRootAccess(showSuccessToast = true)
        } else {
            _state.update { it.copy(rootAvailable = false, suVariant = null) }
            refreshCurrentDir()
        }
    }

    fun testRootAccess(showSuccessToast: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = RootHelper.available(forceRefresh = true)
            val variant = if (ok) RootHelper.suVersion() else null
            val active = RootHelper.isRootEnabled() && ok
            val mount = if (!_state.value.homeMode) {
                RootHelper.getMountInfo(_state.value.currentDir.absolutePath)
            } else null
            _state.update {
                it.copy(
                    rootAvailable = active,
                    suVariant = variant,
                    mountInfo = mount
                )
            }
            if (showSuccessToast) {
                showToast(
                    when {
                        active -> "Root access granted (${variant ?: "su"})"
                        ok -> "Root binary present (Root mode disabled)"
                        else -> "Root access not granted"
                    }
                )
            }
            refreshCurrentDir()
        }
    }

    fun remountCurrentPartition(readWrite: Boolean) {
        val mp = _state.value.mountInfo?.mountPoint ?: _state.value.currentDir.absolutePath
        _state.update { it.copy(busyMessage = "Remounting $mp as ${if (readWrite) "R/W" else "R/O"}...") }
        viewModelScope.launch(Dispatchers.IO) {
            val (ok, msg) = RootHelper.remount(mp, readWrite)
            val refreshedMount = RootHelper.getMountInfo(_state.value.currentDir.absolutePath)
            _state.update {
                it.copy(
                    busyMessage = null,
                    mountInfo = refreshedMount,
                    toastMessage = if (ok) msg else msg
                )
            }
            refreshCurrentDir()
        }
    }

    fun requestShizukuAccess() {
        val msg = ShizukuManager.requestPermissionOrBind(ctx)
        showToast(msg)
    }

    fun openShizukuApp() {
        if (!ShizukuManager.openShizukuApp(ctx)) {
            showToast("Shizuku app is not installed on this device")
        }
    }

    fun openAndroidData() {
        val dir = File(homeDir, "Android/data")
        openDir(dir)
    }

    fun openAndroidObb() {
        val dir = File(homeDir, "Android/obb")
        openDir(dir)
    }

    fun showHome() {
        dirLoadJob?.cancel()
        categoryLoadJob?.cancel()
        _state.update { st ->
            st.copy(
                homeMode = true,
                categoryMode = null,
                selectionMode = false,
                selectedPaths = emptySet(),
                searchMode = false,
                searchBannerText = "",
                mountInfo = null,
                privilegedAccessHint = null,
                topTitle = "Home",
                topSub = "${st.homeStats.homeFolderCount} folders",
                crumbTitle = "Home"
            )
        }
        refreshHomeStats(force = false, settleDelayMs = 320L)
    }

    fun openRootDir() {
        openDir(File("/"))
    }

    fun openCategory(category: MediaCategory) {
        dirLoadJob?.cancel()
        categoryLoadJob?.cancel()

        val memSnap = MediaCategoryScanner.getMemoryCached(category)
        if (memSnap != null) {
            val stNow = _state.value
            val sorted = sortEntries(memSnap.files, memSnap.meta, stNow.sortMode, stNow.sortAsc)
            val page = BrowserPageState(
                transitionKey = "CAT:${category.name}",
                dirPath = "CAT:${category.name}",
                depth = 1,
                categoryMode = category,
                searchMode = false,
                entries = sorted,
                entryMeta = memSnap.meta,
                isLoading = false
            )
            _state.update {
                it.copy(
                    homeMode = false,
                    categoryMode = category,
                    searchMode = false,
                    searchBannerText = "",
                    selectionMode = false,
                    selectedPaths = emptySet(),
                    entries = sorted,
                    entryMeta = memSnap.meta,
                    browserPage = page,
                    topTitle = category.label,
                    topSub = "${sorted.size} items",
                    crumbTitle = "Categories > ${category.label}",
                    mountInfo = null,
                    privilegedAccessHint = null
                )
            }
            categoryLoadJob = viewModelScope.launch(Dispatchers.IO) {
                delay(280L)
                if (!isActive) return@launch
                val scanned = MediaCategoryScanner.scanCategorySnapshot(ctx, category)
                if (!isActive) return@launch
                val cur = _state.value
                if (cur.homeMode || cur.categoryMode != category) return@launch
                val rescanned = sortEntries(scanned.files, scanned.meta, cur.sortMode, cur.sortAsc)
                val samePaths = rescanned.size == cur.entries.size &&
                    rescanned.indices.all { idx -> rescanned[idx].absolutePath == cur.entries[idx].absolutePath }
                if (!samePaths) {
                    val updatedPage = cur.browserPage.copy(
                        entries = rescanned,
                        entryMeta = scanned.meta,
                        isLoading = false
                    )
                    _state.update { latest ->
                        if (latest.homeMode || latest.categoryMode != category) latest
                        else latest.copy(
                            entries = rescanned,
                            entryMeta = scanned.meta,
                            browserPage = updatedPage,
                            topSub = "${rescanned.size} items"
                        )
                    }
                }
            }
            return
        }

        // Cold open: load persisted cache on IO first (~2-4ms) so Main thread never blocks,
        // wait until slide finishes, then run live MediaStore/storage scan cleanly.
        categoryLoadJob = viewModelScope.launch(Dispatchers.IO) {
            val cachedSnap = MediaCategoryScanner.loadCachedSnapshot(ctx, category)
            if (!isActive) return@launch
            val stNow = _state.value
            val initialFiles = cachedSnap?.files ?: emptyList()
            val initialMeta = cachedSnap?.meta ?: emptyMap()
            val sortedInitial = sortEntries(initialFiles, initialMeta, stNow.sortMode, stNow.sortAsc)
            val initialPage = BrowserPageState(
                transitionKey = "CAT:${category.name}",
                dirPath = "CAT:${category.name}",
                depth = 1,
                categoryMode = category,
                searchMode = false,
                entries = sortedInitial,
                entryMeta = initialMeta,
                isLoading = cachedSnap == null
            )
            _state.update {
                it.copy(
                    homeMode = false,
                    categoryMode = category,
                    searchMode = false,
                    searchBannerText = "",
                    selectionMode = false,
                    selectedPaths = emptySet(),
                    entries = sortedInitial,
                    entryMeta = initialMeta,
                    browserPage = initialPage,
                    topTitle = category.label,
                    topSub = if (cachedSnap != null) "${sortedInitial.size} items" else "Scanning storage...",
                    crumbTitle = "Categories > ${category.label}",
                    mountInfo = null,
                    privilegedAccessHint = null
                )
            }

            delay(280L)
            if (!isActive) return@launch
            val scanned = MediaCategoryScanner.scanCategorySnapshot(ctx, category)
            if (!isActive) return@launch
            val cur = _state.value
            if (cur.homeMode || cur.categoryMode != category) return@launch
            val rescanned = sortEntries(scanned.files, scanned.meta, cur.sortMode, cur.sortAsc)
            val samePaths = !cur.browserPage.isLoading &&
                rescanned.size == cur.entries.size &&
                rescanned.indices.all { idx -> rescanned[idx].absolutePath == cur.entries[idx].absolutePath }
            if (!samePaths) {
                val updatedPage = cur.browserPage.copy(
                    entries = rescanned,
                    entryMeta = scanned.meta,
                    isLoading = false
                )
                _state.update { latest ->
                    if (latest.homeMode || latest.categoryMode != category) latest
                    else latest.copy(
                        entries = rescanned,
                        entryMeta = scanned.meta,
                        browserPage = updatedPage,
                        topSub = "${rescanned.size} items"
                    )
                }
            }
        }
    }

    fun openDir(dir: File?) {
        if (dir == null) {
            showToast("Folder not available")
            return
        }
        val path = dir.absolutePath
        if (RootHelper.isSystemPath(path) && !RootHelper.isRootActive()) {
            viewModelScope.launch(Dispatchers.IO) {
                val ok = RootHelper.isRootEnabled() && RootHelper.available(forceRefresh = true)
                val ver = if (ok) RootHelper.suVersion() else null
                withContext(Dispatchers.Main) {
                    if (ok) {
                        _state.update { it.copy(rootAvailable = true, suVariant = ver) }
                        loadDir(dir)
                    } else if (path == "/") {
                        _state.update { it.copy(showNoRootDialog = true) }
                    } else {
                        loadDir(dir)
                    }
                }
            }
            return
        }
        loadDir(dir)
    }

    fun loadDir(dir: File) {
        dirLoadJob?.cancel()
        categoryLoadJob?.cancel()

        val initialState = _state.value
        val reqPath = dir.absolutePath
        val cacheKey = DirCacheKey(reqPath, initialState.sortMode, initialState.sortAsc, initialState.showHidden)
        val cached = synchronized(dirSnapshotCache) { dirSnapshotCache[cacheKey] }

        if (cached != null) {
            prefs.edit().putString("lastDir", reqPath).apply()
            val page = BrowserPageState(
                transitionKey = "DIR:$reqPath",
                dirPath = reqPath,
                depth = reqPath.count { it == '/' },
                categoryMode = null,
                searchMode = false,
                entries = cached.entries,
                entryMeta = cached.entryMeta,
                privilegedAccessHint = cached.privilegedAccessHint,
                isLoading = false
            )
            _state.update {
                it.copy(
                    homeMode = false,
                    categoryMode = null,
                    currentDir = dir,
                    searchMode = false,
                    searchBannerText = "",
                    selectionMode = false,
                    selectedPaths = emptySet(),
                    entries = cached.entries,
                    entryMeta = cached.entryMeta,
                    mountInfo = cached.mountInfo,
                    privilegedAccessHint = cached.privilegedAccessHint,
                    browserPage = page,
                    topTitle = dir.name.ifEmpty { "/" },
                    topSub = cached.sub,
                    crumbTitle = reqPath
                )
            }
            // Refresh silently in background AFTER slide transition settles
            dirLoadJob = viewModelScope.launch(Dispatchers.IO) {
                delay(240L)
                if (!isActive) return@launch
                val cur = _state.value
                if (cur.homeMode || cur.searchMode || cur.categoryMode != null || cur.currentDir.absolutePath != reqPath) {
                    return@launch
                }
                val fresh = readDirectorySnapshot(dir, cur.sortMode, cur.sortAsc, cur.showHidden, toastOnError = false)
                    ?: return@launch
                val changed = fresh.entries.size != cached.entries.size ||
                    fresh.privilegedAccessHint != cached.privilegedAccessHint ||
                    fresh.entries.indices.any { idx -> fresh.entries[idx].absolutePath != cached.entries[idx].absolutePath } ||
                    fresh.sub != cached.sub
                if (changed && isActive) {
                    val keyNow = DirCacheKey(reqPath, cur.sortMode, cur.sortAsc, cur.showHidden)
                    synchronized(dirSnapshotCache) { dirSnapshotCache[keyNow] = fresh }
                    _state.update { latest ->
                        if (latest.homeMode || latest.searchMode || latest.categoryMode != null || latest.currentDir.absolutePath != reqPath) {
                            latest
                        } else {
                            latest.copy(
                                entries = fresh.entries,
                                entryMeta = fresh.entryMeta,
                                mountInfo = fresh.mountInfo,
                                privilegedAccessHint = fresh.privilegedAccessHint,
                                browserPage = latest.browserPage.copy(
                                    entries = fresh.entries,
                                    entryMeta = fresh.entryMeta,
                                    privilegedAccessHint = fresh.privilegedAccessHint,
                                    isLoading = false
                                ),
                                topSub = fresh.sub
                            )
                        }
                    }
                }
            }
            return
        }

        // Uncached folder: resolve on IO first (usually 2-12ms) so transition starts with
        // real items on frame 1; only show loading state if slow (>95ms).
        dirLoadJob = viewModelScope.launch(Dispatchers.IO) {
            val path = dir.absolutePath
            val metaDir = initialState.entryMeta[path]?.isDirectory == true
            val isPrivilegedDir = PrivilegedFs.isAndroidDataOrObb(path) || RootHelper.isSystemPath(path)
            val target = when {
                isPrivilegedDir || metaDir -> dir
                !dir.exists() -> {
                    withContext(Dispatchers.Main) { showToast("Folder not found") }
                    homeDir
                }
                !dir.isDirectory -> dir.parentFile ?: homeDir
                else -> dir
            }
            val targetPath = target.absolutePath
            prefs.edit().putString("lastDir", targetPath).apply()

            val slowFallbackJob = launch {
                delay(95L)
                if (!isActive) return@launch
                val loadingPage = BrowserPageState(
                    transitionKey = "DIR:$targetPath",
                    dirPath = targetPath,
                    depth = targetPath.count { it == '/' },
                    categoryMode = null,
                    searchMode = false,
                    entries = emptyList(),
                    entryMeta = emptyMap(),
                    privilegedAccessHint = null,
                    isLoading = true
                )
                _state.update {
                    it.copy(
                        homeMode = false,
                        categoryMode = null,
                        currentDir = target,
                        searchMode = false,
                        searchBannerText = "",
                        selectionMode = false,
                        selectedPaths = emptySet(),
                        entries = emptyList(),
                        entryMeta = emptyMap(),
                        mountInfo = null,
                        privilegedAccessHint = null,
                        browserPage = loadingPage,
                        topTitle = target.name.ifEmpty { "/" },
                        topSub = "Loading…",
                        crumbTitle = targetPath
                    )
                }
            }

            val stCur = _state.value
            val snap = readDirectorySnapshot(target, stCur.sortMode, stCur.sortAsc, stCur.showHidden, toastOnError = true)
            slowFallbackJob.cancel()
            if (!isActive || snap == null) return@launch

            val keyNow = DirCacheKey(targetPath, stCur.sortMode, stCur.sortAsc, stCur.showHidden)
            synchronized(dirSnapshotCache) { dirSnapshotCache[keyNow] = snap }

            val readyPage = BrowserPageState(
                transitionKey = "DIR:$targetPath",
                dirPath = targetPath,
                depth = targetPath.count { it == '/' },
                categoryMode = null,
                searchMode = false,
                entries = snap.entries,
                entryMeta = snap.entryMeta,
                privilegedAccessHint = snap.privilegedAccessHint,
                isLoading = false
            )
            _state.update {
                it.copy(
                    homeMode = false,
                    categoryMode = null,
                    currentDir = target,
                    searchMode = false,
                    searchBannerText = "",
                    selectionMode = false,
                    selectedPaths = emptySet(),
                    entries = snap.entries,
                    entryMeta = snap.entryMeta,
                    mountInfo = snap.mountInfo,
                    privilegedAccessHint = snap.privilegedAccessHint,
                    browserPage = readyPage,
                    topTitle = target.name.ifEmpty { "/" },
                    topSub = snap.sub,
                    crumbTitle = targetPath
                )
            }
        }
    }

    private suspend fun readDirectorySnapshot(
        dir: File,
        sortMode: Int,
        sortAsc: Boolean,
        showHidden: Boolean,
        toastOnError: Boolean
    ): CachedDirSnapshot? {
        val curPath = dir.absolutePath
        val needMount = RootHelper.isSystemPath(curPath) || PrivilegedFs.isAndroidDataOrObb(curPath)
        val mount = if (needMount) RootHelper.getMountInfo(curPath) else null

        val metaMap = HashMap<String, PrivilegedEntry>()
        val list: List<File>
        var hint: String? = null

        val privEntries = PrivilegedFs.listEntries(dir, showHidden)
        if (privEntries == null) {
            if (PrivilegedFs.isAndroidDataOrObb(curPath)) {
                hint = "Android blocks direct access to Android/data & obb. Connect Shizuku or enable Root."
            } else if (RootHelper.isSystemPath(curPath)) {
                hint = "Root access needed to read system folder."
            } else if (toastOnError) {
                val msg = if (checkAccess()) "This folder cannot be read"
                else "Storage permission needed — grant 'All files access' in Settings"
                withContext(Dispatchers.Main) { showToast(msg) }
            }
            list = emptyList()
        } else {
            for (pe in privEntries) {
                metaMap[pe.path] = pe
            }
            list = privEntries.map { File(it.path) }
            if (PrivilegedFs.isAndroidDataOrObb(curPath) &&
                !ShizukuManager.isReady() &&
                !RootHelper.isRootActive() &&
                list.size <= 1
            ) {
                hint = "Scoped storage hides other apps' data. Connect Shizuku or Root to browse all folders."
            }
        }

        val sorted = sortEntries(list, metaMap, sortMode, sortAsc)
        val folderCount = list.count { metaMap[it.absolutePath]?.isDirectory ?: false }
        val sub = "$folderCount folders"
        return CachedDirSnapshot(sorted, metaMap, mount, hint, sub)
    }

    private fun invalidateDirCache(path: String? = null) {
        synchronized(dirSnapshotCache) {
            if (path == null) {
                dirSnapshotCache.clear()
            } else {
                val it = dirSnapshotCache.entries.iterator()
                while (it.hasNext()) {
                    if (it.next().key.path == path) it.remove()
                }
            }
        }
    }

    fun goUp(): Boolean {
        val st = _state.value
        if (st.selectionMode) {
            exitSelection()
            return true
        }
        if (st.searchMode) {
            exitSearch()
            return true
        }
        if (st.homeMode) return false

        // 1) If inside a media category (Audio, Video, etc.), pressing back returns directly to Home!
        if (st.categoryMode != null) {
            showHome()
            return true
        }

        val curPath = st.currentDir.absolutePath
        val homePath = homeDir.absolutePath
        val diskPath = st.homeStats.diskPath

        // 2) If at internal storage root (/storage/emulated/0), SD card root, or root "/", pressing back returns directly to Home!
        if (curPath == homePath ||
            curPath == "/storage/emulated/0" ||
            curPath == "/sdcard" ||
            curPath == "/" ||
            (diskPath != null && curPath == diskPath)
        ) {
            showHome()
            return true
        }

        val parent = st.currentDir.parentFile
        if (parent == null) {
            showHome()
            return true
        }

        val parentPath = parent.absolutePath
        // 3) Avoid navigating into intermediate Android system mount roots (/storage/emulated, /storage, /mnt)
        if (parentPath == "/storage/emulated" || parentPath == "/storage" || parentPath == "/mnt") {
            showHome()
            return true
        }

        loadDir(parent)
        return true
    }

    fun refreshCurrentDir() {
        val st = _state.value
        if (st.homeMode) {
            refreshHomeStats(force = true, settleDelayMs = 0L)
            return
        }
        if (st.categoryMode != null) {
            openCategory(st.categoryMode)
            return
        }
        if (st.searchMode) {
            viewModelScope.launch(Dispatchers.IO) {
                val cur = _state.value
                val metaMap = HashMap<String, PrivilegedEntry>(lastSearchResults.size)
                for (f in lastSearchResults) {
                    val isDir = f.isDirectory
                    metaMap[f.absolutePath] = PrivilegedEntry(
                        name = f.name,
                        path = f.absolutePath,
                        isDirectory = isDir,
                        size = if (isDir) 0L else f.length(),
                        lastModifiedMs = f.lastModified()
                    )
                }
                val sorted = sortEntries(lastSearchResults, metaMap, cur.sortMode, cur.sortAsc)
                val sub = "${sorted.size} results"
                _state.update { latest ->
                    if (!latest.searchMode) latest
                    else latest.copy(
                        entries = sorted,
                        entryMeta = metaMap,
                        browserPage = latest.browserPage.copy(entries = sorted, entryMeta = metaMap, isLoading = false),
                        topSub = sub
                    )
                }
            }
            return
        }

        val target = st.currentDir
        val targetPath = target.absolutePath
        invalidateDirCache(targetPath)
        dirLoadJob?.cancel()
        dirLoadJob = viewModelScope.launch(Dispatchers.IO) {
            val cur = _state.value
            val snap = readDirectorySnapshot(target, cur.sortMode, cur.sortAsc, cur.showHidden, toastOnError = true)
                ?: return@launch
            val keyNow = DirCacheKey(targetPath, cur.sortMode, cur.sortAsc, cur.showHidden)
            synchronized(dirSnapshotCache) { dirSnapshotCache[keyNow] = snap }
            _state.update { latest ->
                if (latest.homeMode || latest.searchMode || latest.categoryMode != null || latest.currentDir.absolutePath != targetPath) {
                    latest
                } else {
                    latest.copy(
                        entries = snap.entries,
                        entryMeta = snap.entryMeta,
                        mountInfo = snap.mountInfo,
                        privilegedAccessHint = snap.privilegedAccessHint,
                        browserPage = latest.browserPage.copy(
                            entries = snap.entries,
                            entryMeta = snap.entryMeta,
                            privilegedAccessHint = snap.privilegedAccessHint,
                            isLoading = false
                        ),
                        topSub = snap.sub
                    )
                }
            }
        }
    }

    fun refreshHomeStats(force: Boolean = true, settleDelayMs: Long = 0L) {
        val now = System.currentTimeMillis()
        if (!force && lastHomeStatsRefreshMs > 0L && (now - lastHomeStatsRefreshMs) < 20_000L) {
            return
        }
        homeStatsJob?.cancel()
        homeStatsJob = viewModelScope.launch(Dispatchers.IO) {
            if (settleDelayMs > 0L) {
                delay(settleDelayMs)
                if (!isActive) return@launch
            }
            var internalRatio = 0f
            val internalSub = try {
                val st = StatFs(homeDir.absolutePath)
                val total = st.totalBytes.coerceAtLeast(1L)
                val free = st.availableBytes
                internalRatio = ((total - free).toFloat() / total.toFloat()).coerceIn(0f, 1f)
                "${FileUtils.formatSize(total - free)} / ${FileUtils.formatSize(total)}"
            } catch (_: Exception) {
                "N/A"
            }

            val extDisk = FileUtils.findExternalDisk()
            var diskRatio = 0f
            val diskSub = if (extDisk != null) {
                try {
                    val ds = StatFs(extDisk.absolutePath)
                    val t2 = ds.totalBytes.coerceAtLeast(1L)
                    val f2 = ds.availableBytes
                    diskRatio = ((t2 - f2).toFloat() / t2.toFloat()).coerceIn(0f, 1f)
                    "${FileUtils.formatSize(t2 - f2)} / ${FileUtils.formatSize(t2)}"
                } catch (_: Exception) {
                    "N/A"
                }
            } else "N/A"

            val dl = scanStats(FileUtils.publicDir(Environment.DIRECTORY_DOWNLOADS), 2, 1500)
            val downloadSub = if (dl[0] == 0L) "N/A" else "${FileUtils.formatSize(dl[1])} | ${dl[0]}"

            val apps = try {
                ctx.packageManager.getInstalledApplications(0).size
            } catch (_: Exception) {
                0
            }
            val audio = scanStats(FileUtils.publicDir(Environment.DIRECTORY_MUSIC), 3, 3000)
            val image = scanStats(FileUtils.publicDir(Environment.DIRECTORY_PICTURES), 3, 3000)
            val video = scanStats(FileUtils.publicDir(Environment.DIRECTORY_MOVIES), 3, 3000)
            val doc = scanStats(FileUtils.publicDir(Environment.DIRECTORY_DOCUMENTS), 3, 3000)
            val recent = scanRecent(homeDir, System.currentTimeMillis() - 7L * 24 * 3600 * 1000)
            val folderCount = countDirs(homeDir)

            fun fmt(pair: LongArray): String =
                if (pair[0] == 0L) "N/A" else "${FileUtils.formatSize(pair[1])} | ${pair[0]}"

            if (!isActive) return@launch
            lastHomeStatsRefreshMs = System.currentTimeMillis()
            _state.update { st ->
                val stats = HomeStats(
                    internalSub = internalSub,
                    internalRatio = internalRatio,
                    diskName = extDisk?.name ?: "SD / Disk",
                    diskPath = extDisk?.absolutePath,
                    diskSub = diskSub,
                    diskRatio = diskRatio,
                    appSub = "$apps apps",
                    audioSub = fmt(audio),
                    docSub = fmt(doc),
                    imageSub = fmt(image),
                    recentSub = fmt(recent),
                    videoSub = fmt(video),
                    downloadSub = downloadSub,
                    homeFolderCount = folderCount
                )
                st.copy(
                    homeStats = stats,
                    topSub = if (st.homeMode) "$folderCount folders" else st.topSub
                )
            }
        }
    }

    fun showRecent() {
        dirLoadJob?.cancel()
        categoryLoadJob?.cancel()
        _state.update { it.copy(busyMessage = "Loading recent...") }
        viewModelScope.launch(Dispatchers.IO) {
            val res = ArrayList<File>()
            collectRecent(homeDir, System.currentTimeMillis() - 7L * 24 * 3600 * 1000, res, 0)
            lastSearchResults = res
            val metaMap = HashMap<String, PrivilegedEntry>(res.size)
            for (f in res) {
                metaMap[f.absolutePath] = PrivilegedEntry(
                    name = f.name,
                    path = f.absolutePath,
                    isDirectory = false,
                    size = f.length(),
                    lastModifiedMs = f.lastModified()
                )
            }
            val sorted = sortEntries(res, metaMap, _state.value.sortMode, _state.value.sortAsc)
            val page = BrowserPageState(
                transitionKey = "RECENT",
                dirPath = "RECENT",
                depth = 1,
                categoryMode = null,
                searchMode = true,
                searchBannerText = "Recent — ${res.size} results",
                entries = sorted,
                entryMeta = metaMap,
                isLoading = false
            )
            _state.update {
                it.copy(
                    busyMessage = null,
                    homeMode = false,
                    categoryMode = null,
                    searchMode = true,
                    selectionMode = false,
                    selectedPaths = emptySet(),
                    entryMeta = metaMap,
                    privilegedAccessHint = null,
                    mountInfo = null,
                    searchBannerText = "Recent — ${res.size} results",
                    topTitle = "Recent",
                    topSub = "${res.size} files",
                    crumbTitle = "Recent",
                    entries = sorted,
                    browserPage = page
                )
            }
        }
    }

    fun doSearch(query: String) {
        if (query.isBlank()) return
        dirLoadJob?.cancel()
        categoryLoadJob?.cancel()
        val root = if (_state.value.homeMode) homeDir else _state.value.currentDir
        _state.update { it.copy(busyMessage = "Searching...") }
        viewModelScope.launch(Dispatchers.IO) {
            val res = ArrayList<File>()
            findFiles(root, query.lowercase(Locale.US), res, 0)
            lastSearchResults = res
            val metaMap = HashMap<String, PrivilegedEntry>(res.size)
            for (f in res) {
                val isDir = f.isDirectory
                metaMap[f.absolutePath] = PrivilegedEntry(
                    name = f.name,
                    path = f.absolutePath,
                    isDirectory = isDir,
                    size = if (isDir) 0L else f.length(),
                    lastModifiedMs = f.lastModified()
                )
            }
            val sorted = sortEntries(res, metaMap, _state.value.sortMode, _state.value.sortAsc)
            val banner = "\"$query\" — ${res.size} results"
            val page = BrowserPageState(
                transitionKey = "SEARCH:$query",
                dirPath = root.absolutePath,
                depth = root.absolutePath.count { it == '/' } + 1,
                categoryMode = null,
                searchMode = true,
                searchBannerText = banner,
                entries = sorted,
                entryMeta = metaMap,
                isLoading = false
            )
            _state.update {
                it.copy(
                    busyMessage = null,
                    homeMode = false,
                    categoryMode = null,
                    searchMode = true,
                    selectionMode = false,
                    selectedPaths = emptySet(),
                    entryMeta = metaMap,
                    privilegedAccessHint = null,
                    searchBannerText = banner,
                    topTitle = "Search",
                    topSub = "${res.size} results",
                    crumbTitle = "Search",
                    entries = sorted,
                    browserPage = page
                )
            }
        }
    }

    fun exitSearch() {
        lastSearchResults = emptyList()
        val st = _state.value
        _state.update {
            it.copy(
                searchMode = false,
                searchBannerText = "",
                topTitle = if (st.homeMode) "Home" else st.currentDir.name.ifEmpty { "/" },
                crumbTitle = if (st.homeMode) "Home" else st.currentDir.absolutePath
            )
        }
        if (st.homeMode) {
            showHome()
        } else {
            loadDir(st.currentDir)
        }
    }

    // ---------- Selection & Clipboard ----------

    fun enterSelection(file: File) {
        _state.update {
            it.copy(
                selectionMode = true,
                selectedPaths = setOf(file.absolutePath)
            )
        }
    }

    fun toggleSelect(file: File) {
        val path = file.absolutePath
        _state.update { st ->
            val next = st.selectedPaths.toMutableSet()
            if (!next.add(path)) next.remove(path)
            st.copy(
                selectedPaths = next,
                selectionMode = next.isNotEmpty()
            )
        }
    }

    fun selectAll() {
        _state.update { st ->
            val all = st.entries.map { it.absolutePath }.toSet()
            st.copy(
                selectedPaths = all,
                selectionMode = all.isNotEmpty()
            )
        }
    }

    fun exitSelection() {
        _state.update { it.copy(selectionMode = false, selectedPaths = emptySet()) }
    }

    fun copySelected(cut: Boolean) {
        val paths = _state.value.selectedPaths.toList()
        if (paths.isEmpty()) return
        _state.update {
            it.copy(
                clipboardPaths = paths,
                clipboardCut = cut,
                selectionMode = false,
                selectedPaths = emptySet(),
                toastMessage = if (cut) "Ready to move — open destination & paste" else "Copied — open destination & paste"
            )
        }
    }

    fun copySingle(file: File, cut: Boolean) {
        _state.update {
            it.copy(
                clipboardPaths = listOf(file.absolutePath),
                clipboardCut = cut,
                selectionMode = false,
                selectedPaths = emptySet(),
                toastMessage = if (cut) "Ready to move — open destination & paste" else "Copied — open destination & paste"
            )
        }
    }

    fun clearClipboard() {
        _state.update { it.copy(clipboardPaths = emptyList()) }
    }

    fun doPaste() {
        val st = _state.value
        val srcFiles = st.clipboardPaths.map { File(it) }
        if (srcFiles.isEmpty()) return
        if (FileTaskManager.taskState.value?.isRunning == true) {
            showToast("Another file operation is already running")
            return
        }
        val dest = if (st.homeMode) st.homeDir else st.currentDir
        val destCanon = runCatching { dest.canonicalPath }.getOrDefault(dest.absolutePath)
        val hasInvalidNest = srcFiles.any { src ->
            if (!src.isDirectory) false
            else {
                val srcCanon = runCatching { src.canonicalPath }.getOrDefault(src.absolutePath)
                val prefix = if (srcCanon.endsWith(File.separator)) srcCanon else "$srcCanon${File.separator}"
                destCanon == srcCanon || destCanon.startsWith(prefix)
            }
        }
        if (hasInvalidNest) {
            showToast("Cannot paste a folder into itself")
            return
        }
        val cut = st.clipboardCut
        _state.update { it.copy(clipboardPaths = emptyList(), clipboardCut = false) }
        FileTaskManager.startCopyOrMove(ctx, srcFiles, dest, cut)
    }

    fun deleteFiles(files: List<File>) {
        if (files.isEmpty()) return
        _state.update { it.copy(busyMessage = "Deleting...") }
        viewModelScope.launch(Dispatchers.IO) {
            var fail = 0
            for (f in files) {
                if (!PrivilegedFs.deletePath(f.absolutePath)) fail++
            }
            invalidateDirCache()
            val msg = if (fail == 0) "Deleted" else "$fail items could not be deleted"
            _state.update {
                it.copy(
                    busyMessage = null,
                    selectionMode = false,
                    selectedPaths = emptySet(),
                    toastMessage = msg
                )
            }
            refreshCurrentDir()
        }
    }

    fun renameFile(file: File, newName: String) {
        if (newName.isBlank() || newName == file.name) return
        val parentPath = file.parentFile?.absolutePath ?: ""
        val dst = File(parentPath, newName)
        if (dst.exists()) {
            showToast("An item with this name already exists")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val ok = PrivilegedFs.renamePath(file.absolutePath, dst.absolutePath)
            if (ok) invalidateDirCache(parentPath)
            withContext(Dispatchers.Main) {
                if (ok) {
                    exitSelection()
                    refreshCurrentDir()
                    showToast("Renamed")
                } else {
                    showToast("Could not rename (check R/W permission)")
                }
            }
        }
    }

    fun zipFiles(files: List<File>, zipName: String) {
        if (files.isEmpty() || zipName.isBlank()) return
        val lower = zipName.lowercase(Locale.US)
        val finalName = if (lower.endsWith(".zip") || lower.endsWith(".7z")) zipName else "$zipName.zip"
        val baseDir = if (_state.value.homeMode) homeDir else _state.value.currentDir
        val out = File(baseDir, finalName)
        if (out.exists()) {
            showToast("A file with this name already exists")
            return
        }
        exitSelection()
        invalidateDirCache(baseDir.absolutePath)
        FileTaskManager.startCompress(ctx, files, out)
    }

    fun extractZip(zip: File, outDir: File, openAfter: Boolean = false) {
        exitSelection()
        invalidateDirCache(outDir.parentFile?.absolutePath)
        FileTaskManager.startExtract(ctx, zip, outDir, openAfter = openAfter)
    }

    fun createNewFolder(name: String) {
        if (name.isBlank()) return
        val base = if (_state.value.homeMode) homeDir else _state.value.currentDir
        val d = File(base, name)
        if (d.exists()) {
            showToast("An item with this name already exists")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val ok = PrivilegedFs.mkdirs(d.absolutePath)
            if (ok) invalidateDirCache(base.absolutePath)
            withContext(Dispatchers.Main) {
                if (ok) {
                    if (_state.value.homeMode) refreshHomeStats(force = true) else refreshCurrentDir()
                    showToast("Folder created")
                } else {
                    showToast("Could not create (check R/W permission)")
                }
            }
        }
    }

    fun createNewFile(name: String) {
        if (name.isBlank()) return
        val base = if (_state.value.homeMode) homeDir else _state.value.currentDir
        val f = File(base, name)
        if (f.exists()) {
            showToast("An item with this name already exists")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val ok = PrivilegedFs.createNewFile(f.absolutePath)
            if (ok) invalidateDirCache(base.absolutePath)
            withContext(Dispatchers.Main) {
                if (ok) {
                    if (_state.value.homeMode) refreshHomeStats(force = true) else refreshCurrentDir()
                    showToast("File created")
                } else {
                    showToast("Could not create (check R/W permission)")
                }
            }
        }
    }

    // ---------- View / Sort / Theme / Bookmarks ----------

    fun toggleGridMode(openHomeIfInHome: Boolean = false) {
        val next = !_state.value.gridMode
        prefs.edit().putBoolean("grid", next).apply()
        _state.update { it.copy(gridMode = next) }
        showToast(if (next) "Grid view" else "List view")
        if (_state.value.homeMode && openHomeIfInHome) {
            openDir(homeDir)
        }
    }

    fun setSortMode(mode: Int) {
        prefs.edit().putInt("sortMode", mode).apply()
        _state.update { it.copy(sortMode = mode) }
        resortCurrentEntries(mode, _state.value.sortAsc)
    }

    fun toggleSortOrder() {
        val next = !_state.value.sortAsc
        prefs.edit().putBoolean("sortAsc", next).apply()
        _state.update { it.copy(sortAsc = next) }
        resortCurrentEntries(_state.value.sortMode, next)
    }

    private fun resortCurrentEntries(mode: Int, asc: Boolean) {
        val st = _state.value
        if (st.homeMode) return
        if (st.entries.isEmpty()) {
            refreshCurrentDir()
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val sorted = sortEntries(st.entries, st.entryMeta, mode, asc)
            _state.update { cur ->
                cur.copy(
                    entries = sorted,
                    browserPage = cur.browserPage.copy(entries = sorted)
                )
            }
        }
    }

    fun toggleShowHidden() {
        val next = !_state.value.showHidden
        prefs.edit().putBoolean("showHidden", next).apply()
        _state.update { it.copy(showHidden = next) }
        refreshCurrentDir()
    }

    fun setThemeMode(mode: Int) {
        prefs.edit().putInt("theme", mode).apply()
        _state.update { it.copy(themeMode = mode) }
        Dbg.log("theme changed to $mode")
    }

    fun toggleHideRoot() {
        val next = !_state.value.hideRoot
        rootPrefs.edit().putBoolean("hide_root", next).apply()
        _state.update {
            it.copy(
                hideRoot = next,
                showNoRootDialog = false,
                toastMessage = if (next) "Root entry hidden" else "Root entry shown"
            )
        }
    }

    fun dismissNoRootDialog() {
        _state.update { it.copy(showNoRootDialog = false) }
    }

    fun addCurrentBookmark() {
        val st = _state.value
        val p = if (st.homeMode) st.homeDir.absolutePath else st.currentDir.absolutePath
        if (p in st.bookmarks) {
            showToast("Already in bookmarks")
            return
        }
        val updated = st.bookmarks + p
        saveBookmarks(updated)
        _state.update { it.copy(bookmarks = updated, toastMessage = "Added to bookmarks") }
    }

    fun removeBookmark(path: String) {
        val updated = _state.value.bookmarks.filterNot { it == path }
        saveBookmarks(updated)
        _state.update { it.copy(bookmarks = updated, toastMessage = "Removed") }
    }

    private fun loadBookmarks(): List<String> {
        val s = prefs.getString("bookmarks", "") ?: ""
        return s.split("\n").filter { it.isNotEmpty() }
    }

    private fun saveBookmarks(list: List<String>) {
        prefs.edit().putString("bookmarks", list.joinToString("\n")).apply()
    }

    // ---------- Info / About / Debug / Updates ----------

    fun showStorageInfo() {
        val msg = try {
            val st = StatFs(homeDir.absolutePath)
            val total = st.totalBytes
            val free = st.availableBytes
            "Total: ${FileUtils.formatSize(total)}\n" +
                "Free: ${FileUtils.formatSize(free)}\n" +
                "Used: ${FileUtils.formatSize(total - free)}\n\n" +
                "Storage path:\n${homeDir.absolutePath}"
        } catch (_: Exception) {
            showToast("Info not available")
            return
        }
        _state.update { it.copy(storageInfoText = msg) }
    }

    fun dismissStorageInfo() {
        _state.update { it.copy(storageInfoText = null) }
    }

    fun setShowAbout(show: Boolean) {
        _state.update { it.copy(showAboutDialog = show) }
    }

    fun openDebugLog() {
        viewModelScope.launch(Dispatchers.IO) {
            dumpDirState("homeDir", homeDir)
            dumpDirState("/storage/emulated/0", File("/storage/emulated/0"))
            dumpDirState("/sdcard", File("/sdcard"))
            dumpDirState("app external", ctx.getExternalFilesDir(null))
            Dbg.log("root: available=${RootHelper.available()} enabled=${RootHelper.isRootEnabled()} variant=${RootHelper.suVersion()}")
            val sz = ShizukuManager.status.value
            Dbg.log("shizuku: installed=${sz.installed} running=${sz.running} perm=${sz.permissionGranted} bound=${sz.serviceBound} uid=${sz.uid}")
            val text = Dbg.dump()
            _state.update { it.copy(debugLogText = text) }
        }
    }

    fun dismissDebugLog() {
        _state.update { it.copy(debugLogText = null) }
    }

    fun clearDebugLog() {
        Dbg.clear()
        _state.update { it.copy(debugLogText = Dbg.dump(), toastMessage = "Log cleared") }
    }

    private fun dumpDirState(label: String, dir: File?) {
        if (dir == null) {
            Dbg.log("$label: null")
            return
        }
        val list = try {
            dir.list()
        } catch (t: Throwable) {
            Dbg.log("$label: list() threw $t")
            return
        }
        Dbg.log("$label: path=${dir.absolutePath} exists=${dir.exists()} dir=${dir.isDirectory} canRead=${dir.canRead()} entries=${list?.size ?: "null"}")
    }

    fun checkUpdates(manual: Boolean) {
        if (manual) _state.update { it.copy(busyMessage = "Checking for updates…") }
        viewModelScope.launch {
            val info = UpdateChecker.check(ctx)
            if (manual) _state.update { it.copy(busyMessage = null) }
            if (info == null) {
                if (manual) {
                    showToast("You have the latest version (${UpdateChecker.currentVersion(ctx)})")
                }
            } else {
                _state.update { it.copy(pendingUpdate = info) }
            }
        }
    }

    fun dismissUpdateDialog() {
        _state.update { it.copy(pendingUpdate = null) }
    }

    fun downloadUpdate(info: UpdateInfo) {
        val url = info.apkUrl
        if (url == null) {
            try {
                val i = Intent(Intent.ACTION_VIEW, Uri.parse("${UpdateChecker.REPO}/releases")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(i)
            } catch (_: Exception) {
                showToast("Open ${UpdateChecker.REPO}/releases")
            }
            dismissUpdateDialog()
            return
        }
        dismissUpdateDialog()
        _state.update { it.copy(updateProgress = 0) }
        viewModelScope.launch(Dispatchers.IO) {
            var c: HttpURLConnection? = null
            val out = File(ctx.cacheDir, "CryndalFiles-${info.version}.apk")
            try {
                c = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "CryndalFiles")
                }
                val code = c.responseCode
                if (code != 200) throw IOException("HTTP $code")
                val total = c.contentLength.toLong()
                c.inputStream.use { input ->
                    FileOutputStream(out).use { fos ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt()
                                _state.update { it.copy(updateProgress = pct) }
                            }
                        }
                    }
                }
                _state.update { it.copy(updateProgress = null) }
                withContext(Dispatchers.Main) {
                    installApk(out)
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        updateProgress = null,
                        toastMessage = "Update download failed: ${e.message}"
                    )
                }
            } finally {
                c?.disconnect()
            }
        }
    }

    private fun installApk(f: File) {
        if (!f.exists() || f.length() == 0L) {
            showToast("Downloaded file is empty")
            return
        }
        ApkInstallController.startInstall(ctx, f, f.name)
    }

    // ---------- Helpers ----------

    private fun sortEntries(
        list: List<File>,
        meta: Map<String, PrivilegedEntry>,
        mode: Int,
        asc: Boolean
    ): List<File> {
        return list.sortedWith { a, b ->
            val ma = meta[a.absolutePath]
            val mb = meta[b.absolutePath]
            val da = ma?.isDirectory ?: a.isDirectory
            val db = mb?.isDirectory ?: b.isDirectory
            if (da != db) return@sortedWith if (da) -1 else 1
            val r = when (mode) {
                1 -> {
                    val x = if (da) 0L else (ma?.size ?: a.length())
                    val y = if (db) 0L else (mb?.size ?: b.length())
                    x.compareTo(y)
                }
                2 -> (ma?.lastModifiedMs ?: a.lastModified()).compareTo(mb?.lastModifiedMs ?: b.lastModified())
                3 -> {
                    val e = FileUtils.ext(a).compareTo(FileUtils.ext(b), ignoreCase = true)
                    if (e != 0) e else a.name.compareTo(b.name, ignoreCase = true)
                }
                else -> a.name.compareTo(b.name, ignoreCase = true)
            }
            if (asc) r else -r
        }
    }

    private fun countDirs(dir: File?): Int {
        val files = dir?.listFiles() ?: return 0
        return files.count { it.isDirectory && !it.name.startsWith(".") }
    }

    private fun scanStats(dir: File?, maxDepth: Int, maxFiles: Int): LongArray {
        val out = longArrayOf(0L, 0L)
        if (dir == null || !dir.exists()) return out
        scanStatsRec(dir, out, 0, maxDepth, maxFiles)
        return out
    }

    private fun scanStatsRec(dir: File, out: LongArray, depth: Int, maxDepth: Int, maxFiles: Int) {
        if (depth > maxDepth || out[0] > maxFiles) return
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (f.isDirectory) {
                if (!f.name.startsWith(".")) scanStatsRec(f, out, depth + 1, maxDepth, maxFiles)
            } else {
                out[0]++
                out[1] += f.length()
            }
            if (out[0] > maxFiles) return
        }
    }

    private fun scanRecent(dir: File, cutoff: Long): LongArray {
        val out = longArrayOf(0L, 0L)
        scanRecentRec(dir, cutoff, out, 0)
        return out
    }

    private fun scanRecentRec(dir: File, cutoff: Long, out: LongArray, depth: Int) {
        if (depth > 6 || out[0] > 2000) return
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (f.isDirectory) {
                if (!f.name.startsWith(".")) scanRecentRec(f, cutoff, out, depth + 1)
            } else if (f.lastModified() >= cutoff) {
                out[0]++
                out[1] += f.length()
            }
            if (out[0] > 2000) return
        }
    }

    private fun collectRecent(dir: File, cutoff: Long, out: MutableList<File>, depth: Int) {
        if (depth > 6 || out.size >= 2000) return
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (f.isDirectory) collectRecent(f, cutoff, out, depth + 1)
            else if (f.lastModified() >= cutoff) out.add(f)
            if (out.size >= 3000) return
        }
    }

    private fun findFiles(dir: File, q: String, out: MutableList<File>, depth: Int) {
        if (out.size >= 3000 || depth > 30) return
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (f.name.lowercase(Locale.US).contains(q)) out.add(f)
            if (out.size >= 3000) return
            if (f.isDirectory && !f.name.startsWith(".")) {
                findFiles(f, q, out, depth + 1)
            }
        }
    }
}
