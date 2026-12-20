package io.mszymanski.orknux.mobile.core

import java.util.concurrent.ConcurrentHashMap

/**
 * What the server signed in to can be asked, found out once per server.
 *
 * GraphQL refuses a whole question over one field it does not know, so a field added in a later server is only
 * asked of a server that has it. The server says no version; what it knows is found by asking for one field only
 * a 1.7.0 server answers and reading the refusal of one that does not.
 */
object ServerFeatures {
    private val since170 = ConcurrentHashMap<String, Boolean>()

    /** Whether the server is 1.7.0 or later: chatting with a model, provider marks, why a chat failed, a task's spend. */
    suspend fun v170(client: OrknuxClient): Boolean {
        since170[client.base]?.let { return it }
        val answer = try {
            client.graphqlData("query { chatFailure(id: \"0\") { at } }")
            true
        } catch (refused: ApiException) {
            // Any other refusal - a chat that is not there, say - is a server that knows the question.
            !unknownField(refused.message, "chatFailure")
        }
        // A dropped connection throws past here, and is asked again next time rather than remembered.
        since170[client.base] = answer
        return answer
    }

    /** A server turning down [field] as one it does not have: "Field 'chatFailure' in type 'Query' is undefined". */
    fun unknownField(message: String?, field: String): Boolean =
        message != null && message.contains(field) &&
            (message.contains("undefined", ignoreCase = true) || message.contains("Cannot query field", ignoreCase = true) ||
                message.contains("FieldUndefined"))

    /** For tests: what was found out is forgotten. */
    internal fun forget() = since170.clear()
}
