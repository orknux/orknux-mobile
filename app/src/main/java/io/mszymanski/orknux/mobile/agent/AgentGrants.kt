package io.mszymanski.orknux.mobile.agent

import kotlinx.serialization.Serializable

/** The skill catalog the server brings itself, which every agent holds. */
const val BUILT_IN_SKILL_CATALOG = "orknux_skills"

/** The group the server's own tools and skills are listed under. */
const val BUILT_IN = "Built in"

private val HTTP_TOOLS = setOf("http_get", "http_request", "http_download")

@Serializable
data class BuiltInTool(
    val name: String,
    /** Which wider grant hands it over, or GRANT for one granted like any other. */
    val governance: String? = null,
    val summary: String? = null,
    /** Why the installation withholds it from every agent now. */
    val unavailable: String? = null,
    val startsHidden: Boolean? = null,
    val startsOffered: Boolean? = null,
    val fixedAlways: Boolean? = null,
)

@Serializable
data class WorkspaceTool(val id: String, val name: String = "", val enabled: Boolean = true, val summary: String? = null)

@Serializable
data class PluginTool(val name: String, val description: String? = null, val plugin: String? = null, val functionId: String? = null)

@Serializable
data class WorkspaceSkill(
    val id: String,
    val key: String,
    val name: String = "",
    val description: String? = null,
    val enabled: Boolean = true,
    val catalogId: String? = null,
)

@Serializable
data class PluginSkill(val key: String, val name: String = "", val description: String? = null)

@Serializable
data class PluginSkillCatalog(val name: String, val plugin: String? = null, val skills: List<PluginSkill> = emptyList())

data class SkillData(val own: List<WorkspaceSkill>, val catalogs: List<NamedCount>, val plugins: List<PluginSkillCatalog>)

/** A catalog or server: its id, its name, and how much it holds. */
@Serializable
data class NamedCount(val id: String, val name: String = "", val count: Int? = null)

data class VariableCatalog(val id: String, val name: String, val count: Int, val grant: String?, val from: String?)

@Serializable
data class ShareReceived(val kind: String, val componentName: String? = null, val grant: String, val ownerWorkspaceName: String? = null)

@Serializable
data class Connection(val id: String, val name: String = "", val type: String = "")

@Serializable
data class WorkspaceLimits(val unsafeBuiltInTools: Boolean = false, val chatMaxRounds: Int? = null, val chatMaxRoundsDefault: Int? = null)

/** What the grant lists choose from; each part read on its own, so one that failed leaves the rest. */
data class Catalogues(
    val builtInTools: Result<List<BuiltInTool>>,
    val workspaceTools: Result<List<WorkspaceTool>>,
    val pluginTools: Result<List<PluginTool>>,
    val skills: Result<SkillData>,
    val memoryCatalogs: Result<List<NamedCount>>,
    val variableCatalogs: Result<List<VariableCatalog>>,
    val connections: Result<List<Connection>>,
    val agents: Result<List<AgentSummary>>,
    val boxLabels: Result<List<String>>,
    val mcpServers: Result<List<NamedCount>>,
    val limits: WorkspaceLimits?,
) {
    val unsafeBuiltIns: Boolean get() = limits?.unsafeBuiltInTools ?: false

    /** Every tool as one list: the server's own, the workspace's, then what plugins bring that is not named yet. */
    val tools: List<ToolItem> by lazy {
        val rows = builtInTools.getOrDefault(emptyList()).map {
            ToolItem(it.name, BUILT_IN, it.summary, off = false, governance = it.governance, unavailable = it.unavailable, tool = it)
        } + workspaceTools.getOrDefault(emptyList()).map {
            ToolItem(it.name, null, it.summary, off = !it.enabled, governance = null, unavailable = null, tool = null)
        }
        val taken = rows.map { it.name }.toHashSet()
        rows + pluginTools.getOrDefault(emptyList()).filter { taken.add(it.name) }.map {
            ToolItem(it.name, it.plugin, it.description, off = false, governance = null, unavailable = null, tool = null)
        }
    }

    val toolsFailure: Throwable? get() = builtInTools.exceptionOrNull() ?: workspaceTools.exceptionOrNull() ?: pluginTools.exceptionOrNull()

    /** The workspace's catalogs, then the ones plugins bring under a name not taken yet; the built-in among them. */
    val skillCatalogs: List<SkillCatalogItem> by lazy {
        val data = skills.getOrNull() ?: return@lazy emptyList()
        val rows = data.catalogs.map { SkillCatalogItem(it.name, it.count ?: 0, null) }
        val taken = rows.map { it.name }.toHashSet()
        rows + data.plugins.filter { taken.add(it.name) }.map { SkillCatalogItem(it.name, it.skills.size, it.plugin) }
    }

    /** Every skill an agent could hold: the workspace's enabled ones, then every plugin's and the server's. */
    val skillOffers: List<SkillItem> by lazy {
        val data = skills.getOrNull() ?: return@lazy emptyList()
        val named = data.catalogs.associate { it.id to it.name }
        data.own.filter { it.enabled }.map { SkillItem("ws:${it.id}", it.key, it.name, named[it.catalogId].orEmpty(), null, it.description) } +
            data.plugins.flatMap { catalog ->
                catalog.skills.map {
                    val plugin = if (catalog.name == BUILT_IN_SKILL_CATALOG) BUILT_IN else catalog.plugin
                    SkillItem("ps:${catalog.name}:${it.key}", it.key, it.name, catalog.name, plugin, it.description)
                }
            }
    }
}

