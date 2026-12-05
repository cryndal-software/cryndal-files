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
import com.cryndal.files.data.ArchiveHelper
import com.cryndal.files.data.Dbg
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.RootHelper
import com.cryndal.files.data.UpdateChecker
import com.cryndal.files.data.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    val diskName: String = "disk",
    val diskPath: String? = null,
    val diskSub: String = "N/A",
    val appSub: String = "N/A",
    val audioSub: String = "N/A",
    val docSub: String = "N/A",
    val imageSub: String = "N/A",
    val recentSub: String = "N/A",
    val videoSub: String = "N/A",
    val downloadSub: String = "N/A",
    val homeFolderCount: Int = 0
)

data class MainUiState(
    val homeMode: Boolean = true,
    val currentDir: File = FileUtils.defaultHomeDir(),
    val homeDir: File = FileUtils.defaultHomeDir(),
    val entries: List<File> = emptyList(),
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
            hasAccess = checkAccess()
        )
    )
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    private var lastSearchResults: List<File> = emptyList()

    init {
        Dbg.init(ctx)
        Dbg.log("MainViewModel initialized | sdk=${Build.VERSION.SDK_INT} | homeDir=$homeDir")
        if (!checkAccess()) {
            _state.update { it.copy(showStoragePermissionDialog = true) }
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
        _state.update { it.copy(hasAccess = access) }
        if (access) {
            if (_state.value.homeMode) refreshHomeStats()
            else refreshCurrentDir()
        }
    }

    fun dismissStoragePermissionDialog() {
        _state.update { it.copy(showStoragePermissionDialog = false) }
    }

    fun showHome() {
        _state.update {
            it.copy(
                homeMode = true,
                selectionMode = false,
                selectedPaths = emptySet(),
                searchMode = false,
                searchBannerText = "",
                topTitle = "Home",
                crumbTitle = "Home"
            )
        }
        refreshHomeStats()
    }

    fun openDir(dir: File?) {
        if (dir == null) {
            showToast("Folder not available")
            return
        }
        if (dir.absolutePath == "/" && !RootHelper.available()) {
            _state.update { it.copy(showNoRootDialog = true) }
            return
        }
        loadDir(dir)
    }

    fun loadDir(dir: File) {
        val target = when {
            !dir.exists() -> {
                showToast("Folder not found")
                homeDir
            }
            !dir.isDirectory -> dir.parentFile ?: homeDir
            else -> dir
        }
        prefs.edit().putString("lastDir", target.absolutePath).apply()
        _state.update {
            it.copy(
                homeMode = false,
                currentDir = target,
                searchMode = false,
                searchBannerText = "",
                selectionMode = false,
                selectedPaths = emptySet(),
                topTitle = target.name.ifEmpty { "/" },
                crumbTitle = target.name.ifEmpty { "/" }
            )
        }
        refreshCurrentDir()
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
        val parent = st.currentDir.parentFile
        if (parent != null && st.currentDir.absolutePath != "/") {
            loadDir(parent)
        } else {
            showHome()
        }
        return true
    }

    fun refreshCurrentDir() {
        val st = _state.value
        if (st.homeMode) {
            refreshHomeStats()
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val list = if (st.searchMode) {
                lastSearchResults
            } else if (st.currentDir.absolutePath == "/" && RootHelper.available()) {
                RootHelper.listAsRoot("/")?.map { File("/", it) } ?: emptyList()
            } else {
                val files = st.currentDir.listFiles()
                if (files == null) {
                    val msg = if (checkAccess()) "This folder cannot be read"
                    else "Storage permission needed — grant 'All files access' in Settings, then try again"
                    withContext(Dispatchers.Main) { showToast(msg) }
                    emptyList()
                } else {
                    files.filter { st.showHidden || !it.name.startsWith(".") }
                }
            }
            val sorted = sortEntries(list, st.sortMode, st.sortAsc)
            val folderCount = if (st.searchMode) sorted.size else countDirs(st.currentDir)
            val sub = if (st.searchMode) "${sorted.size} results" else "$folderCount folders"
            _state.update {
                it.copy(
                    entries = sorted,
                    topSub = sub
                )
            }
        }
    }

    fun refreshHomeStats() {
        viewModelScope.launch(Dispatchers.IO) {
            val internalSub = try {
                val st = StatFs(homeDir.absolutePath)
                val total = st.totalBytes
                val free = st.availableBytes
                "${FileUtils.formatSize(total - free)} / ${FileUtils.formatSize(total)}"
            } catch (_: Exception) {
                "N/A"
            }

            val extDisk = FileUtils.findExternalDisk()
            val diskSub = if (extDisk != null) {
                try {
                    val ds = StatFs(extDisk.absolutePath)
                    val t2 = ds.totalBytes
                    val f2 = ds.availableBytes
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

            _state.update { st ->
                val stats = HomeStats(
                    internalSub = internalSub,
                    diskName = extDisk?.name ?: "disk",
                    diskPath = extDisk?.absolutePath,
                    diskSub = diskSub,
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
        _state.update { it.copy(busyMessage = "Loading recent...") }
        viewModelScope.launch(Dispatchers.IO) {
            val res = ArrayList<File>()
            collectRecent(homeDir, System.currentTimeMillis() - 7L * 24 * 3600 * 1000, res, 0)
            lastSearchResults = res
            val sorted = sortEntries(res, _state.value.sortMode, _state.value.sortAsc)
            _state.update {
                it.copy(
                    busyMessage = null,
                    homeMode = false,
                    searchMode = true,
                    selectionMode = false,
                    selectedPaths = emptySet(),
                    searchBannerText = "Recent — ${res.size} results",
                    topTitle = "Recent",
                    topSub = "${res.size} files",
                    crumbTitle = "Recent",
                    entries = sorted
                )
            }
        }
    }

    fun doSearch(query: String) {
        if (query.isBlank()) return
        val root = if (_state.value.homeMode) homeDir else _state.value.currentDir
        _state.update { it.copy(busyMessage = "Searching...") }
        viewModelScope.launch(Dispatchers.IO) {
            val res = ArrayList<File>()
            findFiles(root, query.lowercase(Locale.US), res, 0)
            lastSearchResults = res
            val sorted = sortEntries(res, _state.value.sortMode, _state.value.sortAsc)
            _state.update {
                it.copy(
                    busyMessage = null,
                    homeMode = false,
                    searchMode = true,
                    selectionMode = false,
                    selectedPaths = emptySet(),
                    searchBannerText = "\"$query\" — ${res.size} results",
                    topTitle = "Search",
                    topSub = "${res.size} results",
                    crumbTitle = "Search",
                    entries = sorted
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
                crumbTitle = if (st.homeMode) "Home" else st.currentDir.name.ifEmpty { "/" }
            )
        }
        refreshCurrentDir()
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
                toastMessage = if (cut) "Ready to move — paste now" else "Copied — paste now"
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
                toastMessage = if (cut) "Ready to move — paste now" else "Copied — paste now"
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
        val dest = if (st.homeMode) st.homeDir else st.currentDir
        val cut = st.clipboardCut
        _state.update { it.copy(busyMessage = if (cut) "Moving..." else "Copying...") }

        viewModelScope.launch(Dispatchers.IO) {
            var ok = 0
            var fail = 0
            for (s in srcFiles) {
                try {
                    val target = FileUtils.uniqueFile(File(dest, s.name))
                    if (cut) {
                        val sameDir = s.parentFile?.absolutePath == dest.absolutePath
                        if (sameDir || !s.renameTo(target)) {
                            FileUtils.copyRec(s, target)
                            FileUtils.deleteRec(s)
                        }
                    } else {
                        FileUtils.copyRec(s, target)
                    }
                    ok++
                } catch (_: Exception) {
                    fail++
                }
            }
            val verb = if (cut) "moved" else "copied"
            val msg = if (fail == 0) "$ok items $verb done" else "$ok succeeded, $fail failed"
            _state.update {
                it.copy(
                    busyMessage = null,
                    clipboardPaths = if (cut) emptyList() else it.clipboardPaths,
                    toastMessage = msg
                )
            }
            refreshCurrentDir()
        }
    }

    fun deleteFiles(files: List<File>) {
        if (files.isEmpty()) return
        _state.update { it.copy(busyMessage = "Deleting...") }
        viewModelScope.launch(Dispatchers.IO) {
            var fail = 0
            for (f in files) {
                if (!FileUtils.deleteRec(f)) fail++
            }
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
        val dst = File(file.parentFile, newName)
        if (dst.exists()) {
            showToast("An item with this name already exists")
            return
        }
        if (file.renameTo(dst)) {
            exitSelection()
            refreshCurrentDir()
            showToast("Renamed")
        } else {
            showToast("Could not rename")
        }
    }

    fun zipFiles(files: List<File>, zipName: String) {
        if (files.isEmpty() || zipName.isBlank()) return
        val finalName = if (zipName.lowercase(Locale.US).endsWith(".zip")) zipName else "$zipName.zip"
        val baseDir = if (_state.value.homeMode) homeDir else _state.value.currentDir
        val out = File(baseDir, finalName)
        if (out.exists()) {
            showToast("A file with this name already exists")
            return
        }
        _state.update { it.copy(busyMessage = "Creating zip...") }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                ArchiveHelper.zipFiles(files, out)
                _state.update {
                    it.copy(
                        busyMessage = null,
                        selectionMode = false,
                        selectedPaths = emptySet(),
                        toastMessage = "Created: $finalName"
                    )
                }
                refreshCurrentDir()
            } catch (e: Exception) {
                _state.update { it.copy(busyMessage = null, toastMessage = "Failed: ${e.message}") }
            }
        }
    }

    fun extractZip(zip: File, outDir: File, openAfter: Boolean = false) {
        _state.update { it.copy(busyMessage = "Extracting...") }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                ArchiveHelper.extractZip(zip, outDir)
                _state.update {
                    it.copy(
                        busyMessage = null,
                        selectionMode = false,
                        selectedPaths = emptySet(),
                        toastMessage = if (openAfter) "Extracted" else "Extracted to ${outDir.name}"
                    )
                }
                if (openAfter) {
                    loadDir(outDir)
                } else {
                    refreshCurrentDir()
                }
            } catch (e: Exception) {
                _state.update { it.copy(busyMessage = null, toastMessage = "Failed: ${e.message}") }
            }
        }
    }

    fun createNewFolder(name: String) {
        if (name.isBlank()) return
        val base = if (_state.value.homeMode) homeDir else _state.value.currentDir
        val d = File(base, name)
        if (d.exists()) {
            showToast("An item with this name already exists")
            return
        }
        if (d.mkdirs()) {
            if (_state.value.homeMode) refreshHomeStats() else refreshCurrentDir()
            showToast("Folder created")
        } else {
            showToast("Could not create")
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
        try {
            if (f.createNewFile()) {
                if (_state.value.homeMode) refreshHomeStats() else refreshCurrentDir()
                showToast("File created")
            } else {
                showToast("Could not create")
            }
        } catch (e: IOException) {
            showToast("Could not create: ${e.message}")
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
        } else {
            refreshCurrentDir()
        }
    }

    fun setSortMode(mode: Int) {
        prefs.edit().putInt("sortMode", mode).apply()
        _state.update { it.copy(sortMode = mode) }
        refreshCurrentDir()
    }

    fun toggleSortOrder() {
        val next = !_state.value.sortAsc
        prefs.edit().putBoolean("sortAsc", next).apply()
        _state.update { it.copy(sortAsc = next) }
        refreshCurrentDir()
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
            _state.update { it.copy(busyMessage = null) }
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
        try {
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(
                    FileProviderLite.uriFor(ctx, f),
                    "application/vnd.android.package-archive"
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(i)
        } catch (e: Exception) {
            showToast("Could not open the installer: ${e.message}")
        }
    }

    // ---------- Helpers ----------

    private fun sortEntries(list: List<File>, mode: Int, asc: Boolean): List<File> {
        return list.sortedWith { a, b ->
            val da = a.isDirectory
            val db = b.isDirectory
            if (da != db) return@sortedWith if (da) -1 else 1
            val r = when (mode) {
                1 -> {
                    val x = if (da) 0L else a.length()
                    val y = if (db) 0L else b.length()
                    x.compareTo(y)
                }
                2 -> a.lastModified().compareTo(b.lastModified())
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
