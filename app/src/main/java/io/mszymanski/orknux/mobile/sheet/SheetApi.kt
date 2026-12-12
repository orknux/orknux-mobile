package io.mszymanski.orknux.mobile.sheet

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.OrknuxJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** A sheet as the list shows it, and with its workbook and values once it is opened. */
@Serializable
data class Sheet(
    val id: String,
    val workspaceId: String = "",
    val name: String = "",
    val tabCount: Int = 0,
    val cellCount: Int = 0,
    val updatedBy: String = "",
    val updatedAt: String = "",
    val revision: Int = 0,
    /** `{"tabs": [{name, cells: {"A1": "..."}, widths: {"A": 160}}]}`; empty in a list. */
    val workbook: String = "",
    /** `{"tabs": [{name, values: {"A1": {t, v, f}}}]}`; empty in a list. */
    val values: String = "",
)

private const val LISTED = "id workspaceId name tabCount cellCount updatedBy updatedAt revision"
private const val OPENED = "$LISTED workbook values"

class SheetApi(private val client: OrknuxClient) {
    suspend fun sheets(workspaceId: String): List<Sheet> = client.graphql(
        ListSerializer(Sheet.serializer()),
        "sheets",
        "query (\$w: ID!) { sheets(workspaceId: \$w) { $LISTED } }",
        buildJsonObject { put("w", workspaceId) },
    )

    suspend fun sheet(id: String): Sheet? = client.graphql(
        Sheet.serializer(),
        "sheet",
        "query (\$id: ID!) { sheet(id: \$id) { $OPENED } }",
        buildJsonObject { put("id", id) },
    ).takeIf { it.id.isNotEmpty() }

    /** A new sheet, with the one empty tab the server starts every sheet with. */
    suspend fun create(workspaceId: String, name: String): Sheet = client.graphql(
        Sheet.serializer(),
        "createSheet",
        "mutation (\$w: ID!, \$n: String!) { createSheet(workspaceId: \$w, name: \$n) { $LISTED } }",
        buildJsonObject { put("w", workspaceId); put("n", name) },
    )

    /** Refused where the sheet was saved since [revision], by somebody else or by a model, so nobody's work is written over. */
    suspend fun save(id: String, workbook: String, revision: Int): Sheet = client.graphql(
        Sheet.serializer(),
        "saveSheet",
        "mutation (\$id: ID!, \$b: String!, \$r: Int) { saveSheet(id: \$id, workbook: \$b, revision: \$r) { $OPENED } }",
        buildJsonObject { put("id", id); put("b", workbook); put("r", revision) },
    )
}

/** What a filled cell comes to: a number, text, a boolean or an error, and how it is shown. */
data class CellValue(val kind: Char, val shown: String) {
    val number: Boolean get() = kind == 'n'
    val error: Boolean get() = kind == 'e'
}

/** One tab as the grid draws it. */
data class SheetTab(
    val name: String,
    /** What was typed, by address. */
    val cells: Map<String, String>,
    /** What it came to, by address. */
    val values: Map<String, CellValue>,
    /** In the web's pixels, which a phone draws as dp. */
    val widths: Map<String, Int>,
) {
    /** The columns and rows anything is in, as counts from A1. */
    val columns: Int get() = (cells.keys + values.keys).mapNotNull { Cells.parse(it)?.first }.maxOrNull()?.plus(1) ?: 0
    val rows: Int get() = (cells.keys + values.keys).mapNotNull { Cells.parse(it)?.second }.maxOrNull()?.plus(1) ?: 0
}

object Workbooks {
    /** A sheet's tabs with what each cell holds and comes to; unreadable JSON is no tabs, not a crash. */
    fun tabs(sheet: Sheet): List<SheetTab> {
        val book = runCatching { OrknuxJson.parseToJsonElement(sheet.workbook).jsonObject["tabs"] as? JsonArray }.getOrNull().orEmpty()
        val worked = runCatching { OrknuxJson.parseToJsonElement(sheet.values).jsonObject["tabs"] as? JsonArray }.getOrNull().orEmpty()
        return book.mapIndexed { at, element ->
            val tab = element as? JsonObject ?: JsonObject(emptyMap())
            val name = (tab["name"] as? JsonPrimitive)?.contentOrNull ?: "Sheet${at + 1}"
            val cells = (tab["cells"] as? JsonObject)?.mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull.orEmpty() }.orEmpty()
            val widths = (tab["widths"] as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.doubleOrNull?.let { k to it.toInt() } }?.toMap().orEmpty()
            // Matched by name rather than position: the two are worked out apart.
            val valuesTab = worked.firstOrNull { ((it as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull == name } as? JsonObject
            val values = (valuesTab?.get("values") as? JsonObject)?.mapNotNull { (address, v) ->
                val one = v as? JsonObject ?: return@mapNotNull null
                val kind = (one["t"] as? JsonPrimitive)?.contentOrNull?.firstOrNull() ?: 's'
                val shown = (one["f"] as? JsonPrimitive)?.contentOrNull ?: (one["v"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                address to CellValue(kind, shown)
            }?.toMap().orEmpty()
            SheetTab(name, cells, values, widths)
        }
    }

    /**
     * The workbook with one cell changed and everything else as it was, the widths included. Empty clears it, as the
     * server keeps no empty cell.
     */
    fun withCell(workbook: String, tab: Int, address: String, typed: String): String {
        val root = OrknuxJson.parseToJsonElement(workbook).jsonObject
        val tabs = (root["tabs"] as JsonArray).toMutableList()
        val one = tabs[tab].jsonObject
        val cells = (one["cells"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
        if (typed.isEmpty()) cells.remove(address) else cells[address] = JsonPrimitive(typed)
        tabs[tab] = JsonObject(one + ("cells" to JsonObject(cells)))
        return JsonObject(root + ("tabs" to JsonArray(tabs))).toString()
    }
}

/** Cell addresses: B4 is column 1, row 3, counted from zero. */
object Cells {
    private val ADDRESS = Regex("^([A-Z]{1,3})([1-9][0-9]{0,6})$")

    fun parse(address: String): Pair<Int, Int>? {
        val found = ADDRESS.matchEntire(address.uppercase()) ?: return null
        val column = found.groupValues[1].fold(0) { sum, c -> sum * 26 + (c - 'A' + 1) } - 1
        return column to found.groupValues[2].toInt() - 1
    }

    fun column(index: Int): String {
        var n = index + 1
        val out = StringBuilder()
        while (n > 0) {
            val rest = (n - 1) % 26
            out.insert(0, 'A' + rest)
            n = (n - 1) / 26
        }
        return out.toString()
    }

    fun address(column: Int, row: Int): String = "${column(column)}${row + 1}"
}
