package io.mszymanski.orknux.mobile.task

import io.mszymanski.orknux.mobile.core.OrknuxClient
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Where a task has got to. WAITING is the one that needs somebody: it asked and stands still until answered. */
@Serializable
enum class TaskStatus { QUEUED, RUNNING, WAITING, DONE, FAILED, STOPPED, OTHER }

/** Something a task stopped to ask: leave for something it was not granted, or a question. */
@Serializable
data class TaskRequest(
    val id: String = "",
    /** PERMISSION or QUESTION. */
    val kind: String = "",
    val capability: String? = null,
    val subject: String? = null,
    val asks: String = "",
    val askedAt: String = "",
    /** Null while it is still waiting. */
    val decision: String? = null,
    val answer: String? = null,
    val decidedBy: String? = null,
)

/** Something a person said to a task while it worked; [readAt] is null until the agent has been shown it. */
@Serializable
data class TaskMessage(val id: String = "", val saidBy: String = "", val body: String = "", val sentAt: String = "", val readAt: String? = null)

/** A problem given to an agent, and the agent working at it until it is done. Named so as not to be mistaken for a coroutine's. */
@Serializable
data class OrkTask(
    val id: String = "",
    val workspaceId: String = "",
    val title: String = "",
    val prompt: String = "",
    val agentId: String? = null,
    /** Where its log is: the agent's conversation, read with [TaskApi.log]. Null until it has started. */
    val sessionId: String? = null,
    val agentName: String? = null,
    val status: TaskStatus = TaskStatus.OTHER,
    val issueId: String? = null,
    val createdBy: String = "",
    val createdAt: String = "",
    val startedAt: String? = null,
    val finishedAt: String? = null,
    val turnsSpent: Int = 0,
    val turnsAllowed: Int = 0,
    val workedSeconds: Int = 0,
    val secondsAllowed: Int = 0,
    val waitingUntil: String? = null,
    /** What the agent finally said, in markdown. */
    val outcome: String? = null,
    val endedBecause: String? = null,
    val requests: List<TaskRequest> = emptyList(),
    val messages: List<TaskMessage> = emptyList(),
) {
    /** Still going: it may change while it is looked at. */
    val live: Boolean get() = status == TaskStatus.QUEUED || status == TaskStatus.RUNNING || status == TaskStatus.WAITING

    /** What it is waiting for, if it is. */
    val open: TaskRequest? get() = requests.lastOrNull { it.decision == null }.takeIf { status == TaskStatus.WAITING }
}

/** What a task's session has spent so far: answered by a server from 1.7.0. */
@Serializable
data class TaskSpend(
    val inputTokens: Double = 0.0,
    val outputTokens: Double = 0.0,
    /** How many of the input tokens the provider reused from its cache. */
    val cachedInputTokens: Double = 0.0,
    /** A decimal; null where no model called carried a price. */
    val cost: String? = null,
    /** Some call's model had no price, so [cost] is only part of it. */
    val partlyUnpriced: Boolean = false,
)

@Serializable
internal data class Spending(val spent: TaskSpend? = null)

@Serializable
internal data class CostSwitch(val sessionCostShown: Boolean = true)

/** One line of what a task did, as the web's task page draws it. */
@Serializable
data class LogLine(
    val id: String = "",
    /** AGENT, TOOL, USER, SYSTEM, THINKING, NOTE or AGENT_DETAILS; another is drawn as a note. */
    val kind: String = "",
    val actor: String = "",
    val content: String? = null,
    val result: String? = null,
    val millis: Double? = null,
    val at: String = "",
    val agentDetails: LogAgent? = null,
)

@Serializable
data class LogAgent(val agent: String = "", val model: String? = null)

@Serializable
data class LogPage(val totalElements: Int = 0, val content: List<LogLine> = emptyList())

@Serializable
data class TaskPage(val totalElements: Int = 0, val content: List<OrkTask> = emptyList())

internal const val TASK_FIELDS = "id workspaceId title prompt agentId sessionId agentName status issueId createdBy createdAt startedAt finishedAt " +
    "turnsSpent turnsAllowed workedSeconds secondsAllowed waitingUntil outcome endedBecause " +
    "requests { id kind capability subject asks askedAt decision answer decidedBy } messages { id saidBy body sentAt readAt }"

private const val LISTED = "id workspaceId title agentName status issueId createdBy createdAt startedAt finishedAt turnsSpent turnsAllowed"

