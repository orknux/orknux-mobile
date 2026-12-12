package io.mszymanski.orknux.mobile.docs

import io.mszymanski.orknux.mobile.core.OrknuxClient

import kotlinx.serialization.Serializable

import kotlinx.serialization.builtins.ListSerializer

import kotlinx.serialization.json.buildJsonObject

import kotlinx.serialization.json.put


/** A folder of documents. */
@Serializable
data class DocumentCatalog(val id: String, val name: String = "", val documentCount: Int = 0)

/** A document as a list shows it, and with [content] once it is opened. */
@Serializable
data class DesignDocument(
    val id: String,
    val workspaceId: String = "",
    val catalogId: String = "",
    val catalogName: String = "",
    val name: String = "",
    val words: Int = 0,
    val excerpt: String = "",
    val updatedBy: String = "",
    val updatedAt: String = "",
    /** Counts the saves; a save is checked against it. */
    val revision: Int = 0,
    /** ProseMirror JSON; empty in a list. */
    val content: String = "",
)

@Serializable
data class DocumentHit(val document: DesignDocument, val snippet: String = "")

private const val LISTED = "id workspaceId catalogId catalogName name words excerpt updatedBy updatedAt revision"

class DocumentApi(private val client: OrknuxClient) {
    suspend fun catalogs(workspaceId: String): List<DocumentCatalog> = client.graphql(
        ListSerializer(DocumentCatalog.serializer()),
        "documentCatalogs",
        "query (\$w: ID!) { documentCatalogs(workspaceId: \$w) { id name documentCount } }",
        buildJsonObject { put("w", workspaceId) },
    )

    /** In one folder, or every folder where [catalogId] is null; the content is left out, a list needs none. */
    suspend fun documents(workspaceId: String, catalogId: String?): List<DesignDocument> = client.graphql(
        ListSerializer(DesignDocument.serializer()),
        "documents",
        "query (\$w: ID!, \$c: ID) { documents(workspaceId: \$w, catalogId: \$c) { $LISTED } }",
        buildJsonObject { put("w", workspaceId); put("c", catalogId) },
    )

    /** What the words are in, with the passage they were found in. */
    suspend fun search(workspaceId: String, text: String): List<DocumentHit> = client.graphql(
        ListSerializer(DocumentHit.serializer()),
        "searchDocuments",
        "query (\$w: ID!, \$t: String!) { searchDocuments(workspaceId: \$w, text: \$t, limit: 50) { document { $LISTED } snippet } }",
        buildJsonObject { put("w", workspaceId); put("t", text) },
    )

    suspend fun document(id: String): DesignDocument? = client.graphql(
        DesignDocument.serializer(),
        "document",
        "query (\$id: ID!) { document(id: \$id) { $LISTED content } }",
        buildJsonObject { put("id", id) },
    ).takeIf { it.id.isNotEmpty() }

    /**
     * Writes [content] over the document. Refused where it was saved since [revision], by somebody else or by a
     * model, so nobody's work is written over; the page settings are left as they are.
     */
    suspend fun save(id: String, content: String, revision: Int): DesignDocument = client.graphql(
        DesignDocument.serializer(),
        "saveDocument",
        "mutation (\$id: ID!, \$b: String!, \$r: Int) { saveDocument(id: \$id, content: \$b, revision: \$r) { $LISTED content } }",
        buildJsonObject { put("id", id); put("b", content); put("r", revision) },
    )

    /**
     * A new, empty document. Without [catalogId] the server files it in the workspace's first folder, making one if
     * there is none.
     */
    suspend fun create(workspaceId: String, catalogId: String?, name: String): DesignDocument = client.graphql(
        DesignDocument.serializer(),
        "createDocument",
        "mutation (\$w: ID!, \$c: ID, \$n: String!) { createDocument(workspaceId: \$w, catalogId: \$c, name: \$n) { $LISTED } }",
        buildJsonObject { put("w", workspaceId); put("c", catalogId); put("n", name) },
    )
}
