package dev.glowcow.mnt.ui.files

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.glowcow.mnt.AppContainer
import dev.glowcow.mnt.archive.ArchiveException
import dev.glowcow.mnt.archive.Archives
import dev.glowcow.mnt.archive.Reason
import dev.glowcow.mnt.Haptics
import dev.glowcow.mnt.data.AppSettings
import dev.glowcow.mnt.files.Clip
import dev.glowcow.mnt.files.Conflict
import dev.glowcow.mnt.files.Facts
import dev.glowcow.mnt.files.Holds
import dev.glowcow.mnt.files.Listing
import dev.glowcow.mnt.files.Node
import dev.glowcow.mnt.files.Paths
import dev.glowcow.mnt.files.Remote
import dev.glowcow.mnt.files.SortBy
import dev.glowcow.mnt.files.Transfer
import dev.glowcow.mnt.files.TransferProgress
import dev.glowcow.mnt.files.Unpacking
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException

/** What a folder's page shows. */
sealed interface FolderContent {
    data object Loading : FolderContent

    /** The folder cannot be read: it is gone, or the system keeps it shut. */
    data object Closed : FolderContent

    /** An archive that is read through to learn what it holds, about [seconds] long: asked about first. */
    class Slow(val seconds: Long) : FolderContent

    class Listed(val nodes: List<Node>) : FolderContent
}

/** A step of the way down to a folder. */
class Crumb(val label: String, val path: String)

/** What the details sheet tells about the chosen items. */
class Details(val bytes: Long, val items: Long)

class FolderViewModel(val path: String, private val container: AppContainer) : ViewModel() {
    // What the folder holds as read from the store; null until read, and empty with [closed] when it cannot be.
    private val read = MutableStateFlow<List<Node>?>(null)
    private val closed = MutableStateFlow(false)
    private val slow = MutableStateFlow<Long?>(null)

