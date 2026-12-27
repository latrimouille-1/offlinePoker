package offlinepoker

import offlinepoker.engine.ActionType
import offlinepoker.server.Casino
import offlinepoker.server.GameType
import offlinepoker.server.Settings

fun Casino.startPoker(settings: Settings) {
    openCasino(settings)
    openTable(GameType.POKER)
}

fun Casino.play(token: String, type: ActionType, raiseTo: Int, turn: Long) =
    act(token, mapOf("type" to type.name, "raiseTo" to "$raiseTo", "turn" to "$turn")::get)
