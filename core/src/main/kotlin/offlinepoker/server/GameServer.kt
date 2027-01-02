package offlinepoker.server

import fi.iki.elonen.NanoHTTPD
import offlinepoker.engine.BotLevel
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Serves the web page and the game API to every phone on the local network. */
class GameServer private constructor(port: Int, val hostKey: String) : NanoHTTPD(port) {
    private val casino = Casino(hostKey)
    private var ticker: ScheduledExecutorService? = null

    /** Apart from the ticker, where bots may think for a while. */
    private var stepper: ScheduledExecutorService? = null

    /** The page for the host's own phone, which unlocks the host controls. */
    val hostUrl get() = "http://127.0.0.1:$listeningPort/#host=$hostKey"

    private fun startServing() {
        start(SOCKET_READ_TIMEOUT_MS, true)
        ticker = Executors.newSingleThreadScheduledExecutor().also {
            it.scheduleWithFixedDelay(casino::tick, 250, 250, TimeUnit.MILLISECONDS)
        }
        stepper = Executors.newSingleThreadScheduledExecutor().also {
            it.scheduleAtFixedRate(casino::step, Table.STEP_MS, Table.STEP_MS, TimeUnit.MILLISECONDS)
        }
    }

    override fun stop() {
        ticker?.shutdownNow()
        stepper?.shutdownNow()
        super.stop()
    }

    override fun serve(session: IHTTPSession): Response = try {
        when {
            // Phones may also have a public address, through mobile data for example.
            !LocalAddresses.isNearby(InetAddress.getByName(session.remoteIpAddress)) ->
                json(Response.Status.FORBIDDEN, mapOf("error" to "LOCAL_ONLY"))
            session.uri.startsWith("/api/") -> serveApi(session)
            session.method == Method.GET -> serveFile(session.uri)
            else -> json(Response.Status.METHOD_NOT_ALLOWED, mapOf("error" to "NOT_FOUND"))
        }
    } catch (e: GameException) {
        json(Response.Status.CONFLICT, mapOf("error" to e.code))
    }

    private fun serveApi(session: IHTTPSession): Response {
        val token = session.headers["x-token"]
        val host = session.headers["x-host"]
        fun param(name: String) = session.parameters[name]?.firstOrNull()
        fun number(name: String) = param(name)?.toLongOrNull() ?: 0
        fun int(name: String) = number(name).coerceIn(0, Int.MAX_VALUE.toLong() / 8).toInt()

        if (session.method == Method.GET) {
            return when (session.uri) {
                "/api/state" -> ok(casino.awaitState(token, host, number("since"), LONG_POLL_MS))
                "/api/live" -> ok(casino.awaitFrame(token, number("since"), FRAME_WAIT_MS))
                "/api/tarot-statistics" -> ok(casino.tarotStatistics())
                "/api/log" -> ok(casino.sessionLog())
                "/api/addresses" -> {
                    requireHost(host)
                    ok(mapOf("urls" to LocalAddresses.list().map { "http://$it:$listeningPort/" }))
                }
                else -> notFound()
            }
        }
        if (session.uri.startsWith("/api/host/")) requireHost(host)
        var result: Map<String, Any?> = emptyMap()
        when (session.uri) {
            "/api/join" -> result = mapOf("token" to casino.join(param("name").orEmpty()))
            "/api/rebuy" -> casino.rebuy(token)
            "/api/next" -> casino.next(token)
            "/api/action" -> casino.act(token, ::param)
            "/api/live" -> casino.input(token, ::param)
            "/api/bet" -> casino.bet(token, ::param)
            "/api/host/open" -> casino.openCasino(
                Settings(
                    startingStack = int("startingStack"),
                    smallBlind = int("smallBlind"),
                    rebuysAllowed = param("rebuysAllowed") == "true",
                    botLevel = BotLevel.entries.firstOrNull { it.name == param("botLevel") } ?: BotLevel.NORMAL,
                )
            )
            "/api/host/bots" -> casino.addBots(int("count"))
            "/api/host/table" -> casino.openTable(
                GameType.entries.firstOrNull { it.name == param("game") } ?: return notFound(),
                ::param,
            )
            "/api/host/hall" -> casino.backToHall()
            "/api/host/launch" -> casino.launch()
            "/api/host/lobby" -> casino.backToLobby()
            "/api/host/skip" -> casino.skipTurn(::param)
            "/api/host/kick" -> casino.kick(param("id").orEmpty())
            else -> return notFound()
        }
        return ok(result)
    }

    private fun requireHost(key: String?) {
        if (!casino.isHost(key)) throw GameException("HOST_ONLY")
    }

    private fun serveFile(uri: String): Response {
        val path = if (uri == "/") "/index.html" else uri
        val mimeType = MIME_TYPES[path.substringAfterLast('.')]
        val bytes = if (mimeType == null || ".." in path) null
        else GameServer::class.java.getResourceAsStream("/web$path")?.use { it.readBytes() }
        if (bytes == null) return notFound()
        return newFixedLengthResponse(Response.Status.OK, mimeType, ByteArrayInputStream(bytes), bytes.size.toLong())
            .apply { addHeader("Cache-Control", "no-cache") }
    }

    private fun ok(body: Map<String, Any?>) = json(Response.Status.OK, body)

    private fun notFound() = json(Response.Status.NOT_FOUND, mapOf("error" to "NOT_FOUND"))

    private fun json(status: Response.Status, body: Map<String, Any?>): Response =
        newFixedLengthResponse(status, "application/json; charset=utf-8", Json.write(body))
            .apply { addHeader("Cache-Control", "no-store") }

    companion object {
        const val DEFAULT_PORT = 8080
        private const val LONG_POLL_MS = 10_000L
        private const val FRAME_WAIT_MS = 3_000L
        private const val SOCKET_READ_TIMEOUT_MS = 30_000
        private val MIME_TYPES = mapOf(
            "html" to "text/html; charset=utf-8",
            "css" to "text/css; charset=utf-8",
            "js" to "text/javascript; charset=utf-8",
            "svg" to "image/svg+xml",
        )

        /** Starts on [preferredPort], or on one of the following ports if it is already in use. */
        fun launch(preferredPort: Int = DEFAULT_PORT): GameServer {
            val hostKey = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
            var failure: IOException? = null
            for (port in preferredPort..preferredPort + 9) {
                try {
                    return GameServer(port, hostKey).apply { startServing() }
                } catch (e: IOException) {
                    failure = e
                }
            }
            throw failure!!
        }
    }
}
