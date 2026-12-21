package offlinepoker.server

/** Runs the game on a computer, for development. */
fun main(args: Array<String>) {
    val server = GameServer.launch(args.firstOrNull()?.toInt() ?: GameServer.DEFAULT_PORT)
    println("Host page: ${server.hostUrl}")
    LocalAddresses.list().forEach { println("Players: http://$it:${server.listeningPort}/") }
    Thread.currentThread().join()
}
