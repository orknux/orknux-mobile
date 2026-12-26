package io.mszymanski.orknux.mobile.issue

import io.mszymanski.orknux.mobile.core.ServerFeatures
import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.task.OrkTask
import io.mszymanski.orknux.mobile.task.taskFields
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** One of the statuses a workspace's issues move through: OPEN, IN_PROGRESS, REVIEW and CLOSED until it adds its own. */
@Serializable
data class IssueStatus(
    val id: String = "",
    val key: String = "",
    val label: String = "",
    /** A CSS colour, or null for the interface's own. */
    val color: String? = null,
    val position: Int = 0,
    val initial: Boolean = false,
    val closed: Boolean = false,
    val inUse: Int = 0,
)

@Serializable
data class IssueType(val id: String = "", val name: String = "", val issues: Int = 0)

/** Who or what an issue is assigned to, or could be. */
@Serializable
data class Assignee(
    val kind: String = "USER",
    val id: String = "",
    val name: String = "",
    val hint: String = "",
    /** For an agent, the kind of provider its model is on: its face. From 1.7.0. */
    val providerType: String? = null,
)

@Serializable
data class IssueAttachment(
    val id: String = "",
    val filename: String = "",
    val contentType: String = "",
    val sizeBytes: Double = 0.0,
    val uploadedBy: String = "",
    val uploadedAt: String = "",
)

@Serializable
data class IssueLink(val id: String = "", val url: String = "", val title: String? = null, val github: String? = null, val addedBy: String = "", val addedAt: String = "")

/** Another issue this one is linked to, read from this one's side. */
@Serializable
data class IssueRelation(val id: String = "", val kind: String = "", val issueId: String = "", val number: Int = 0, val title: String = "", val status: String = "")

@Serializable
data class IssueObserver(val kind: String = "", val id: String = "", val name: String = "", val mine: Boolean = false)

@Serializable
data class IssueComment(
    val id: String = "",
    val author: String = "",
    val content: String = "",
    val createdAt: String = "",
    val editedAt: String? = null,
    val attachments: List<IssueAttachment> = emptyList(),
    val mine: Boolean = false,
    val mayRemove: Boolean = false,
)

/** An issue as a list shows it, and in full once it is opened: the lists ask for less. */
@Serializable
data class Issue(
    val id: String = "",
    val workspaceId: String = "",
    val number: Int = 0,
    val title: String = "",
    val description: String? = null,
    val status: String = "",
    val type: IssueType? = null,
    val reporter: String = "",
    val assignee: Assignee? = null,
    val labels: List<String> = emptyList(),
    val attachments: List<IssueAttachment> = emptyList(),
    val links: List<IssueLink> = emptyList(),
    val related: List<IssueRelation> = emptyList(),
    val observers: List<IssueObserver> = emptyList(),
    val comments: List<IssueComment> = emptyList(),
    val lastCommentAt: String? = null,
    val createdAt: String = "",
    val lastModifiedAt: String = "",
    val lastModifiedBy: String = "",
    /** From server 1.8.0; every issue there has one. */
    val project: IssueProjectRef? = null,
) {
    /** "ORK #28" where it has a project, "#28" where the server has none. */
    val reference: String get() = project?.key?.let { "$it #$number" } ?: "#$number"
}

/** A project as an issue carries it: enough to draw ORK #28. From server 1.8.0. */
@Serializable
data class IssueProjectRef(val id: String = "", val key: String = "", val name: String = "", val color: String? = null, val archived: Boolean = false)

/** What a workspace's issues and boards belong to. */
@Serializable
data class IssueProject(
    val id: String = "",
    val key: String = "",
    val name: String = "",
    val description: String? = null,
    val color: String? = null,
    val archived: Boolean = false,
    val issues: Int = 0,
    val boards: Int = 0,
)

/** One thing that happened to an issue: who, when, and what it was and became. */
@Serializable
data class IssueEvent(
    val id: String = "",
    val kind: String = "",
    val actor: String = "",
    val at: String = "",
    val was: String? = null,
    val became: String? = null,
    val said: String? = null,
    val edited: Boolean = false,
    val commentId: String? = null,
)

@Serializable
data class IssueHistory(val entries: List<IssueEvent> = emptyList(), val earlier: Int = 0)

@Serializable
data class IssuePage(val totalElements: Int = 0, val content: List<Issue> = emptyList())

