package io.github.nongfsq.isola.data

import io.github.nongfsq.isola.core.engine.EngineReply
import io.github.nongfsq.isola.core.engine.EngineSnapshot
import io.github.nongfsq.isola.core.json.JsonSyntaxException
import io.github.nongfsq.isola.core.root.EngineCommand
import io.github.nongfsq.isola.core.root.RootGateway
import io.github.nongfsq.isola.core.root.RootRead
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.root.RulesRead
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.rules.RuleFileException
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.core.sirm.BackendStatus
import io.github.nongfsq.isola.core.sirm.CommitOutcome
import io.github.nongfsq.isola.core.sirm.LoadCheck
import io.github.nongfsq.isola.core.sirm.LoadResult
import io.github.nongfsq.isola.core.sirm.SirmReply

/** One live read: the rule file, the backend, and the engine's own view when it is the engine. */
sealed interface LiveRead {
    data class Ok(
        val file: RuleFile,
        val sha: String,
        val backend: BackendStatus,
        val engine: EngineSnapshot?,
    ) : LiveRead

    /** No rule file. [backend] says which backend runs, so the engine can offer to create one (roadmap S4). */
    data class NoFile(
        val backend: BackendStatus,
    ) : LiveRead

    data class Invalid(
        val reason: String,
    ) : LiveRead

    data class NoRoot(
        val reason: String,
    ) : LiveRead
}

/** What a reload found (sirm-contract `restart`, then the load check). */
sealed interface ReloadResult {
    data class Applied(
        val load: LoadResult,
        val engine: EngineSnapshot?,
    ) : ReloadResult

    data class NotApplied(
        val reason: String,
        val engine: EngineSnapshot?,
    ) : ReloadResult
}

/**
 * The root calls the rules pipeline makes, each turned into a typed result. Stateless;
 * [RulesController] holds the state. [RootUnavailableException] passes through, except
 * from [read], which maps it to [LiveRead.NoRoot].
 */
internal class RootCalls(
    private val gateway: RootGateway,
) {
    /** One root call (`readState`): the file, the backend, and the engine's `status`. No `sirm.sh`. */
    suspend fun read(): LiveRead =
        try {
            val state = gateway.readState()
            if (!state.rules.exists) return LiveRead.NoFile(backendOf(state))
            when (val parsed = parse(state.rules)) {
                is Parsed.Problem -> {
                    parsed.read
                }

                is Parsed.File -> {
                    val backend = backendOf(state)
                    val engine = state.backend.engineSnapshot.takeIf { backend.kind == BackendKind.ENGINE }
                    LiveRead.Ok(parsed.file, parsed.sha, backend, engine)
                }
            }
        } catch (e: RootUnavailableException) {
            LiveRead.NoRoot(e.message.orEmpty())
        }

    private fun backendOf(state: RootRead): BackendStatus =
        BackendStatus.from(state.backend, state.rules.exists, state.rules.sha256)

    private sealed interface Parsed {
        data class File(
            val file: RuleFile,
            val sha: String,
        ) : Parsed

        data class Problem(
            val read: LiveRead,
        ) : Parsed
    }

    /** [rules] exists here; [read] answers a missing file before it parses. */
    private fun parse(rules: RulesRead): Parsed =
        when {
            rules.error != null -> {
                Parsed.Problem(LiveRead.Invalid(rules.error.orEmpty()))
            }

            else -> {
                try {
                    Parsed.File(RuleFile.parse(rules.bytes), rules.sha256)
                } catch (e: JsonSyntaxException) {
                    Parsed.Problem(LiveRead.Invalid(e.message.orEmpty()))
                } catch (e: RuleFileException) {
                    Parsed.Problem(LiveRead.Invalid(e.message.orEmpty()))
                }
            }
        }

    suspend fun backend(): BackendStatus = backendOf(gateway.readState())

    /** An api=1 reply, or null when isolad didn't give a complete supported one. */
    suspend fun engine(command: EngineCommand): EngineSnapshot? {
        val out = gateway.engine(command)
        return (
            EngineReply.parse(
                out.exit,
                out.stdoutText,
                out.stderrText,
            ) as? EngineReply.Ok
        )?.let(EngineSnapshot::from)
    }

    suspend fun commit(
        expectedSha: String,
        file: RuleFile,
    ): CommitOutcome = gateway.commit(expectedSha, file.toBytes())

    /**
     * Asks the backend to load [file], then checks that it did: on the engine through
     * `isolad rules` (api=1), on Storage Isolation through the server's log lines.
     */
    suspend fun reload(
        file: RuleFile,
        kind: BackendKind,
    ): ReloadResult {
        val reply = SirmReply.of(gateway.reload(file.allRules.size))
        return when {
            !reply.ok -> {
                ReloadResult.NotApplied(reply.error ?: "restart exited with ${reply.exit}", null)
            }

            kind == BackendKind.STORAGE_ISOLATION -> {
                judge(LoadCheck.storageIsolation(reply, file), null)
            }

            else -> {
                engine(EngineCommand.RULES)?.let { judge(LoadCheck.engine(it, file), it) }
                    ?: ReloadResult.NotApplied("Isola Engine did not answer `rules`", null)
            }
        }
    }

    private fun judge(
        load: LoadResult,
        engine: EngineSnapshot?,
    ): ReloadResult = load.reason()?.let { ReloadResult.NotApplied(it, engine) } ?: ReloadResult.Applied(load, engine)
}