data class ToolItem(
    val name: String,
    /** The plugin it came from, [BUILT_IN] for the server's own, null for the workspace's. */
    val plugin: String?,
    val summary: String?,
    val off: Boolean,
    val governance: String?,
    val unavailable: String?,
    val tool: BuiltInTool?,
)

data class SkillCatalogItem(val name: String, val count: Int, val plugin: String?)

data class SkillItem(val id: String, val key: String, val name: String, val catalog: String, val plugin: String?, val description: String?)

/** Every list of grants the form has, in the web form's order. */
enum class GrantKind(val title: String, val what: String, val hint: String, val empty: String) {
    MEMORY("Memory catalogs", "memory catalogs", "What it may read of what the workspace knows.", "No memory catalogs in this workspace yet."),
    SECRETS(
        "Secret catalogs", "secret catalogs",
        "Secrets it may hand a box command by name, never seeing them; output that prints one shows ***.",
        "No variable catalogs in this workspace yet.",
    ),
    VARIABLES("Variable catalogs", "variable catalogs", "Plain values it may read and hand a box command; nothing is masked.", "No variable catalogs in this workspace yet."),
    SKILL_CATALOGS("Skill catalogs", "skill catalogs", "The workspace's own catalogs, and the ones its plugins bring.", "No skill catalogs in this workspace yet."),
    SKILLS(
        "Skills", "skills",
        "Every skill in the catalogs granted above. Hide: the agent cannot see or load it. Offer: listed for the agent, which loads it when it applies. " +
            "Always: its whole page is in front of the model every turn, which costs that page on every turn.",
        "No skills in this workspace yet.",
    ),
    TOOLS(
        "Tools", "tools",
        "The workspace's own tools, its plugins' and the ones Orknux brings. Hide: the agent cannot use it. Offer: available, and loaded when a job needs " +
            "it once a tool limit is set. Always: carried in front of the model every turn. A built-in that comes with a wider grant is switched there.",
        "No tools in this workspace yet.",
    ),
    CONNECTIONS(
        "Connections", "connections",
        "Connections it may name where a tool takes one. It is told to use one only when explicitly asked to.",
        "No connections in this workspace yet.",
    ),
    AGENTS(
        "Agents", "agents",
        "Other agents this one may put a question to. The one asked answers in a conversation of its own, with its own tools.",
        "No other agents in this workspace yet.",
    ),
    BOXES(
        "Boxes", "boxes",
        "The boxes it may open a session on, by label: a label granted is every box that carries it. In one it runs commands, so it can do whatever that box allows.",
        "No box carries a label yet. Boxes are set up under Admin → Boxes.",
    ),
    MCP("MCP servers", "MCP servers", "External tool servers this agent can connect to.", "No MCP servers in this workspace yet."),
    ;

    /** Whether a row cycles Hide, Offer and Always rather than being ticked. */
    val threeState: Boolean get() = this == TOOLS || this == SKILLS
}