private const val LISTED = "id workspaceId number title status type { id name } reporter assignee { kind id name hint } labels lastCommentAt createdAt lastModifiedAt"
private const val ATTACHMENT = "id filename contentType sizeBytes uploadedBy uploadedAt"
private const val FULL = "$LISTED description lastModifiedBy " +
    "attachments { $ATTACHMENT } links { id url title github addedBy addedAt } " +
    "related { id kind issueId number title status } observers { kind id name mine } " +
    "comments { id author content createdAt editedAt mine mayRemove attachments { $ATTACHMENT } }"

private const val PROJECT = " project { id key name color archived }"

/** Workspace -> Issues on the web: what is wrong with a workspace's work, and who is looking at it. */
class IssueApi(private val client: OrknuxClient) {
    /** Whether the server is 1.8 or newer: issues belong to projects there. */
    suspend fun since180(): Boolean = ServerFeatures.v170(client) && ServerFeatures.v180(client)

    private suspend fun listed() = if (since180()) LISTED + PROJECT else LISTED
    private suspend fun full() = if (since180()) FULL + PROJECT else FULL

    /** The workspace's open projects by name; none from a server older than 1.8. */
    suspend fun projects(workspaceId: String): List<IssueProject> {
        if (!since180()) return emptyList()
        return client.graphql(
            ListSerializer(IssueProject.serializer()),
            "issueProjects",
            "query (\$w: ID!) { issueProjects(workspaceId: \$w, includeArchived: false) { id key name description color archived issues boards } }",
            buildJsonObject { put("w", workspaceId) },
        )
    }

    /** What happened to it, oldest first; null where the issue is not there. */
    suspend fun history(workspaceId: String, number: Int): IssueHistory? = client.graphql(
        IssueHistory.serializer().nullable,
        "issueHistory",
        "query (\$w: ID!, \$n: Int!) { issueHistory(workspaceId: \$w, number: \$n) { earlier entries { id kind actor at was became said edited commentId } } }",
        buildJsonObject { put("w", workspaceId); put("n", number) },
    )

    suspend fun statuses(workspaceId: String): List<IssueStatus> = client.graphql(
        ListSerializer(IssueStatus.serializer()),
        "issueStatuses",
        "query (\$w: ID!) { issueStatuses(workspaceId: \$w) { id key label color position initial closed inUse } }",
        buildJsonObject { put("w", workspaceId) },
    )

    suspend fun types(workspaceId: String): List<IssueType> = client.graphql(
        ListSerializer(IssueType.serializer()),
        "workspaceIssueTypes",
        "query (\$w: ID!) { workspaceIssueTypes(workspaceId: \$w) { id name issues } }",
        buildJsonObject { put("w", workspaceId) },
    )

    suspend fun labels(workspaceId: String): List<String> = client.graphql(
        ListSerializer(String.serializer()),
        "workspaceIssueLabels",
        "query (\$w: ID!) { workspaceIssueLabels(workspaceId: \$w) }",
        buildJsonObject { put("w", workspaceId) },
    )

    /** Newest first; [status] is a key, or null for every one. */
    suspend fun issues(workspaceId: String, status: String?, search: String?, page: Int, size: Int, projectId: String? = null): IssuePage {
        val projects = projectId != null && since180()
        return client.graphql(
            IssuePage.serializer(),
            "workspaceIssues",
            "query (\$w: ID!, \$s: String, \$q: String, \$p: Int, \$n: Int${if (projects) ", \$pr: [ID!]" else ""}) " +
                "{ workspaceIssues(workspaceId: \$w, status: \$s, search: \$q, page: \$p, size: \$n${if (projects) ", projectIds: \$pr" else ""}) { totalElements content { ${listed()} } } }",
            buildJsonObject {
                put("w", workspaceId); put("s", status); put("q", search?.takeIf { it.isNotBlank() }); put("p", page); put("n", size)
                if (projects) putJsonArray("pr") { add(JsonPrimitive(projectId)) }
            },
        )
    }

    /** By the number people say; null where there is none, or none this person may see. */
    suspend fun issue(workspaceId: String, number: Int): Issue? = client.graphql(
        Issue.serializer().nullable,
        "workspaceIssue",
        "query (\$w: ID!, \$n: Int!) { workspaceIssue(workspaceId: \$w, number: \$n) { ${full()} } }",
        buildJsonObject { put("w", workspaceId); put("n", number) },
    )?.takeIf { it.id.isNotEmpty() }