    val settings: StateFlow<AppSettings> = container.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val content: StateFlow<FolderContent> = combine(read, closed, slow, settings) { nodes, closed, slow, current ->
        when {
            slow != null -> FolderContent.Slow(slow)
            closed -> FolderContent.Closed
            nodes == null -> FolderContent.Loading
            else -> FolderContent.Listed(Listing.arrange(nodes, current.sortBy, current.sortDescending, current.showHidden))
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, FolderContent.Loading)

    /** What each folder of the list holds, by its path; a folder is missing until it is counted. */
    val holds = MutableStateFlow<Map<String, Holds>>(emptyMap())
    private var counting: Job? = null

    /** Paths of the rows that are ticked. */
    val selection = MutableStateFlow<Set<String>>(emptySet())
    private var before = emptySet<String>()

    val progress: StateFlow<TransferProgress?> = container.transfers.progress
    val clip: StateFlow<Clip?> = container.transfers.clip

    // The place outside the phone's file system this folder lies in; null on the phone and its drives.
    private val remote = Remote.id(path)

    /** The archive this folder lies in; null outside archives. */
    val archive: String? = Archives.of(path)

    // A server or a device: a place reached over a wire, where every question is a trip.
    private val far = remote != null && archive == null

    /** How far the archive is read through to learn what it holds, 0–1; null when it is not being read. */
    val reading: StateFlow<Float?> = remote?.let { container.archives.store(it)?.reading } ?: MutableStateFlow(null)

    /** False inside an archive: nothing can be made, renamed, moved or deleted there. */
    val writes: Boolean = container.files.writes(path)

    /** How far a file of the archive is copied out for another app to open, 0–1; null when none is. */
    val opening = MutableStateFlow<Float?>(null)
    private var openJob: Job? = null

    /** The volume by its name, or the folder's own name below it. */
    val title: String
    val crumbs: List<Crumb>

    init {
        crumbs = crumbs(path)
        title = crumbs.lastOrNull()?.label ?: path
        // A transfer that ends anywhere may have changed what is here.
        viewModelScope.launch { container.transfers.changes.collect { reload() } }
    }

    // In an archive, the way to the archive comes first, then the archive by its name, then the folders inside.
    private fun crumbs(path: String): List<Crumb> {
        val archive = Archives.of(path)
        val root = if (archive != null) Archives.root(archive) else container.roots.of(path)?.path
        val head = if (archive != null) crumbs(Paths.parent(archive)) + Crumb(Paths.name(archive), root!!) else listOfNotNull(container.roots.of(path)?.let { Crumb(it.label, it.path) })
        val steps = path.removePrefix(root.orEmpty()).split('/').filter { it.isNotEmpty() }
        var at = root.orEmpty()
        return head + steps.map { step ->
            at = Paths.child(at.ifEmpty { "/" }, step)
            Crumb(step, at)
        }
    }

    fun reload() {
        // A first reading still under way goes on: an archive read through would start again.
        if (read.value == null && slow.value == null && counting?.isActive == true) return
        counting?.cancel()
        counting = viewModelScope.launch {
            // A big stream is read through only once the user agrees to wait.
            slow.value = remote?.takeIf { archive != null }?.let { container.archives.store(it)?.slow() }
            if (slow.value != null) return@launch
            val started = System.nanoTime()
            val nodes = container.files.list(path)
            // A server's top folder opened the first time is the server reached, or not.
            if (read.value == null && far && path == Remote.root(remote!!)) {
                if (nodes == null) container.haptics.done(false) else if ((System.nanoTime() - started) / 1_000_000 >= Haptics.WAIT_MS) container.haptics.done(true)
            }
            val hidden = container.settings.settings.first().showHidden
            // Looking into every folder of a place on the network would take as many trips there.
            val folders = if (!far) nodes.orEmpty().filter { it.directory } else emptyList()
            // The list waits a moment for its folders to be counted, so it shows up whole instead of
            // changing line by line; what takes longer comes after it, all at once.
            val counted = HashMap<String, Holds>()
            val whole = withTimeoutOrNull(COUNT_WAIT_MS) { count(folders, hidden, counted) } != null
            holds.value = holds.value.filterKeys { known -> folders.any { it.path == known } } + counted
            closed.value = nodes == null
            read.value = nodes.orEmpty()
            // What is no longer here cannot stay ticked.
            selection.value = selection.value.intersect(nodes.orEmpty().mapTo(HashSet()) { it.path })
            if (!whole) {
                count(folders.filter { it.path !in counted }, hidden, counted)
                holds.value = counted.toMap()
            }
        }
    }

    // A few folders at a time: reading them side by side takes as long as the slowest, not as all of them.
    private suspend fun count(folders: List<Node>, hidden: Boolean, into: MutableMap<String, Holds>) {
        for (batch in folders.chunked(COUNT_AT_ONCE)) {
            val counted = coroutineScope {
                batch.map { folder ->
                    async {
                        val inside = container.files.list(folder.path)?.filter { hidden || !it.hidden } ?: return@async null
                        val within = inside.count { it.directory }
                        folder.path to Holds(files = inside.size - within, folders = within)
                    }
                }.awaitAll()
            }
            into += counted.filterNotNull()
        }
    }

    fun toggle(path: String) {
        selection.value = selection.value.let { if (path in it) it - path else it + path }
    }

    /** Ticks every row; with every row ticked, goes back to what was ticked before. */
    fun selectAll() {
        val all = (content.value as? FolderContent.Listed)?.nodes.orEmpty().mapTo(HashSet()) { it.path }
        if (selection.value == all) {
            selection.value = before.intersect(all)
        } else {
            before = selection.value
            selection.value = all
        }
    }

    fun clearSelection() {
        selection.value = emptySet()
    }

    /** The ticked rows, in the order of the list. */
    fun selected(): List<Node> = (content.value as? FolderContent.Listed)?.nodes.orEmpty().filter { it.path in selection.value }

    /** Takes the ticked rows to be pasted elsewhere. */
    fun pick(move: Boolean) {
        container.transfers.clip.value = Clip(selected().map { it.path }, move, extract = !writes)
        clearSelection()
    }

    /** Takes the ticked rows to be packed elsewhere into an archive called [name]. */
    fun pickZip(name: String) {
        container.transfers.clip.value = Clip(selected().map { it.path }, move = false, zip = if (name.endsWith(ZIP, ignoreCase = true)) name else name + ZIP)
        clearSelection()
    }

    /** The name offered for an archive of the ticked rows: that of the one, or of this folder for several. */
    fun zipName(): String {
        val one = selected().singleOrNull()
        val stem = when {
            one == null -> title
            one.directory || Paths.extension(one.name).isEmpty() -> one.name
            else -> one.name.substringBeforeLast('.')
        }
        return stem + ZIP
    }

    fun dropClip() {
        container.transfers.clip.value = null
    }

    /** How many of the items to paste would land on a name that is taken here. */
    fun conflicts(clip: Clip): Int {
        // An archive takes a spare name instead.
        if (clip.zip != null) return 0
        val here = taken()
        return clip.paths.count { Paths.parent(it) != path && Paths.name(it).lowercase() in here }
    }

    /** False when another transfer is running. */
    fun paste(conflict: Conflict): Boolean {
        val clip = clip.value ?: return true
        val taken = taken()
        val started = clip.zip?.let { container.transfers.zip(clip.paths, Paths.child(path, Paths.free(it) { name -> name.lowercase() in taken })) }
            ?: container.transfers.copy(clip.paths, path, clip.move, conflict)
        if (!started) return false
        dropClip()
        return true
    }

    /** Whether what is deleted here can go to a bin: on the phone's own storage always, elsewhere when the setting says so. */
    fun binned(): Boolean = remote == null && (container.volumes.of(path)?.primary == true || settings.value.binExternal)

    /** Whether what lies here can be given another name. */
    fun renames(): Boolean = container.files.renames(path)

    /** Why this folder of a place on the network could not be read, in that place's own words. */
    fun reason(): String? = remote?.takeIf { far }?.let { container.remotes.error(it) }

    /** Whether the server turned away for showing a certificate other than the one trusted. */
    fun certificateChanged(): Boolean = remote?.takeIf { far }?.let { container.remotes.changed(it) } != null

    /** Reads the archive through, however long that takes. */
    fun agree() {
        remote?.let { container.archives.store(it)?.agree() }
        reload()
    }

    /** Why the archive this folder lies in could not be read. */
    fun refused(): Reason? = remote?.let { container.archives.store(it)?.error?.reason }

    /** Whether every ticked row is an archive that can be unpacked here. */
    fun unpacks(): Boolean = writes && selected().let { chosen -> chosen.isNotEmpty() && chosen.all { !it.directory && Archives.opens(it.name) } }

    /** Unpacks the ticked archives here, each into a new folder named after it; false when another transfer is running. */
    fun unpack(): Boolean {
        val taken = taken().toMutableSet()
        val archives = selected().filter { !it.directory && Archives.opens(it.name) }.map { node ->
            val stem = Archives.stem(node.name)
            val name = Paths.free(stem) { it.lowercase() in taken }.also { taken += it.lowercase() }
            Unpacking(Archives.root(node.path), stem, Paths.child(path, name))
        }
        if (!container.transfers.unpack(archives)) return false
        clearSelection()
        return true
    }

    /**
     * Copies a file of the archive out to the cache for another app to open; [onDone] gets the copy, or why there
     * is none. The bar shows the way through the archive to the file first, then the copy.
     */
    fun openOutside(node: Node, onDone: (path: String?, refused: Reason?) -> Unit) {
        openJob?.cancel()
        openJob = viewModelScope.launch {
            opening.value = 0f
            val target = File(container.cache, "$OPENED/${node.path.hashCode().toUInt()}/${node.name}")
            val watching = remote?.let { container.archives.store(it) }?.let { store -> launch { store.reaching.collect { done -> if (done != null) opening.value = done } } }
            val result = try {
                // Interruptible: Stop lets go of a long way through the archive at once.
                runInterruptible(Dispatchers.IO) {
                    target.parentFile?.mkdirs()
                    container.files.read(node.path).use { input ->
                        target.outputStream().use { output ->
                            val buffer = ByteArray(BUFFER)
                            var done = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                done += count
                                if (node.size > 0) opening.value = (done.toFloat() / node.size).coerceAtMost(1f)
                            }
                        }
                    }
                }
                target.path to null
            } catch (error: ArchiveException) {
                target.delete()
                null to error.reason
            } catch (_: IOException) {
                target.delete()
                null to Reason.BROKEN
            } catch (error: CancellationException) {
                withContext(NonCancellable + Dispatchers.IO) { target.delete() }
                throw error
            } finally {
                watching?.cancel()
                opening.value = null
            }
            onDone(result.first, result.second)
        }
    }