enum class GrantState { HIDE, OFFER, ALWAYS }

/** One row of a grant list as drawn: what it is, what it holds now, and whether it can be pressed. */
data class GrantRow(
    /** What the grant list stores for it. */
    val value: String,
    val name: String,
    /** Where it came from, for the origin filter; null for the workspace's own. */
    val group: String?,
    val meta: String?,
    val description: String?,
    val state: GrantState,
    /** Why it is switched elsewhere, or null where its control works. */
    val fixed: String?,
    /** Why the installation withholds it from every agent now, or null. */
    val unavailable: String?,
    /** Cycles Offer and Always only. */
    val unhideable: Boolean = false,
    val counted: Boolean = true,
    /** Granted, but nothing in the workspace is called that any more. */
    val orphan: Boolean = false,
) {
    val on: Boolean get() = state != GrantState.HIDE
    val pressable: Boolean get() = fixed == null && unavailable == null
}

/** What one grant list needs to know, worked out once from the form and the catalogues. */
private class Binding(
    val items: List<Candidate>,
    val granted: List<String>,
    val marked: List<String>?,
    val onChange: (AgentEdit, List<String>) -> AgentEdit,
    val onMark: ((AgentEdit, List<String>) -> AgentEdit)?,
    /** How a grant with no row is named. */
    val orphanName: (String) -> String = { it },
)

private class Candidate(
    val value: String,
    val name: String,
    val group: String? = null,
    val meta: String? = null,
    val description: String? = null,
    val fixed: String? = null,
    val unavailable: String? = null,
    val unhideable: Boolean = false,
    val counted: Boolean = true,
)

/**
 * The web form's grant rules (`AgentForm.tsx`), kept apart from the screen so they can be checked.
 *
 * Two of them matter most. A built-in tool handed over by a wider grant reads that grant and is switched
 * there. And a grant nothing in the workspace is called any more is still drawn, last, so it can be taken away.
 */
object Grants {

    fun rows(kind: GrantKind, edit: AgentEdit, catalogues: Catalogues): List<GrantRow> {
        val binding = bind(kind, edit, catalogues)
        val rows = binding.items.map { item ->
            val ticked = item.value in binding.granted || (binding.onMark == null && item.fixed != null)
            val state = when {
                !ticked -> GrantState.HIDE
                binding.onMark == null -> GrantState.OFFER
                item.fixed != null -> GrantState.ALWAYS
                binding.marked.orEmpty().contains(item.value) -> GrantState.ALWAYS
                else -> GrantState.OFFER
            }
            GrantRow(item.value, item.name, item.group, item.meta, item.description, state, item.fixed, item.unavailable, item.unhideable, item.counted)
        }
        val known = rows.map { it.value }.toHashSet()
        val orphans = binding.granted.filter { it !in known }.distinct().map {
            GrantRow(it, binding.orphanName(it), null, "not in this workspace", null, GrantState.OFFER, null, null, orphan = true)
        }
        return rows + orphans
    }

    /** What a press on [value]'s row does: a tick flips; a tool or skill goes Hide, Offer, Always and round again. */
    fun press(kind: GrantKind, value: String, edit: AgentEdit, catalogues: Catalogues): AgentEdit {
        val binding = bind(kind, edit, catalogues)
        val row = rows(kind, edit, catalogues).firstOrNull { it.value == value } ?: return edit
        val granted = binding.granted
        if (row.orphan) return binding.onChange(edit, granted - value)
        val onMark = binding.onMark
        if (onMark == null) {
            if (row.fixed != null) return edit
            return binding.onChange(edit, if (row.on) granted - value else granted + value)
        }
        if (!row.pressable) return edit
        val marked = binding.marked.orEmpty()
        return when (row.state) {
            GrantState.ALWAYS if row.unhideable -> onMark(edit, marked - value)
            GrantState.HIDE -> binding.onChange(edit, granted + value)
            GrantState.OFFER -> onMark(edit, marked + value)
            GrantState.ALWAYS -> onMark(binding.onChange(edit, granted - value), marked - value)
        }
    }

    /** The rows "Select all" acts on among [shown]: never one switched elsewhere, withheld, or not this list's to hide. */
    fun pickable(shown: List<GrantRow>): List<GrantRow> = shown.filter { !it.orphan && it.pressable && !it.unhideable }

