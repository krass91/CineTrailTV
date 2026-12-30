package com.cinetrail.tv.player

import android.content.Context
import android.util.Log
import com.cinetrail.tv.BuildConfig
import com.cinetrail.tv.data.TorrentPhase
import com.cinetrail.tv.data.TorrentStreamState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.libtorrent4j.AlertListener
import org.libtorrent4j.AnnounceEntry
import org.libtorrent4j.FileStorage
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.PeerBanAlert
import org.libtorrent4j.alerts.PeerDisconnectedAlert
import org.libtorrent4j.alerts.PeerErrorAlert
import org.libtorrent4j.alerts.TorrentPausedAlert
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

/**
 * Built-in BitTorrent streaming engine for Torrentio-style addons.
 *
 * libtorrent4j downloads only the selected video file in playback order (sparse storage) and this
 * class exposes it to ExoPlayer through a Range-capable HTTP server bound to 127.0.0.1. One
 * torrent is active at a time; stopping playback closes the session and removes the cache files.
 */
class TorrentStreamer(context: Context) {

    private val cacheRoot = File(context.applicationContext.cacheDir, "torrent_stream")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runCounter = AtomicInteger(0)
    private val nextDemandId = AtomicInteger(0)

    private val _state = MutableStateFlow(TorrentStreamState(phase = TorrentPhase.IDLE))
    val state: StateFlow<TorrentStreamState> = _state.asStateFlow()

    private val lock = Any()
    @Volatile
    private var activeRun: TorrentRun? = null
    private var job: Job? = null

    /**
     * Starts streaming a torrent. [fileIdx] is the Stremio zero-based file index returned by the
     * addon (Torrentio); when it is null or invalid the largest video file is picked automatically.
     */
    fun start(infoHash: String, fileIdx: Int?, trackers: List<String> = emptyList()) {
        val hash = normalizeHash(infoHash)
        if (hash == null || hash.length != 40) {
            _state.value = TorrentStreamState(phase = TorrentPhase.ERROR, message = "Invalid info hash")
            return
        }
        val run = TorrentRun(
            id = runCounter.incrementAndGet(),
            hash = hash,
            requestedFileIdx = fileIdx,
            dir = File(cacheRoot, "run_${runCounter.get()}")
        )
        val previous: TorrentRun?
        synchronized(lock) {
            previous = activeRun
            previous?.active = false
            activeRun = run
            job?.cancel()
            job = scope.launch {
                try {
                    prepareAndServe(run, trackers)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    Log.w(TAG, "Torrent failed: ${error.message}")
                    if (activeRun === run) {
                        run.active = false
                        _state.value = TorrentStreamState(
                            phase = TorrentPhase.ERROR,
                            message = error.message ?: "Torrent error"
                        )
                    }
                } finally {
                    if (!run.active || activeRun !== run) shutdownRun(run, deleteFiles = true)
                }
            }
        }
        if (previous != null) {
            cleanupScope.launch { shutdownRun(previous, deleteFiles = true) }
        }
    }

    fun stop() {
        val run: TorrentRun?
        synchronized(lock) {
            run = activeRun
            activeRun = null
            job?.cancel()
            job = null
            if (run != null) run.active = false
        }
        _state.value = TorrentStreamState(phase = TorrentPhase.IDLE)
        if (run != null) cleanupScope.launch { shutdownRun(run, deleteFiles = true) }
    }

    // -----------------------------------------------------------------------------------------
    // Torrent preparation
    // -----------------------------------------------------------------------------------------

