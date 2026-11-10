package io.mszymanski.orknux.mobile.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrantsTest {
    private val edit = AgentEdit(
        name = "Helper", description = "", systemPrompt = "", modelId = null, memoryShare = null, maxRounds = null,
        maxTools = null, chattiness = Chattiness.MEDIUM, orknuxAccess = false, mayAskForTools = false, enabled = true,
    )

    private fun catalogues(
        builtIn: List<BuiltInTool> = emptyList(),
        own: List<WorkspaceTool> = emptyList(),
        skills: SkillData = SkillData(emptyList(), emptyList(), emptyList()),
        servers: List<NamedCount> = emptyList(),
        unsafe: Boolean = false,
    ) = Catalogues(
        builtInTools = Result.success(builtIn),
        workspaceTools = Result.success(own),
        pluginTools = Result.success(emptyList()),
        skills = Result.success(skills),
        memoryCatalogs = Result.success(listOf(NamedCount("1", "General", 14))),
        variableCatalogs = Result.success(emptyList()),
        connections = Result.success(listOf(Connection("1", "Anki", "HTTP"))),
        agents = Result.success(emptyList()),
        boxLabels = Result.success(listOf("local")),
        mcpServers = Result.success(servers),
        limits = WorkspaceLimits(unsafeBuiltInTools = unsafe),
    )

    @Test
    fun aToolGoesHideOfferAlwaysAndBack() {
        val c = catalogues(own = listOf(WorkspaceTool("1", "lookup")))
        fun state(e: AgentEdit) = Grants.rows(GrantKind.TOOLS, e, c).single().state
        var e = edit
        assertEquals(GrantState.HIDE, state(e))
        e = Grants.press(GrantKind.TOOLS, "lookup", e, c)
        assertEquals(GrantState.OFFER, state(e))
        assertEquals(listOf("lookup"), e.tools)
        e = Grants.press(GrantKind.TOOLS, "lookup", e, c)
        assertEquals(GrantState.ALWAYS, state(e))
        assertEquals(listOf("lookup"), e.requiredTools)
        e = Grants.press(GrantKind.TOOLS, "lookup", e, c)
        assertEquals(GrantState.HIDE, state(e))
        assertTrue(e.tools.isEmpty() && e.requiredTools.isEmpty())
    }

    @Test
    fun aToolThatComesWithAWiderGrantReadsItAndCannotBePressed() {
        val c = catalogues(builtIn = listOf(BuiltInTool("memory_search", "MEMORY_CATALOGS"), BuiltInTool("orknux_runs", "ORKNUX_ACCESS")))
        val withMemory = edit.copy(memoryCatalogs = listOf("General"))
        val memory = Grants.rows(GrantKind.TOOLS, withMemory, c).first { it.value == "memory_search" }
        assertEquals(GrantState.ALWAYS, memory.state)
        assertNotNull(memory.fixed)
        assertEquals(withMemory, Grants.press(GrantKind.TOOLS, "memory_search", withMemory, c))
        assertEquals(GrantState.HIDE, Grants.rows(GrantKind.TOOLS, edit, c).first { it.value == "memory_search" }.state)
        // Orknux access on: its tools come with it and cycle like the rest.
        val on = Grants.withOrknux(edit, true, c)
        assertEquals(listOf("orknux_runs"), on.tools)
        assertEquals(null, Grants.rows(GrantKind.TOOLS, on, c).first { it.value == "orknux_runs" }.fixed)
    }

    @Test
    fun theServersOwnToolsCannotBeHiddenUnlessTheWorkspaceAllowsIt() {
        val c = catalogues(builtIn = listOf(BuiltInTool("note_to_self", "GRANT", fixedAlways = false)))
        val row = Grants.rows(GrantKind.TOOLS, edit.copy(tools = listOf("note_to_self"), requiredTools = listOf("note_to_self")), c).single()
        assertTrue(row.unhideable)
        val pressed = Grants.press(GrantKind.TOOLS, "note_to_self", edit.copy(tools = listOf("note_to_self"), requiredTools = listOf("note_to_self")), c)
        assertEquals(listOf("note_to_self"), pressed.tools)
        assertTrue(pressed.requiredTools.isEmpty())
        assertFalse(Grants.rows(GrantKind.TOOLS, edit, catalogues(builtIn = c.builtInTools.getOrThrow(), unsafe = true)).single().unhideable)
    }

    @Test
    fun aSkillOutsideItsCatalogReadsHideAndHidingOneIsStoredAsHidden() {
        val data = SkillData(
            own = listOf(WorkspaceSkill("5", "notes", "Notes", catalogId = "2")),
            catalogs = listOf(NamedCount("2", "mine", 1)),
            plugins = listOf(PluginSkillCatalog(BUILT_IN_SKILL_CATALOG, "Orknux", listOf(PluginSkill("angryman", "Angryman")))),
        )
        val c = catalogues(skills = data)
        val rows = Grants.rows(GrantKind.SKILLS, edit, c)
        assertEquals(GrantState.HIDE, rows.first { it.value == "notes" }.state)
        assertNotNull(rows.first { it.value == "notes" }.fixed)
        assertEquals(GrantState.OFFER, rows.first { it.value == "angryman" }.state)
        // Offer, Always, then Hide: stored as required, then hidden.
        var e = Grants.press(GrantKind.SKILLS, "angryman", edit, c)
        assertEquals(listOf("angryman"), e.requiredSkills)
        e = Grants.press(GrantKind.SKILLS, "angryman", e, c)
        assertEquals(listOf("angryman"), e.hiddenSkills)
        assertTrue(e.requiredSkills.isEmpty())
    }

    @Test
    fun aGrantNothingIsCalledIsDrawnAndCanBeTakenAway() {
        val c = catalogues()
        val held = edit.copy(mcpServers = listOf("test"))
        val row = Grants.rows(GrantKind.MCP, held, c).single()
        assertTrue(row.orphan && row.on)
        assertTrue(Grants.press(GrantKind.MCP, "test", held, c).mcpServers.isEmpty())
    }

    @Test
    fun selectAllGrantsWhatIsNamedAndTheBuiltInCatalogIsNeverSent() {
        val data = SkillData(emptyList(), listOf(NamedCount("2", "mine", 1)), listOf(PluginSkillCatalog(BUILT_IN_SKILL_CATALOG, "Orknux")))
        val c = catalogues(skills = data)
        val rows = Grants.rows(GrantKind.SKILL_CATALOGS, edit, c)
        val values = Grants.pickable(rows).map { it.value }
        assertEquals(listOf("mine"), values)
        assertEquals(listOf("mine"), Grants.pressAll(GrantKind.SKILL_CATALOGS, values, true, edit, c).skillCatalogs)
        assertEquals("1 of 2 granted", Grants.summary(GrantKind.SKILL_CATALOGS, edit, c))
    }
}