    /** Grants every row in [values], or clears them all when they are all granted already. */
    fun pressAll(kind: GrantKind, values: List<String>, grant: Boolean, edit: AgentEdit, catalogues: Catalogues): AgentEdit {
        val binding = bind(kind, edit, catalogues)
        val granted = binding.granted
        return binding.onChange(edit, if (grant) granted + values.filter { it !in granted } else granted.filter { it !in values })
    }

    /** The line under a list's name on the main page: how many of how many, and how many always. */
    fun summary(kind: GrantKind, edit: AgentEdit, catalogues: Catalogues?): String {
        if (catalogues == null) return held(kind, edit)
        val rows = rows(kind, edit, catalogues)
        val countable = rows.count { !it.orphan && it.counted }
        if (countable == 0 && rows.none { it.orphan }) return "None in this workspace"
        val here = rows.count { it.on && it.counted }
        val always = if (kind.threeState) rows.count { it.state == GrantState.ALWAYS && !it.orphan } else 0
        return "$here of $countable granted" + if (always > 0) " · $always always" else ""
    }

    private fun held(kind: GrantKind, edit: AgentEdit): String = when (kind) {
        GrantKind.TOOLS -> "${edit.tools.size} granted"
        GrantKind.SKILLS -> "${edit.requiredSkills.size} always · ${edit.hiddenSkills.size} hidden"
        else -> "${stored(kind, edit).size} granted"
    }

    private fun stored(kind: GrantKind, edit: AgentEdit): List<String> = when (kind) {
        GrantKind.MEMORY -> edit.memoryCatalogs
        GrantKind.SECRETS -> edit.secretCatalogs
        GrantKind.VARIABLES -> edit.variableCatalogs
        GrantKind.SKILL_CATALOGS -> edit.skillCatalogs
        GrantKind.SKILLS -> edit.requiredSkills
        GrantKind.TOOLS -> edit.tools
        GrantKind.CONNECTIONS -> edit.connectionIds
        GrantKind.AGENTS -> edit.agentIds
        GrantKind.BOXES -> edit.boxLabels
        GrantKind.MCP -> edit.mcpServers
    }

    /** Whether [kind]'s list could not be read, in words; null when it was. */
    fun failure(kind: GrantKind, catalogues: Catalogues): String? {
        val failed = when (kind) {
            GrantKind.MEMORY -> catalogues.memoryCatalogs.exceptionOrNull()
            GrantKind.SECRETS, GrantKind.VARIABLES -> catalogues.variableCatalogs.exceptionOrNull()
            GrantKind.SKILL_CATALOGS, GrantKind.SKILLS -> catalogues.skills.exceptionOrNull()
            GrantKind.TOOLS -> catalogues.toolsFailure
            GrantKind.CONNECTIONS -> catalogues.connections.exceptionOrNull()
            GrantKind.AGENTS -> catalogues.agents.exceptionOrNull()
            GrantKind.BOXES -> catalogues.boxLabels.exceptionOrNull()
            GrantKind.MCP -> catalogues.mcpServers.exceptionOrNull()
        } ?: return null
        return "Could not read the ${kind.what}: ${failed.message ?: "the server did not answer"}. What is granted is still shown."
    }

    /**
     * Orknux access switched: on, the orknux_ tools that start on come with it, as on the web; off leaves the
     * grants stored, and the rows read Hide until it is on again.
     */
    fun withOrknux(edit: AgentEdit, on: Boolean, catalogues: Catalogues?): AgentEdit {
        if (!on || catalogues == null) return edit.copy(orknuxAccess = on)
        val startingOn = catalogues.tools.filter { it.governance == "ORKNUX_ACCESS" && it.tool?.startsHidden != true }.map { it.name }
        val startingAlways = catalogues.tools.filter { it.name in startingOn && it.tool?.startsOffered != true }.map { it.name }
        return edit.copy(
            orknuxAccess = true,
            tools = edit.tools + startingOn.filter { it !in edit.tools },
            requiredTools = edit.requiredTools + startingAlways.filter { it !in edit.requiredTools },
        )
    }