    private suspend fun prepareAndServe(run: TorrentRun, extraTrackers: List<String>) {
        updateState(run) { TorrentStreamState(phase = TorrentPhase.CONNECTING) }
        deleteRecursively(run.dir)
        run.dir.mkdirs()

        val trackers = (DEFAULT_TRACKERS + extraTrackers).map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val magnet = buildMagnet(run.hash, trackers)

        // 1) Fetch the torrent metadata in a short-lived session. Keeping this separate from the
        // streaming session makes sure the streaming torrent is added fresh with our sequential
        // flags and file priorities already applied (libtorrent ignores those on duplicate add).
        updateState(run) { TorrentStreamState(phase = TorrentPhase.METADATA) }
        val metadata = fetchMetadata(run, magnet)
        if (!run.active) throw CancellationException("Stopped")
        if (metadata == null || metadata.isEmpty()) {
            throw IOException("No peers found for this torrent (metadata timeout)")
        }
        val info: TorrentInfo = try {
            TorrentInfo.bdecode(metadata) ?: TorrentInfo(metadata)
        } catch (first: Throwable) {
            try {
                TorrentInfo(metadata)
            } catch (second: Throwable) {
                throw IOException("Invalid torrent metadata", second)
            }
        }
        val files = info.files()
        val fileIndex = pickFile(info, run.requestedFileIdx)
        if (fileIndex < 0) throw IOException("No playable file in this torrent")
        val fileSize = files.fileSize(fileIndex)
        if (fileSize <= 0L) throw IOException("The selected file is empty")
        val fileName = files.filePath(fileIndex)

        run.torrentInfo = info
        run.fileIndex = fileIndex
        run.fileSize = fileSize
        run.fileName = fileName
        run.firstPieceIndex = runCatching { info.mapFile(fileIndex, 0L, 1).piece() }.getOrDefault(0)

        // 2) Streaming session: only the selected file, sequential download enabled at add time.
        val session = SessionManager()
        run.session = session
        try {
            session.start()
        } catch (error: Throwable) {
            throw IOException("Torrent engine could not start: ${error.message}", error)
        }
        if (!run.active) throw CancellationException("Stopped")
        if (BuildConfig.DEBUG) attachPeerDiagnostics(session)
        runCatching {
            val pack = session.settings()
            pack.connectionsLimit(300)
            pack.downloadRateLimit(0)
            pack.uploadRateLimit(0)
            session.applySettings(pack)
        }

        val priorities = Priority.array(Priority.IGNORE, files.numFiles())
        priorities[fileIndex] = Priority.DEFAULT
        session.download(info, run.dir, null, priorities, emptyList(), TorrentFlags.SEQUENTIAL_DOWNLOAD)
        var handle: TorrentHandle? = null
        for (i in 0 until 60) {
            if (handle != null) break
            if (!run.active) throw CancellationException("Stopped")
            handle = session.find(info.infoHash())
            if (handle == null) Thread.sleep(100)
        }
        val torrentHandle = handle ?: throw IOException("Could not start the torrent")
        run.handle = torrentHandle
        trackers.forEach { tracker ->
            runCatching { torrentHandle.addTracker(AnnounceEntry(tracker)) }
        }
        runCatching { torrentHandle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD) }
            .onFailure { Log.w(TAG, "Could not enable sequential download: ${it.message}") }
        // Auto-managed torrents can be paused/queued by libtorrent and then drop every peer;
        // the stream must stay running for as long as the player needs data.
        runCatching { torrentHandle.unsetFlags(TorrentFlags.AUTO_MANAGED) }
        // Some builds start the torrent paused: resume explicitly so downloading begins at once.
        runCatching { torrentHandle.resume() }
        // Download ahead window scales with piece size (≈256 MB worth of pieces) so slow peers
        // have plenty of time to deliver while playback continues from the already buffered data.
        val windowPieces = (PREFETCH_BYTES / info.pieceLength().coerceAtLeast(1)).toInt().coerceIn(16, 160)
        run.windowPieces = windowPieces
        synchronized(run.priorityLock) {
            run.demands[0] = StreamDemand(0, 0L, windowPieces)
        }
        applyPriorities(run)
        Log.d(TAG, "pieceLen=${info.pieceLength()} pieces=${info.numPieces()} firstPiece=${run.firstPieceIndex}")

        val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        run.serverSocket = socket
        val port = socket.localPort
        run.serverThread = Thread({ acceptLoop(run, socket) }, "cinetrail-torrent-http-${run.id}").apply {
            isDaemon = true
            start()
        }

