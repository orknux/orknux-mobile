package io.mszymanski.orknux.mobile.sheet

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.OrknuxJson
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkbooksTest {
    private val sheet = Sheet(
        id = "4",
        workbook = """{"tabs":[{"name":"Costs","cells":{"A1":"Rent","B1":"1200","B2":"=B1*2"},"widths":{"A":160}},{"name":"Notes","cells":{}}]}""",
        values = """{"tabs":[{"name":"Costs","values":{"A1":{"t":"s","v":"Rent","f":"Rent"},"B1":{"t":"n","v":1200,"f":"1,200"},"B2":{"t":"n","v":2400,"f":"2,400"}}},{"name":"Notes","values":{}}]}""",
    )

    @Test
    fun aWorkbookReadsAsTabsOfCells() {
        val tabs = Workbooks.tabs(sheet)
        assertEquals(listOf("Costs", "Notes"), tabs.map { it.name })
        val costs = tabs[0]
        assertEquals("=B1*2", costs.cells["B2"])
        assertEquals(CellValue('n', "2,400"), costs.values["B2"])
        assertEquals(160, costs.widths["A"])
        assertEquals(2, costs.columns)
        assertEquals(2, costs.rows)
        assertEquals(0, tabs[1].columns)
    }

    @Test
    fun oneCellChangesAndTheRestStays() {
        val changed = Workbooks.withCell(sheet.workbook, 0, "C3", "=SUM(B1:B2)")
        val tabs = Workbooks.tabs(sheet.copy(workbook = changed))
        assertEquals("=SUM(B1:B2)", tabs[0].cells["C3"])
        assertEquals("Rent", tabs[0].cells["A1"])
        assertEquals(160, tabs[0].widths["A"])
        assertEquals("Notes", tabs[1].name)
        // Emptied is cleared, as the server keeps no empty cell.
        assertNull(Workbooks.tabs(sheet.copy(workbook = Workbooks.withCell(changed, 0, "A1", ""))).first().cells["A1"])
    }

    @Test
    fun addressesCountFromA1() {
        assertEquals(0 to 0, Cells.parse("A1"))
        assertEquals(27 to 9, Cells.parse("ab10"))
        assertNull(Cells.parse("A0"))
        assertEquals("Z", Cells.column(25))
        assertEquals("AA", Cells.column(26))
        assertEquals("B4", Cells.address(1, 3))
    }

    @Test
    fun aSaveNamesTheRevisionItWasMadeFrom() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("""{"data":{"saveSheet":{"id":"4","name":"Costs","revision":8,"workbook":"{}","values":"{}"}}}""").build())
            val saved = SheetApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES)).save("4", "{\"tabs\":[]}", 7)
            assertEquals(8, saved.revision)
            val sent = OrknuxJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["variables"]!!.jsonObject
            assertEquals("7", sent["r"]!!.jsonPrimitive.content)
            assertTrue(sent["b"]!!.jsonPrimitive.content.contains("tabs"))
        }
    }
}