    private fun bind(kind: GrantKind, edit: AgentEdit, c: Catalogues): Binding = when (kind) {
        GrantKind.MEMORY -> Binding(
            c.memoryCatalogs.getOrDefault(emptyList()).map { Candidate(it.name, it.name, meta = it.count?.toString()) },
            edit.memoryCatalogs, null, { e, v -> e.copy(memoryCatalogs = v) }, null,
        )
        GrantKind.SECRETS -> Binding(variableItems(c), edit.secretCatalogs, null, { e, v -> e.copy(secretCatalogs = v) }, null)
        GrantKind.VARIABLES -> Binding(variableItems(c), edit.variableCatalogs, null, { e, v -> e.copy(variableCatalogs = v) }, null)
        GrantKind.SKILL_CATALOGS -> Binding(
            c.skillCatalogs.map {
                if (it.name == BUILT_IN_SKILL_CATALOG) {
                    Candidate(it.name, it.name, BUILT_IN, "Every agent has it", fixed = "Built in: every agent has it.")
                } else {
                    Candidate(it.name, it.name, it.plugin, it.plugin ?: it.count.toString())
                }
            },
            edit.skillCatalogs, null, { e, v -> e.copy(skillCatalogs = v.filter { it != BUILT_IN_SKILL_CATALOG }) }, null,
        )
        GrantKind.SKILLS -> skills(edit, c)
        GrantKind.TOOLS -> tools(edit, c)
        GrantKind.CONNECTIONS -> {
            val all = c.connections.getOrDefault(emptyList())
            Binding(
                all.map { Candidate(it.id, it.name, meta = it.type.lowercase()) },
                edit.connectionIds, null, { e, v -> e.copy(connectionIds = v) }, null,
                orphanName = { "#$it" },
            )
        }
        GrantKind.AGENTS -> Binding(
            c.agents.getOrDefault(emptyList()).map { Candidate(it.id, it.name, meta = it.modelName ?: "no model", description = it.description) },
            edit.agentIds, null, { e, v -> e.copy(agentIds = v) }, null,
            orphanName = { "#$it" },
        )
        GrantKind.BOXES -> Binding(c.boxLabels.getOrDefault(emptyList()).map { Candidate(it, it) }, edit.boxLabels, null, { e, v -> e.copy(boxLabels = v) }, null)
        GrantKind.MCP -> Binding(
            c.mcpServers.getOrDefault(emptyList()).map { Candidate(it.name, it.name, meta = it.count?.let { n -> "$n tools" }) },
            edit.mcpServers, null, { e, v -> e.copy(mcpServers = v) }, null,
        )
    }

    private fun variableItems(c: Catalogues) = c.variableCatalogs.getOrDefault(emptyList()).map {
        if (it.grant == null) {
            Candidate(it.name, it.name, meta = it.count.toString())
        } else {
            Candidate(it.grant, it.name, group = "Shared by ${it.from.orEmpty()}", meta = "from ${it.from.orEmpty()}")
        }
    }

    private fun inScope(skill: SkillItem, catalogs: List<String>) = skill.catalog == BUILT_IN_SKILL_CATALOG || skill.catalog in catalogs

    /** Ticked means offered and the server stores the opposite, the hidden ones; a skill out of its catalog's reach reads Hide. */
    private fun skills(edit: AgentEdit, c: Catalogues): Binding {
        val offers = c.skillOffers
        val inScope = offers.filter { inScope(it, edit.skillCatalogs) }.map { it.key }
        val offered = inScope.filter { it !in edit.hiddenSkills }
        return Binding(
            offers.map { skill ->
                Candidate(
                    skill.key, skill.name, skill.plugin, skill.plugin ?: skill.catalog, skill.description,
                    fixed = if (inScope(skill, edit.skillCatalogs)) null else "Its catalog, ${skill.catalog}, is not granted. Grant it under Skill catalogs to use this skill.",
                )
            },
            offered,
            edit.requiredSkills,
            { e, keys ->
                val wanted = keys.toHashSet()
                val scope = offers.filter { inScope(it, e.skillCatalogs) }.map { it.key }
                e.copy(hiddenSkills = scope.filter { it !in wanted }.distinct(), requiredSkills = e.requiredSkills.filter { it in wanted })
            },
            { e, marked -> e.copy(requiredSkills = marked.distinct()) },
        )
    }