        val localUrl = "http://127.0.0.1:$port/${run.hash}/$fileIndex"
        Log.i(TAG, "Streaming ${files.filePath(fileIndex)} ($fileSize bytes, file $fileIndex) at $localUrl")
        updateState(run) {
            TorrentStreamState(
                phase = TorrentPhase.READY,
                localUrl = localUrl,
                fileName = fileName,
                totalBytes = fileSize
            )
        }
        run.statsJob = scope.launch { statsLoop(run) }
    }

    /** Debug-only logging that explains why libtorrent drops peer connections. */
    private fun attachPeerDiagnostics(session: SessionManager) {
        runCatching {
            session.addListener(object : AlertListener {
                override fun types(): IntArray = intArrayOf(
                    AlertType.PEER_DISCONNECTED.swig(),
                    AlertType.PEER_ERROR.swig(),
                    AlertType.PEER_BAN.swig(),
                    AlertType.TORRENT_PAUSED.swig()
                )

                override fun alert(alert: Alert<*>) {
                    runCatching {
                        when (alert) {
                            is PeerDisconnectedAlert -> Log.d(
                                TAG,
                                "peer disconnected: reason=${alert.reason()} error=${alert.error().message} ${alert.message()}"
                            )
                            is PeerErrorAlert -> Log.d(TAG, "peer error: ${alert.error().message} ${alert.message()}")
                            is PeerBanAlert -> Log.d(TAG, "peer banned: ${alert.message()}")
                            is TorrentPausedAlert -> Log.d(TAG, "torrent paused alert")
                        }
                    }
                }
            })
        }
    }

    /** Downloads only the torrent metadata (info dictionary) using a temporary libtorrent session. */
    private fun fetchMetadata(run: TorrentRun, magnet: String): ByteArray? {
        val metaSession = SessionManager()
        return try {
            metaSession.start()
            if (!run.active) return null
            metaSession.fetchMagnet(magnet, METADATA_TIMEOUT_SEC, run.dir)
        } catch (error: Throwable) {
            Log.w(TAG, "Metadata session failed: ${error.message}")
            null
        } finally {
            runCatching { metaSession.stop() }
        }
    }

    private suspend fun statsLoop(run: TorrentRun) {
        var lastBytes = -1L
        var lastProgressAt = System.currentTimeMillis()
        var lastNudgeAt = 0L
        while (run.active) {
            val handle = run.handle
            val session = run.session
            if (handle != null) {
                val status = runCatching { handle.status() }.getOrNull()
                val fileBytes = runCatching { handle.fileProgress().getOrNull(run.fileIndex) ?: 0L }.getOrDefault(0L)
                val peers = status?.numPeers() ?: 0
                val downRate = runCatching { session?.downloadRate() ?: 0L }.getOrDefault(0L)
                val now = System.currentTimeMillis()
                if (fileBytes != lastBytes) {
                    lastBytes = fileBytes
                    lastProgressAt = now
                }
                if (now - lastProgressAt > 6_000L && run.fileSize > 0L && fileBytes < run.fileSize && now - lastNudgeAt > 6_000L) {
                    lastNudgeAt = now
                    nudgePeers(run, handle, now - lastProgressAt)
                }
                // Keep a bounded read-ahead window alive even while the player buffer is full.
                applyPriorities(run)
                updateState(run) { current ->
                    if (current.phase == TorrentPhase.READY || current.phase == TorrentPhase.BUFFERING) {
                        current.copy(
                            phase = if (current.localUrl != null) TorrentPhase.READY else TorrentPhase.BUFFERING,
                            downloadedBytes = fileBytes,
                            peers = peers,
                            downloadRate = downRate
                        )
                    } else current
                }
                if (BuildConfig.DEBUG && handle != null) {
                    val queue = runCatching { handle.getDownloadQueue() }.getOrNull().orEmpty()
                    val queueText = queue.take(8).joinToString(",") { "${it.pieceIndex()}:${it.finished()}/${it.blocksInPiece()}" }
                    val firstReady = runCatching { handle.havePiece(run.firstPieceIndex) }.getOrDefault(false)
                    Log.d(
                        TAG,
                        "stats: peers=$peers rate=$downRate bytes=$fileBytes pieceLen=${run.torrentInfo?.pieceLength()} " +
                            "pieces=${run.torrentInfo?.numPieces()} haveFirst=$firstReady state=${status?.state()} queue=[$queueText]"
                    )
                }
            }
            delay(1000L)
        }
    }

    private fun pickFile(info: TorrentInfo, requested: Int?): Int {
        val files = info.files()
        val count = files.numFiles()
        if (count <= 0) return -1
        if (requested != null && requested in 0 until count) {
            val size = files.fileSize(requested)
            if (size > 0L) return requested
        }
        var best = -1
        var bestSize = -1L
        for (i in 0 until count) {
            val name = files.filePath(i)
            if (isVideoFile(name) && files.fileSize(i) > bestSize) {
                bestSize = files.fileSize(i)
                best = i
            }
        }
        if (best >= 0) return best
        for (i in 0 until count) {
            if (files.fileSize(i) > bestSize) {
                bestSize = files.fileSize(i)
                best = i
            }
        }
        return best
    }

    private fun isVideoFile(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return VIDEO_EXTENSIONS.any { lower.endsWith(it) }
    }

    private fun buildMagnet(hash: String, trackers: List<String>): String {
        val builder = StringBuilder("magnet:?xt=urn:btih:").append(hash)
        trackers.forEach { tracker ->
            builder.append("&tr=").append(URLEncoder.encode(tracker, "UTF-8"))
        }
        return builder.toString()
    }

    // -----------------------------------------------------------------------------------------
    // Local HTTP server (Range + sequential piece prioritisation)
    // -----------------------------------------------------------------------------------------

    private fun acceptLoop(run: TorrentRun, socket: ServerSocket) {
        while (run.active && !socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (_: Exception) {
                break
            }
            Thread({ handleClient(run, client) }, "cinetrail-torrent-conn-${run.id}").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun handleClient(run: TorrentRun, socket: Socket) {
        try {
            socket.soTimeout = 30_000
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val headerText = readHttpHeaders(input) ?: return
            val lines = headerText.split(Regex("\r?\n"))
            val requestLine = lines.firstOrNull()?.split(" ") ?: return
            if (requestLine.size < 2) return
            val method = requestLine[0].uppercase(Locale.ROOT)
            var path = requestLine[1]
            val queryIndex = path.indexOf('?')
            if (queryIndex >= 0) path = path.substring(0, queryIndex)
            if (method == "OPTIONS") {
                writeSimple(output, 204, "No Content", "", listOf("Access-Control-Allow-Headers: Range"))
                return
            }
            if (path == "/status") {
                writeSimple(output, 200, "OK", "ok", null)
                return
            }
            val segments = path.trimStart('/').split('/')
            if (segments.size < 2) {
                writeSimple(output, 404, "Not Found", "Bad path", null)
                return
            }
            val info = run.torrentInfo
            val handle = run.handle
            if (info == null || handle == null) {
                writeSimple(output, 425, "Too Early", "Torrent is not ready yet", null)
                return
            }
            if (!segments[0].equals(run.hash, ignoreCase = true)) {
                writeSimple(output, 404, "Not Found", "Unknown torrent", null)
                return
            }
            val fileIndex = run.fileIndex
            val files = info.files()
            if (fileIndex < 0 || fileIndex >= files.numFiles()) {
                writeSimple(output, 404, "Not Found", "No such file", null)
                return
            }
            val total = files.fileSize(fileIndex)
            var rangeStart = 0L
            var rangeEnd = total - 1
            var ranged = false
            lines.forEach { line ->
                if (line.lowercase(Locale.ROOT).startsWith("range:")) {
                    val value = line.substringAfter(':').trim().lowercase(Locale.ROOT)
                    if (value.startsWith("bytes=")) {
                        val parts = value.removePrefix("bytes=").split("-", limit = 2)
                        val start = parts.getOrNull(0)?.toLongOrNull()
                        val end = parts.getOrNull(1)?.toLongOrNull()
                        if (start != null) {
                            rangeStart = start
                            rangeEnd = if (end != null && end >= start) end else total - 1
                            ranged = true
                        } else if (end != null) {
                            // Suffix range: last N bytes (players use it to read MP4 moov atoms).
                            rangeStart = (total - end).coerceAtLeast(0L)
                            rangeEnd = total - 1
                            ranged = true
                        }
                    }
                }
            }
            if (rangeEnd >= total) rangeEnd = total - 1
            if (rangeStart < 0L || rangeStart > rangeEnd || rangeStart >= total) {
                writeSimple(output, 416, "Range Not Satisfiable", "", listOf("Content-Range: bytes */$total"))
                return
            }
            // While the first requested piece is still missing, enable ONLY that piece so all
            // peers focus their bandwidth on it (fastest possible first frame / cues probe).
            val demand = StreamDemand(nextDemandId.incrementAndGet(), rangeStart, 1)
            synchronized(run.priorityLock) { run.demands[demand.id] = demand }
            applyPriorities(run)
            try {
                // Do not send HTTP headers until the first requested piece is actually on disk. This
                // prevents ExoPlayer's read timeout from expiring while libtorrent is still gathering
                // the opening piece(s) from peers.
                waitForPiece(run, handle, info, fileIndex, rangeStart, demand, socket)
                // Now that playback can start, keep a large sequential window enabled ahead of
                // the reader (the whole selected file is downloaded in order, never just 1 piece).
                val pieceLen = info.pieceLength().coerceAtLeast(1)
                val rangeBytes = rangeEnd - rangeStart + 1
                demand.piecesAhead = if (rangeBytes <= pieceLen * 4L) 3 else run.windowPieces
                applyPriorities(run)
                val fileName = files.filePath(fileIndex)
                val header = buildString {
                    append(if (ranged) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                    append("Content-Type: ").append(mimeType(fileName)).append("\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Access-Control-Allow-Origin: *\r\n")
                    append("Connection: close\r\n")
                    append("Content-Length: ").append(rangeEnd - rangeStart + 1).append("\r\n")
                    if (ranged) append("Content-Range: bytes ").append(rangeStart).append('-').append(rangeEnd).append('/').append(total).append("\r\n")
                    append("\r\n")
                }
                output.write(header.toByteArray(Charsets.ISO_8859_1))
                output.flush()
                if (method != "HEAD") {
                    pump(run, handle, info, fileIndex, output, rangeStart, rangeEnd, demand, socket)
                }
            } finally {
                synchronized(run.priorityLock) { run.demands.remove(demand.id) }
                applyPriorities(run)
            }
        } catch (error: Throwable) {
            if (run.active) Log.d(TAG, "HTTP client ended: ${error.message}")
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun readHttpHeaders(input: InputStream): String? {
        val builder = StringBuilder()
        while (builder.length < 8192) {
            val c = input.read()
            if (c < 0) break
            builder.append(c.toChar())
            // HTTP headers end with an empty line (CRLF CRLF, or LF LF for minimal clients).
            if (builder.endsWith("\r\n\r\n") || builder.endsWith("\n\n")) break
        }
        return builder.toString().takeIf { it.isNotBlank() }
    }

    /**
     * Stremio-style sequential streaming window.
     *
     * The whole selected file stays enabled in a large sliding window (32 pieces ≈ 64–128 MB)
     * around every active HTTP reader, with all pieces at equal DEFAULT priority so libtorrent's
     * SEQUENTIAL_DOWNLOAD flag downloads them in order. This keeps many pieces wanted at all
     * times (peers stay connected and contribute at full swarm speed) while never downloading
     * far-away pieces or the entire file. Urgent pieces (the first pieces of a reader / tail cues
     * probe) get time-critical deadlines via [refreshDeadlines].
     */
    private fun applyPriorities(run: TorrentRun) {
        val handle = run.handle ?: return
        val info = run.torrentInfo ?: return
        val fileIndex = run.fileIndex
        val pieces = info.numPieces()
        val window: Set<Int>
        synchronized(run.priorityLock) {
            val computed = HashSet<Int>()
            val waitingPieces = HashSet<Int>()
            run.demands.values.forEach { demand ->
                val offset = demand.offset.coerceIn(0L, (run.fileSize - 1L).coerceAtLeast(0L))
                val first = runCatching { info.mapFile(fileIndex, offset, 1).piece() }.getOrNull() ?: return@forEach
                val count = demand.piecesAhead.coerceIn(1, run.windowPieces.coerceAtLeast(1))
                if (count <= 1) {
                    // A reader is blocked on its very first piece (opening frame, MKV cues probe
                    // at the end of the file, or a seek target): focus the whole swarm on it.
                    if (first in 0 until pieces) waitingPieces.add(first)
                } else {
                    val end = min(pieces, first + count)
                    for (p in first until end) computed.add(p)
                }
            }
            if (waitingPieces.isNotEmpty()) {
                computed.clear()
                computed.addAll(waitingPieces)
            } else if (computed.isEmpty()) {
                val start = run.firstPieceIndex.coerceIn(0, (pieces - 1).coerceAtLeast(0))
                for (p in start until min(pieces, start + run.windowPieces.coerceAtLeast(1))) computed.add(p)
            }
            // If the whole window is already downloaded, extend a little so libtorrent never
            // considers the torrent finished and disconnects all peers while the player is busy.
            val fileLast = runCatching {
                info.mapFile(fileIndex, (run.fileSize - 1L).coerceAtLeast(0L), 1).piece()
            }.getOrDefault(pieces - 1)
            val maxWindow = computed.maxOrNull() ?: 0
            val extendLimit = min(fileLast, maxWindow + PREFETCH_AHEAD_PIECES)
            var incomplete = computed.count { p ->
                p in 0 until pieces && !runCatching { handle.havePiece(p) }.getOrDefault(false)
            }
            var next = maxWindow + 1
            while (incomplete < 1 && next <= extendLimit && next < pieces) {
                computed.add(next)
                if (!runCatching { handle.havePiece(next) }.getOrDefault(false)) incomplete++
                next++
            }
            if (computed == run.priorityWindow) return
            run.priorityWindow = computed
            window = computed
        }
        val priorities = Priority.array(Priority.IGNORE, pieces)
        window.forEach { p -> if (p in 0 until pieces) priorities[p] = Priority.DEFAULT }
        // Pieces each reader is actually waiting for get TOP_PRIORITY so a seek, the opening
        // piece or the MKV cues probe at the end of the file jump the sequential queue. All other
        // window pieces stay DEFAULT and are downloaded in order by SEQUENTIAL_DOWNLOAD.
        synchronized(run.priorityLock) {
            run.demands.values.forEach { demand ->
                val offset = demand.offset.coerceIn(0L, (run.fileSize - 1L).coerceAtLeast(0L))
                val first = runCatching { info.mapFile(fileIndex, offset, 1).piece() }.getOrNull() ?: return@forEach
                val urgent = min(3, demand.piecesAhead.coerceAtLeast(1))
                for (k in 0 until urgent) {
                    val p = first + k
                    if (p in 0 until pieces) priorities[p] = Priority.TOP_PRIORITY
                }
            }
        }
        runCatching { handle.prioritizePieces(priorities) }
            .onFailure { Log.d(TAG, "prioritizePieces failed: ${it.message}") }
        Log.d(TAG, "Priority window ${window.minOrNull()}..${window.maxOrNull()} (${window.size} pieces)")
    }

    /**
     * True when the HTTP client (ExoPlayer) closed its socket, e.g. because the user seeked or
     * stopped playback. Detecting this lets us drop stale piece demands within ~0.5 s so the
     * bandwidth immediately moves to the new seek position.
     */
    private fun clientDisconnected(socket: Socket): Boolean {
        return try {
            val previous = socket.soTimeout
            socket.soTimeout = 1
            val value = socket.getInputStream().read()
            socket.soTimeout = previous
            value < 0
        } catch (_: java.net.SocketTimeoutException) {
            false
        } catch (_: Exception) {
            true
        }
    }

    private fun waitForPiece(
        run: TorrentRun,
        handle: TorrentHandle,
        info: TorrentInfo,
        fileIndex: Int,
        offset: Long,
        demand: StreamDemand,
        socket: Socket
    ) {
        val piece = info.mapFile(fileIndex, offset, 1).piece()
        val startedAt = System.currentTimeMillis()
        var waited = 0L
        var tick = 0
        var lastNudge = 0L
        while (!handle.havePiece(piece) && run.active) {
            demand.offset = offset
            applyPriorities(run)
            if (tick % 4 == 0 && tick > 0 && clientDisconnected(socket)) {
                throw IOException("Client disconnected while waiting for piece")
            }
            tick++
            if (waited - lastNudge >= PEER_NUDGE_INTERVAL_MS) {
                lastNudge = waited
                nudgePeers(run, handle, waited)
            }
            Thread.sleep(150)
            waited += 150
        }
        if (run.active) {
            // Tiny settle pause so libtorrent's disk writes are visible to our reader.
            Thread.sleep(30)
            Log.d(TAG, "Piece $piece ready after ${System.currentTimeMillis() - startedAt} ms")
        }
    }

    /**
     * A P2P stream must never be aborted just because peers are temporarily slow: keep the HTTP
     * connection open (ExoPlayer just buffers) and nudge the swarm for fresh peers instead.
     */
    private fun nudgePeers(run: TorrentRun, handle: TorrentHandle, waitedMs: Long) {
        if (!run.active) return
        val status = runCatching { handle.status() }.getOrNull()
        val peers = status?.numPeers() ?: 0
        val rate = runCatching { run.session?.downloadRate() ?: 0L }.getOrDefault(0L)
        // A paused / queue-managed torrent drops every peer; a stalled swarm needs fresh trackers.
        runCatching { handle.unsetFlags(TorrentFlags.AUTO_MANAGED) }
        runCatching { handle.resume() }
        runCatching { handle.forceReannounce(0, 0) }
        Log.d(
            TAG,
            "Stream stalled ${waitedMs}ms (peers=$peers rate=$rate state=${status?.state()}) - resumed/re-announcing"
        )
    }

    private fun pump(
        run: TorrentRun,
        handle: TorrentHandle,
        info: TorrentInfo,
        fileIndex: Int,
        output: OutputStream,
        from: Long,
        to: Long,
        demand: StreamDemand,
        socket: Socket
    ) {
        var position = from
        var lastPiece = -1
        val buffer = ByteArray(64 * 1024)
        var raf: RandomAccessFile? = null
        Log.d(TAG, "HTTP stream started: file=$fileIndex range=$from-$to")
        try {
            val file = File(run.dir, info.files().filePath(fileIndex))
            while (position <= to && run.active) {
                if (clientDisconnected(socket)) throw IOException("Client disconnected")
                val want = min(buffer.size.toLong(), to - position + 1).toInt()
                val request = info.mapFile(fileIndex, position, want)
                val piece = request.piece()
                if (piece != lastPiece) {
                    lastPiece = piece
                    demand.offset = position
                    applyPriorities(run)
                }
                val length = min(want, request.length())
                var waited = 0L
                var tick = 0
                var lastNudge = 0L
                while (!handle.havePiece(piece) && run.active) {
                    demand.offset = position
                    applyPriorities(run)
                    if (tick % 4 == 0 && tick > 0 && clientDisconnected(socket)) {
                        throw IOException("Client disconnected while waiting for piece")
                    }
                    tick++
                    if (waited - lastNudge >= PEER_NUDGE_INTERVAL_MS) {
                        lastNudge = waited
                        nudgePeers(run, handle, waited)
                    }
                    Thread.sleep(150)
                    waited += 150
                }
                if (!run.active) break
                // A very short settle pause after waiting avoids reading a piece in the tiny window
                // between libtorrent marking it complete and flushing its last blocks to the file.
                if (waited > 0L) Thread.sleep(40)
                if (raf == null) raf = openFileWhenReady(file, run)
                raf.seek(position)
                val got = raf.read(buffer, 0, length)
                if (got <= 0) throw IOException("Could not read torrent data")
                output.write(buffer, 0, got)
                position += got
            }
            output.flush()
        } finally {
            runCatching { raf?.close() }
        }
    }

    private fun openFileWhenReady(file: File, run: TorrentRun): RandomAccessFile {
        var lastError: Exception? = null
        for (i in 0 until 40) {
            if (!run.active) break
            try {
                return RandomAccessFile(file, "r")
            } catch (error: Exception) {
                lastError = error
                Thread.sleep(150)
            }
        }
        throw IOException("Torrent file is not available: ${lastError?.message}")
    }

    private fun writeSimple(output: OutputStream, code: Int, text: String, body: String, extra: List<String>?) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val builder = StringBuilder()
        builder.append("HTTP/1.1 ").append(code).append(' ').append(text).append("\r\n")
        builder.append("Content-Type: text/plain; charset=utf-8\r\n")
        builder.append("Content-Length: ").append(bytes.size).append("\r\n")
        builder.append("Connection: close\r\n")
        extra?.forEach { builder.append(it).append("\r\n") }
        builder.append("\r\n")
        output.write(builder.toString().toByteArray(Charsets.ISO_8859_1))
        if (bytes.isNotEmpty()) output.write(bytes)
        output.flush()
    }

    private fun mimeType(name: String): String {
        val lower = name.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".mp4") || lower.endsWith(".m4v") -> "video/mp4"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".mkv") -> "video/x-matroska"
            lower.endsWith(".mov") -> "video/quicktime"
            lower.endsWith(".avi") -> "video/x-msvideo"
            lower.endsWith(".ts") -> "video/mp2t"
            else -> "application/octet-stream"
        }
    }

    // -----------------------------------------------------------------------------------------
    // Lifecycle helpers
    // -----------------------------------------------------------------------------------------

    private fun updateState(run: TorrentRun, transform: (TorrentStreamState) -> TorrentStreamState) {
        if (activeRun !== run || !run.active) return
        _state.update(transform)
    }

    private fun shutdownRun(run: TorrentRun, deleteFiles: Boolean) {
        run.active = false
        run.statsJob?.cancel()
        runCatching { run.serverSocket?.close() }
        runCatching { run.session?.stop() }
        run.serverSocket = null
        run.session = null
        run.handle = null
        if (deleteFiles) {
            runCatching { deleteRecursively(run.dir) }
        }
    }

    private fun deleteRecursively(file: File) {
        if (!file.exists()) return
        if (file.isDirectory) file.listFiles()?.forEach { deleteRecursively(it) }
        runCatching { file.delete() }
    }

    private fun normalizeHash(value: String): String? {
        val trimmed = value.trim().lowercase(Locale.ROOT)
        if (trimmed.length == 40 && trimmed.all { it in "0123456789abcdef" }) return trimmed
        if (trimmed.length == 32) {
            return try {
                val bytes = java.math.BigInteger(trimmed, 16).toByteArray()
                val padded = if (bytes.size == 16) bytes else ByteArray(16).also { System.arraycopy(bytes, bytes.size - 16, it, 0, 16) }
                padded.joinToString("") { "%02x".format(it) }
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    private class TorrentRun(
        val id: Int,
        val hash: String,
        val requestedFileIdx: Int?,
        val dir: File
    ) {
        @Volatile var active: Boolean = true
        @Volatile var session: SessionManager? = null
        @Volatile var serverSocket: ServerSocket? = null
        @Volatile var serverThread: Thread? = null
        @Volatile var torrentInfo: TorrentInfo? = null
        @Volatile var handle: TorrentHandle? = null
        @Volatile var fileIndex: Int = -1
        @Volatile var fileSize: Long = 0L
        @Volatile var fileName: String? = null
        @Volatile var firstPieceIndex: Int = 0
        @Volatile var windowPieces: Int = 32
        var statsJob: Job? = null
        val priorityLock = Any()
        val demands = HashMap<Int, StreamDemand>()
        var priorityWindow: Set<Int>? = null
    }

    private class StreamDemand(
        val id: Int,
        @Volatile var offset: Long,
        @Volatile var piecesAhead: Int
    )

    private companion object {
        const val TAG = "CineTrailTorrent"
        const val METADATA_TIMEOUT_SEC = 75
        const val PEER_NUDGE_INTERVAL_MS = 5_000L

        /**
         * Number of pieces kept enabled at once around each HTTP reader's position. A small
         * sliding window (current piece + a couple ahead) makes the piece picker behave almost
         * sequentially even when it ignores priority ordering or the sequential flag.
         */
        /** Read-ahead budget in bytes: pieces ahead of every active reader are kept enabled. */
        const val PREFETCH_BYTES = 256L * 1024L * 1024L

        /** Extra pieces enabled when the whole window is already downloaded (keeps peers alive). */
        const val PREFETCH_AHEAD_PIECES = 8

        val VIDEO_EXTENSIONS = listOf(".mkv", ".mp4", ".m4v", ".webm", ".avi", ".mov", ".ts")

        val DEFAULT_TRACKERS = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.demonii.com:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://explodie.org:6969/announce",
            "udp://tracker.openbittorrent.com:6969/announce",
            "udp://exodus.desync.com:6969/announce",
            "udp://tracker.tiny-vps.com:6969/announce",
            "udp://p4p.arenabg.com:1337/announce",
            "udp://tracker.ducks.party:1984/announce",
            "udp://tracker.0x7c0.com:6969/announce",
            "http://tracker.openbittorrent.com:80/announce",
            "udp://open.stealth.si:80/announce"
        ).distinct()
    }
}