/** AI -> Tasks on the web: an agent given a problem, working at it until it is done. */
class TaskApi(private val client: OrknuxClient) {
    /** Newest first; [status] narrows it to one state. */
    suspend fun tasks(workspaceId: String, status: TaskStatus?, search: String?, page: Int, size: Int): TaskPage = client.graphql(
        TaskPage.serializer(),
        "workspaceTasks",
        "query (\$w: ID!, \$s: TaskStatus, \$q: String, \$p: Int, \$n: Int) { workspaceTasks(workspaceId: \$w, status: \$s, search: \$q, page: \$p, size: \$n) { totalElements content { $LISTED } } }",
        buildJsonObject {
            put("w", workspaceId); put("s", status?.name); put("q", search?.takeIf { it.isNotBlank() }); put("p", page); put("n", size)
        },
    )

    /** Null where it is gone, or not one this person may see. */
    suspend fun task(id: String): OrkTask? = client.graphql(
        OrkTask.serializer().nullable,
        "task",
        "query (\$id: ID!) { task(id: \$id) { $TASK_FIELDS } }",
        buildJsonObject { put("id", id) },
    )?.takeIf { it.id.isNotEmpty() }

    /** The agent's own model does it; the first line of [prompt] names it. */
    suspend fun start(workspaceId: String, agentId: String, prompt: String): OrkTask = client.graphql(
        OrkTask.serializer(),
        "startTask",
        "mutation (\$i: StartTaskInput!) { startTask(input: \$i) { $TASK_FIELDS } }",
        buildJsonObject { put("i", buildJsonObject { put("workspaceId", workspaceId); put("agentId", agentId); put("prompt", prompt) }) },
    )

    suspend fun approve(requestId: String): OrkTask = act("approveTaskRequest", requestId)
    suspend fun refuse(requestId: String): OrkTask = act("refuseTaskRequest", requestId)

    suspend fun answer(requestId: String, said: String): OrkTask = client.graphql(
        OrkTask.serializer(),
        "answerTaskRequest",
        "mutation (\$id: ID!, \$s: String!) { answerTaskRequest(id: \$id, said: \$s) { $TASK_FIELDS } }",
        buildJsonObject { put("id", requestId); put("s", said) },
    )

    /** Says something to it; one that has ended is set working again, with everything it knew. */
    suspend fun say(id: String, said: String): OrkTask = client.graphql(
        OrkTask.serializer(),
        "sendTaskMessage",
        "mutation (\$id: ID!, \$s: String!) { sendTaskMessage(id: \$id, said: \$s) { $TASK_FIELDS } }",
        buildJsonObject { put("id", id); put("s", said) },
    )

    suspend fun stop(id: String): OrkTask = act("stopTask", id)

    /** Only a finished one, its event log with it. */
    suspend fun delete(id: String): Boolean = client.graphql(
        Boolean.serializer(),
        "deleteTask",
        "mutation (\$id: ID!) { deleteTask(id: \$id) }",
        buildJsonObject { put("id", id) },
    )

    /** The newest [size] lines of what it did, oldest first: the tail of the session, turned the way the page shows it. */
    suspend fun log(sessionId: String, size: Int): LogPage = client.graphql(
        LogPage.serializer(),
        "llmSessionEvents",
        "query (\$s: ID!, \$n: Int) { llmSessionEvents(sessionId: \$s, size: \$n, ascending: false) " +
            "{ totalElements content { id kind actor content result millis at agentDetails { agent model } } } }",
        buildJsonObject { put("s", sessionId); put("n", size) },
    ).let { page -> page.copy(content = page.content.reversed()) }

    /**
     * What it has spent, asked apart from the task: a server before 1.7.0 has no such field and would refuse the
     * whole question over it.
     */
    suspend fun spent(id: String): TaskSpend? = client.graphql(
        Spending.serializer().nullable,
        "task",
        "query (\$id: ID!) { task(id: \$id) { spent { inputTokens outputTokens cachedInputTokens cost partlyUnpriced } } }",
        buildJsonObject { put("id", id) },
    )?.spent

    /** Whether the workspace shows what a session has cost: the session page's own switch, which the web's task page follows. */
    suspend fun costShown(workspaceId: String): Boolean = client.graphql(
        CostSwitch.serializer().nullable,
        "workspace",
        "query (\$w: ID!) { workspace(id: \$w) { sessionCostShown } }",
        buildJsonObject { put("w", workspaceId) },
    )?.sessionCostShown ?: true

    private suspend fun act(field: String, id: String): OrkTask = client.graphql(
        OrkTask.serializer(),
        field,
        "mutation (\$id: ID!) { $field(id: \$id) { $TASK_FIELDS } }",
        buildJsonObject { put("id", id) },
    )
}