    private fun comesWithGrant(governance: String?, edit: AgentEdit): Boolean = when (governance) {
        "SKILL_CATALOGS" -> edit.skillCatalogs.isNotEmpty()
        "MEMORY_CATALOGS" -> edit.memoryCatalogs.isNotEmpty()
        "ORKNUX_ACCESS" -> edit.orknuxAccess
        "HTTP_TOOLS" -> edit.tools.any { it in HTTP_TOOLS }
        "BOX_ACCESS" -> edit.boxLabels.isNotEmpty()
        "VARIABLE_CATALOGS" -> edit.secretCatalogs.isNotEmpty() || edit.variableCatalogs.isNotEmpty()
        "MAY_ASK_FOR_TOOLS" -> edit.mayAskForTools
        "ADMIN_WORKSPACE" -> true
        else -> false
    }

    private fun fixedBecause(governance: String?): String? = when (governance) {
        "SKILL_CATALOGS" -> "Granted by the skill catalogs: switch it there."
        "MEMORY_CATALOGS" -> "Granted by the memory catalogs: switch it there."
        "ORKNUX_ACCESS" -> "Granted by Orknux access: switch it there."
        "HTTP_TOOLS" -> "Granted by the HTTP tools: switch it there."
        "BOX_ACCESS" -> "Granted by the box labels: switch it there."
        "VARIABLE_CATALOGS" -> "Granted by the secret and variable catalogs: switch it there."
        "MAY_ASK_FOR_TOOLS" -> "Granted by May ask for more tools: switch it there."
        "ADMIN_WORKSPACE" -> "Granted by this admin workspace: switch it in Admin › Workspaces."
        else -> null
    }

    private const val FIXED_AS_BUILT_IN =
        "Orknux brings this tool, and it is offered to every agent. Allow unsafe built-in tool visibility in this workspace's settings to change it."

    private fun tools(edit: AgentEdit, c: Catalogues): Binding {
        val items = c.tools
        val unsafe = c.unsafeBuiltIns
        val orknuxNames = items.filter { it.governance == "ORKNUX_ACCESS" }.map { it.name }.toHashSet()
        val boxNames = items.filter { it.governance == "BOX_ACCESS" }.map { it.name }
        val boxesHeld = edit.boxLabels.isNotEmpty()
        fun markedHere(governance: String?) = (governance == "ORKNUX_ACCESS" && edit.orknuxAccess) || (governance == "BOX_ACCESS" && boxesHeld)
        val fixedRows = items.filter { fixedBecause(it.governance) != null && !markedHere(it.governance) }
        val fixedNames = fixedRows.map { it.name }.toHashSet()
        val fixedAlwaysNames = if (unsafe) emptyList() else items.filter { it.tool?.fixedAlways == true && it.name in edit.tools }.map { it.name }
        val marked = edit.requiredTools + fixedAlwaysNames.filter { it !in edit.requiredTools }
        val fixedOn = fixedRows.filter { comesWithGrant(it.governance, edit) }.map { it.name }
        val granted = edit.tools.filter { edit.orknuxAccess || it !in orknuxNames } + fixedOn + (if (boxesHeld) boxNames else emptyList())
        return Binding(
            items.map { tool ->
                Candidate(
                    tool.name, tool.name, tool.plugin,
                    meta = tool.plugin ?: if (tool.off) "off" else null,
                    description = tool.summary,
                    fixed = if (markedHere(tool.governance)) {
                        null
                    } else {
                        fixedBecause(tool.governance) ?: if (tool.governance == "GRANT" && !unsafe && tool.tool?.fixedAlways == true) FIXED_AS_BUILT_IN else null
                    },
                    unavailable = tool.unavailable,
                    unhideable = (tool.governance == "BOX_ACCESS" && boxesHeld) || (tool.governance == "GRANT" && !unsafe && tool.tool?.fixedAlways != true),
                    counted = tool.governance != "HTTP_TOOLS",
                )
            },
            granted.distinct(),
            marked,
            { e, names ->
                val kept = names.filter { it !in fixedNames && it !in boxNames }.distinct()
                e.copy(tools = kept, requiredTools = e.requiredTools.filter { it in kept || (boxesHeld && it in boxNames) })
            },
            { e, list -> e.copy(requiredTools = list.distinct()) },
        )
    }
}