    /** Filed with the workspace's initial status; only a title is needed. */
    /** Filed in the workspace's first status, or in [status]: a board's column files into its own. */
    suspend fun create(workspaceId: String, title: String, description: String?, status: String? = null, projectId: String? = null): Issue = client.graphql(
        Issue.serializer(),
        "createIssue",
        "mutation (\$i: IssueInput!) { createIssue(input: \$i) { ${full()} } }",
        buildJsonObject {
            put(
                "i",
                buildJsonObject {
                    put("workspaceId", workspaceId)
                    put("title", title)
                    description?.let { put("description", it) }
                    status?.let { put("status", it) }
                    projectId?.let { put("projectId", it) }
                },
            )
        },
    )

    /** What [change] holds is changed, and nothing else: an absent field is left alone. */
    suspend fun update(id: String, change: IssueChange): Issue = client.graphql(
        Issue.serializer(),
        "updateIssue",
        "mutation (\$id: ID!, \$i: IssueInput!) { updateIssue(id: \$id, input: \$i) { ${full()} } }",
        buildJsonObject { put("id", id); put("i", change.input()) },
    )

    suspend fun comment(id: String, content: String): Issue = client.graphql(
        Issue.serializer(),
        "commentOnIssue",
        "mutation (\$id: ID!, \$c: String!) { commentOnIssue(id: \$id, content: \$c) { ${full()} } }",
        buildJsonObject { put("id", id); put("c", content) },
    )

    suspend fun removeComment(commentId: String): Issue = client.graphql(
        Issue.serializer(),
        "removeIssueComment",
        "mutation (\$id: ID!) { removeIssueComment(id: \$id) { ${full()} } }",
        buildJsonObject { put("id", commentId) },
    )

    /** Starts or stops hearing about it, as whoever is signed in. */
    suspend fun watch(id: String, on: Boolean): Issue {
        val field = if (on) "observeIssue" else "unobserveIssue"
        return client.graphql(
            Issue.serializer(),
            field,
            "mutation (\$id: ID!) { $field(id: \$id) { ${full()} } }",
            buildJsonObject { put("id", id) },
        )
    }

    /** People, agents and models together, narrowed by what was typed. */
    suspend fun assignees(workspaceId: String, search: String?): List<Assignee> = client.graphql(
        ListSerializer(Assignee.serializer()),
        "issueAssignees",
        "query (\$w: ID!, \$s: String) { issueAssignees(workspaceId: \$w, search: \$s) { kind id name hint${if (ServerFeatures.v170(client)) " providerType" else ""} } }",
        buildJsonObject { put("w", workspaceId); put("s", search?.takeIf { it.isNotBlank() }) },
    )

    /** Everything the issue has started, newest first. */
    suspend fun tasks(issueId: String): List<OrkTask> = client.graphql(
        ListSerializer(OrkTask.serializer()),
        "issueTasks",
        "query (\$id: ID!) { issueTasks(issueId: \$id) { ${taskFields(client)} } }",
        buildJsonObject { put("id", issueId) },
    )

    /** "Start by AI": the agent it is assigned to works on it. */
    suspend fun startByAi(issueId: String): OrkTask = client.graphql(
        OrkTask.serializer(),
        "startIssueTask",
        "mutation (\$id: ID!) { startIssueTask(issueId: \$id) { ${taskFields(client)} } }",
        buildJsonObject { put("id", issueId) },
    )

    suspend fun delete(id: String): Boolean = client.graphql(
        Boolean.serializer(),
        "deleteIssue",
        "mutation (\$id: ID!) { deleteIssue(id: \$id) }",
        buildJsonObject { put("id", id) },
    )
}

/**
 * A change to an issue: only what is set is sent. An empty [typeId] makes it untyped; an [assignee] with an empty id
 * puts it down again.
 */
data class IssueChange(
    val title: String? = null,
    val description: String? = null,
    val status: String? = null,
    val typeId: String? = null,
    val labels: List<String>? = null,
    val assignee: Assignee? = null,
    /** Moves it to another project; the number stays. */
    val projectId: String? = null,
) {
    fun input(): JsonObject = buildJsonObject {
        projectId?.let { put("projectId", it) }
        title?.let { put("title", it) }
        description?.let { put("description", it) }
        status?.let { put("status", it) }
        typeId?.let { put("typeId", it) }
        labels?.let { putJsonArray("labels") { it.forEach { label -> add(JsonPrimitive(label)) } } }
        assignee?.let { put("assigneeKind", it.kind); put("assigneeId", it.id) }
    }
}