    fun stopOpening() {
        openJob?.cancel()
    }

    /** Into the bin, or [forGood] — also where there is no bin. */
    fun delete(forGood: Boolean): Boolean {
        val paths = selected().map { it.path }
        if (!(if (forGood || !binned()) container.transfers.delete(paths) else container.transfers.discard(paths))) return false
        clearSelection()
        return true
    }

    fun names(): Set<String> = read.value.orEmpty().mapTo(HashSet()) { it.name }

    // The names here in lower case: the phone's storage and a card take names that differ in case alone for one.
    private fun taken(): Set<String> = read.value.orEmpty().mapTo(HashSet()) { it.name.lowercase() }

    fun createFolder(name: String, onDone: (Boolean) -> Unit) = viewModelScope.launch {
        onDone(container.files.mkdir(Paths.child(path, name)))
        reload()
    }

    fun rename(node: Node, name: String, onDone: (Boolean) -> Unit) = viewModelScope.launch {
        onDone(container.files.rename(node.path, Paths.child(path, name)))
        clearSelection()
        reload()
    }

    suspend fun details(nodes: List<Node>): Details {
        val transfer = Transfer(container.files)
        return Details(nodes.sumOf { transfer.bytes(it.path) }, nodes.sumOf { transfer.count(it.path) })
    }

    suspend fun facts(node: Node): Facts? = container.files.facts(node.path)

    fun display(path: String): String = container.roots.display(path)

    fun stop() = container.transfers.stop()

    fun setSort(by: SortBy, descending: Boolean) = viewModelScope.launch { container.settings.setSort(by, descending) }

    fun togglePinned() = viewModelScope.launch { container.settings.togglePinned(path) }

    companion object {
        private const val COUNT_WAIT_MS = 150L
        private const val COUNT_AT_ONCE = 16
        private const val ZIP = ".zip"
        private const val BUFFER = 256 * 1024

        /** The folder of the cache that files of archives are copied out to for other apps; emptied when the app starts. */
        const val OPENED = "open"
    }
}
