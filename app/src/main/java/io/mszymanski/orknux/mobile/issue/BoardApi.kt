package io.mszymanski.orknux.mobile.issue

import io.mszymanski.orknux.mobile.core.OrknuxClient
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A workspace's issues as columns of cards, one per status, holding what its query finds. */
@Serializable
data class IssueBoard(
    val id: String = "",
    val workspaceId: String = "",
    val name: String = "",
    /** Written the way Jira's JQL is; blank is every issue. */
    val query: String = "",
    val createdBy: String = "",
    /** The project it lives in, from server 1.8: its cards are that project's issues. */
    val project: IssueProjectRef? = null,
)

@Serializable
data class IssueCard(
    val id: String = "",
    val number: Int = 0,
    val title: String = "",
    val status: String = "",
    val type: String? = null,
    val labels: List<String> = emptyList(),
    val assignee: String? = null,
    val assigneeKind: String? = null,
    val updatedAt: String = "",
)

@Serializable
data class BoardColumn(
    /** The status a card moved here is given. */
    val status: String = "",
    val label: String = "",
    val color: String? = null,
    val closed: Boolean = false,
    val total: Int = 0,
    val issues: List<IssueCard> = emptyList(),
)

@Serializable
data class BoardDrawn(
    val board: IssueBoard = IssueBoard(),
    val columns: List<BoardColumn> = emptyList(),
    /** How many issues the query found in all. */
    val total: Int = 0,
    /** More than a board draws: the query should narrow. */
    val cut: Boolean = false,
)

/** Whether a query reads, and how many issues it finds. */
@Serializable
data class QueryCheck(val valid: Boolean = false, val message: String? = null, val position: Int? = null, val count: Int? = null)

private const val BOARD = "id workspaceId name query createdBy"

/** Workspace -> Issues -> Boards on the web. Moving a card is [IssueApi.update] with a status. */
class BoardApi(private val client: OrknuxClient) {
    private suspend fun board() =
        if (io.mszymanski.orknux.mobile.core.ServerFeatures.v170(client) && io.mszymanski.orknux.mobile.core.ServerFeatures.v180(client)) "$BOARD project { id key name color archived }" else BOARD

    suspend fun boards(workspaceId: String): List<IssueBoard> = client.graphql(
        ListSerializer(IssueBoard.serializer()),
        "issueBoards",
        "query (\$w: ID!) { issueBoards(workspaceId: \$w) { ${board()} } }",
        buildJsonObject { put("w", workspaceId) },
    )

    suspend fun board(id: String): BoardDrawn = client.graphql(
        BoardDrawn.serializer(),
        "issueBoard",
        "query (\$id: ID!) { issueBoard(id: \$id) { board { ${board()} } total cut " +
            "columns { status label color closed total issues { id number title status type labels assignee assigneeKind updatedAt } } } }",
        buildJsonObject { put("id", id) },
    )

    suspend fun check(workspaceId: String, query: String): QueryCheck = client.graphql(
        QueryCheck.serializer(),
        "checkIssueQuery",
        "query (\$w: ID!, \$q: String!) { checkIssueQuery(workspaceId: \$w, query: \$q) { valid message position count } }",
        buildJsonObject { put("w", workspaceId); put("q", query) },
    )

    suspend fun create(workspaceId: String, name: String, query: String): IssueBoard = client.graphql(
        IssueBoard.serializer(),
        "createIssueBoard",
        "mutation (\$w: ID!, \$n: String!, \$q: String!) { createIssueBoard(workspaceId: \$w, name: \$n, query: \$q) { ${board()} } }",
        buildJsonObject { put("w", workspaceId); put("n", name); put("q", query) },
    )

    suspend fun update(id: String, name: String, query: String): IssueBoard = client.graphql(
        IssueBoard.serializer(),
        "updateIssueBoard",
        "mutation (\$id: ID!, \$n: String!, \$q: String!) { updateIssueBoard(id: \$id, name: \$n, query: \$q) { ${board()} } }",
        buildJsonObject { put("id", id); put("n", name); put("q", query) },
    )

    suspend fun delete(id: String): Boolean = client.graphql(
        Boolean.serializer(),
        "deleteIssueBoard",
        "mutation (\$id: ID!) { deleteIssueBoard(id: \$id) }",
        buildJsonObject { put("id", id) },
    )
}

object Boards {
    /** The web's page for the board, chosen. */
    fun webAddress(base: String, board: IssueBoard): String =
        "${base.trimEnd('/')}/workspace/${board.workspaceId}/issues/boards?board=${board.id}"

    /** What the check says under the query as it is typed. */
    fun said(check: QueryCheck?): String? = when {
        check == null -> null
        check.valid -> when (check.count) {
            null -> "Reads."
            1 -> "Finds 1 issue."
            else -> "Finds ${check.count} issues."
        }
        check.position != null -> "At character ${check.position}: ${check.message ?: "it does not read."}"
        else -> check.message ?: "It does not read."
    }

    /** The line over the columns, after the project the board lives in where the server has projects. */
    fun total(drawn: BoardDrawn): String {
        val count = when {
            drawn.cut -> "Showing the first ${drawn.columns.sumOf { it.issues.size }} of ${drawn.total} - narrow the query."
            drawn.total == 1 -> "1 issue"
            else -> "${drawn.total} issues"
        }
        return drawn.board.project?.let { "${it.key} · $count" } ?: count
    }

    /** [drawn] with [card] taken from its column and put at the top of the one for [status], as the server will. */
    fun moved(drawn: BoardDrawn, card: IssueCard, status: String): BoardDrawn = drawn.copy(
        columns = drawn.columns.map { column ->
            val without = column.issues.filterNot { it.id == card.id }
            when {
                column.status == status -> column.copy(issues = listOf(card.copy(status = status)) + without, total = column.total + if (card.status == status) 0 else 1)
                column.status == card.status -> column.copy(issues = without, total = (column.total - 1).coerceAtLeast(0))
                else -> column
            }
        },
    )
}
