"""A made-up Orknux server for scripts/screenshots.sh to photograph.

The pictures go in a public repository, so they must never show anybody's real
chats: this answers only what the app's screens ask, with invented data.

    python scripts/screenshot_server.py [port]
"""
import json
import queue
import threading
import os
import re
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

AGENT = "Support responder"
TURNS_ELSEWHERE = []
STREAM_FIRST_AFTER = int(os.environ.get("STREAM_FIRST_AFTER", 0))
STREAM_PIECES = int(os.environ.get("STREAM_PIECES", 25))
WORKSPACE = {
    "id": "1", "name": "Northwind Support", "transcriptionModelId": "2", "speechModelId": "3",
    "voiceButtonHidden": False,
}
# A second workspace for the top-left menu to switch to; WORKSPACES=12 lists more, to see its search.
MORE_WORKSPACES = [{**WORKSPACE, "id": str(i + 2), "name": name} for i, name in enumerate(
    ["Northwind Sales", "Billing operations", "Customer research", "Field service", "Finance close", "Hiring",
     "Infrastructure", "Legal review", "Marketing site", "Partner programme", "Product docs", "Quality",
     "Release train", "Security"][:max(1, int(os.environ.get("WORKSPACES", 2)) - 1)])]
# A 1.7.0 server, unless SERVER_170=0 asks for one from before it, which refuses the fields 1.7.0 added.
SINCE_170 = os.environ.get("SERVER_170", "1") != "0"
# SERVER_180=0 makes it a 1.7 server: no threads, quotes, channel files, @all or search.
SINCE_180 = os.environ.get("SERVER_180", "1") != "0"
NEW_IN_180 = ["chatsAnswering", "repliesWakeAgents", "parentIndex", "searchGroupChatMessages", "issueProjects", "projectIds", "project {"]
NEW_IN_170 = ["chatFailure", "providerType", "chooseChatModel", "dismissChatGoal", "spent {", "reactions {", "groupChatReads", "reactToGroupChatMessage"]
# The workspace's models, each on a provider of an invented name; the kinds are the server's own.
MODELS = [
    {"id": "1", "name": "Flash", "kind": "CHAT", "providerName": "Northwind models", "providerType": "GEMINI", "contextWindow": 131072},
    {"id": "2", "name": "Quill", "kind": "CHAT", "providerName": "Northwind Anthropic", "providerType": "ANTHROPIC", "contextWindow": 200000},
    {"id": "3", "name": "Atlas", "kind": "CHAT", "providerName": "Northwind OpenAI", "providerType": "OPENAI", "contextWindow": 128000},
    {"id": "4", "name": "Workshop llama", "kind": "CHAT", "providerName": "Bench box", "providerType": "OLLAMA", "contextWindow": 32768},
    {"id": "5", "name": "Tiny local", "kind": "CHAT", "providerName": "Laptop", "providerType": "LLAMA_CPP", "contextWindow": 8192},
    {"id": "6", "name": "Embedder", "kind": "EMBEDDING", "providerName": "Northwind OpenAI", "providerType": "OPENAI", "contextWindow": 8192},
]
AGENTS = [
    {"id": "1", "name": AGENT, "enabled": True, "modelId": "1", "modelName": "Flash", "providerType": "GEMINI",
     "description": "Answers customers and keeps the billing runs in view."},
    {"id": "2", "name": "Release notes writer", "enabled": True, "modelId": "2", "modelName": "Quill", "providerType": "ANTHROPIC",
     "description": "Turns a week of merged work into notes a customer can read."},
    {"id": "3", "name": "Incident triage", "enabled": False, "modelId": None, "modelName": None,
     "description": "Sorts new incidents by how many customers they reach."},
]
# The agent's settings, as `agent(id)` returns them; every name in it is invented.
AGENT_SETTINGS = {
    "id": "1", "workspaceId": "1", "name": AGENT, "description": AGENTS[0]["description"],
    "systemPrompt": "You answer Northwind's customers. Check the billing runs before you promise anything.",
    "enabled": True, "modelId": "1", "modelName": "Flash", "icon": None, "orknuxAccess": True, "mayAskForTools": True,
    "memoryShare": 20, "maxRounds": None, "maxTools": 40, "chattiness": "LOW",
    "tools": ["current_time", "note_to_self", "billing_runs", "refund_lookup", "ticket_open", "orknux_runs"],
    "requiredTools": ["note_to_self", "billing_runs"],
    "skillCatalogs": ["Support playbooks"], "hiddenSkills": [], "requiredSkills": ["tone"],
    "memoryCatalogs": ["Customers"], "connectionIds": ["1"], "agentIds": ["2"], "mcpServers": [], "boxLabels": [],
    "secretCatalogs": [], "variableCatalogs": ["Billing"],
}
BUILT_IN_TOOLS = [
    {"name": "current_time", "governance": "GRANT", "summary": "Tells you the current date and time."},
    {"name": "note_to_self", "governance": "GRANT", "summary": "Writes something down for yourself, kept for the whole conversation."},
    {"name": "memory_search", "governance": "MEMORY_CATALOGS", "summary": "Searches the memory catalogs you were granted."},
    {"name": "orknux_runs", "governance": "ORKNUX_ACCESS", "summary": "Lists the workspace's recent workflow runs."},
]
WORKSPACE_TOOLS = [
    {"id": "1", "name": "billing_runs", "enabled": True, "summary": "The last nightly billing exports and how each ended."},
    {"id": "2", "name": "refund_lookup", "enabled": True, "summary": "Finds a refund by order number."},
    {"id": "3", "name": "invoice_resend", "enabled": True, "summary": "Sends an invoice to the customer again."},
    {"id": "4", "name": "status_page_post", "enabled": False, "summary": "Posts an update to the status page."},
]
PLUGIN_TOOLS = [
    {"name": "ticket_open", "description": "Opens a support ticket.", "plugin": "Helpdesk", "functionId": None},
    {"name": "ticket_search", "description": "Searches support tickets by words or customer.", "plugin": "Helpdesk", "functionId": None},
    {"name": "calendar_find", "description": "Finds a free slot in a shared calendar.", "plugin": "Calendar", "functionId": None},
]


def session(id, title, at, unread=0, pinned=False, llm=None, mode="AUTO"):
    return {
        "id": id, "workspaceId": "1", "title": title, "pinned": pinned, "modelName": "Flash",
        "createdAt": at, "lastMessageAt": at, "unreadCount": unread, "agentId": "1", "agentName": AGENT,
        "llmSessionId": llm, "mode": mode, "modelId": "1", "providerType": "GEMINI",
    }


SESSIONS = [
    session("1", "Drafting the customer update", "2026-10-26T21:40:00Z", pinned=True),
    session("2", "Retiring the legacy billing webhook", "2026-10-26T21:38:00Z", unread=1, llm="20", mode="PLAN"),
    session("3", "Filing the billing incident", "2026-10-26T18:12:00Z", unread=2),
    session("4", "First-reply target for October", "2026-10-25T16:05:00Z"),
    session("5", "Pictures for the winter mailing", "2026-10-24T11:30:00Z"),
    session("6", "First checks for a login fault", "2026-10-23T09:48:00Z"),
]
DRAFT = (
    "Here's the draft:\n\n**Subject: Nightly billing export, the last three runs**\n\n"
    "The nightly billing export failed on the last three runs, so invoices for those nights have not "
    "reached your billing system. The cause is a schema change on our side, and no action is needed from you.\n\n"
    "Two things to settle before you send:\n\n"
    "- **The timezone.** Pin it in the message: the next run is quoted in UTC.\n"
    "- **The backfill.** It stays an open question rather than a promise.\n"
)
MESSAGES = {
    "1": [
        {"role": "user", "content": "Draft an update for customers about the failed billing export."},
        {"role": "thought", "thinking": "Check the runs first, then write it for a customer.", "thinkingMillis": 4200.0},
        {"role": "tool", "actor": "executions", "content": '{"workflow":"Nightly billing export","limit":3}'},
        {"role": "tool", "actor": "memory_save", "content": '{"note":"Backfill still open"}'},
        {"role": "assistant", "content": DRAFT, "at": "2026-10-26T21:40:00Z", "thinking": "Keep it short.", "thinkingMillis": 2100.0},
    ],
    "3": [
        {"role": "user", "content": "File the billing incident and attach the report."},
        {"role": "assistant", "content": "Filed. The report is attached.", "at": "2026-10-26T18:12:00Z",
         "attachments": [{"id": "9", "filename": "incident-report.txt", "contentType": "text/plain", "sizeBytes": 26.0}]},
    ],
    "6": [
        {"role": "user", "content": "Why can't Northwind's EU customers sign in since this morning?"},
    ],
    "2": [
        {"role": "user", "content": "Work out how we retire the legacy billing webhook without breaking anything."},
        {"role": "assistant", "content": "I've put the plan to you here. I'll carry it out once you approve it.", "at": "2026-10-26T21:38:00Z"},
    ],
}
PLAN = {
    "id": "7", "kind": "agent.plan", "askedBy": AGENT,
    "question": "The legacy webhook is still called by **Nightly billing export** and **Refund notice**.\n\n"
                "1. Point both at the new billing connection.\n2. Run each once and compare the output.\n"
                "3. Switch the webhook off and leave it a week.",
    "options": [{"id": "approve", "label": "Approve"}, {"id": "keep", "label": "Keep planning"}, {"id": "reject", "label": "Reject"}],
    "items": [], "chosen": None, "multiple": False, "allowsText": True,
}


def ago(minutes):
    """An instant that many minutes before the server started, so the list's ages read as a morning's news."""
    return time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(time.time() - minutes * 60))


# The feeds: invented publications, so nothing here is anybody's real news.
FEED_SOURCES = [
    {"id": "1", "workspaceId": "1", "kind": "RSS", "name": "Northwind engineering", "url": "https://engineering.northwind.example/feed.xml",
     "siteUrl": "https://engineering.northwind.example", "lastFetchedAt": ago(12), "lastError": None, "updateEvery": "DEFAULT",
     "defaultUpdateMinutes": 30},
    {"id": "2", "workspaceId": "1", "kind": "RSS", "name": "Payments weekly", "url": "https://payments-weekly.example/rss",
     "siteUrl": "https://payments-weekly.example", "lastFetchedAt": ago(40), "lastError": None, "updateEvery": "HOUR",
     "defaultUpdateMinutes": 30},
    {"id": "3", "workspaceId": "1", "kind": "SEARCH", "name": "Chargeback rules", "url": None, "query": "chargeback rule changes",
     "news": True, "lastFetchedAt": ago(95), "lastError": None, "updateEvery": "HOURS_6", "defaultUpdateMinutes": 30},
    {"id": "4", "workspaceId": "1", "kind": "RSS", "name": "Support ops digest", "url": "https://support-ops.example/feed",
     "lastFetchedAt": ago(300), "lastError": "The feed answered 503 Service Unavailable.", "updateEvery": "DEFAULT",
     "defaultUpdateMinutes": 30},
    # A fediverse community somebody else keeps in a list they share: theirs to change, as 1.5.8 says with canEdit.
    {"id": "5", "workspaceId": "1", "kind": "LEMMY", "name": "Payments community", "url": None,
     "lemmy": {"instance": "https://forum.example", "community": "payments", "reads": "COMMUNITY"},
     "lastFetchedAt": ago(20), "lastError": None, "updateEvery": "DEFAULT", "defaultUpdateMinutes": 30,
     "canEdit": False, "owner": "Ben Okafor"},
]
FEED_ITEMS = [
    {"id": "101", "sourceId": "1", "title": "How we cut the nightly billing export from forty minutes to six",
     "summary": "Batching the ledger reads and streaming the CSV instead of building it in memory.", "author": "Dana Whitfield", "at": 31},
    {"id": "102", "sourceId": "2", "title": "Card networks publish the 2027 dispute timelines",
     "summary": "Shorter windows for merchants to answer, and a new pre-dispute step.", "author": None, "at": 58},
    {"id": "103", "sourceId": "3", "title": "What the new chargeback evidence rules mean for subscriptions",
     "summary": "Proof of cancellation flows now counts as compelling evidence.", "author": None, "at": 140},
    {"id": "104", "sourceId": "1", "title": "Retiring the legacy webhook without waking anyone up",
     "summary": "Two callers, one week of shadow traffic, and a switch nobody noticed.", "author": "Sam Okafor", "at": 300, "read": True},
    {"id": "105", "sourceId": "2", "title": "Refund fraud is moving to the support desk",
     "summary": "Social engineering of agents now outpaces stolen cards in three surveys.", "author": None, "at": 600, "bookmarked": True},
    {"id": "106", "sourceId": "4", "title": "Writing macros customers do not recognise as macros",
     "summary": "Short, specific, and with one question at the end.", "author": "Priya Nair", "at": 1500, "read": True},
    {"id": "107", "sourceId": "1", "title": "Our on-call handbook, one year in",
     "summary": "What we kept, what we dropped, and the page we wish we had written first.", "author": "Dana Whitfield", "at": 2900, "read": True},
    {"id": "108", "sourceId": "2", "title": "Instant payouts: the reconciliation nobody budgets for",
     "summary": "Faster money means more partial states to explain.", "author": None, "at": 4400},
    # Marked NSFW by its server - a spoiler of a card network's rules, here - so the reader hides its pictures.
    {"id": "109", "sourceId": "5", "title": "Spoilers: the dispute form screenshots before they are announced",
     "summary": "Pictures of next year's forms, posted early.", "author": "ledgerwatch", "at": 900, "sensitive": True},
]
for one in FEED_ITEMS:
    source = next(s for s in FEED_SOURCES if s["id"] == one["sourceId"])
    one.update({"sourceName": source["name"], "link": (source.get("siteUrl") or "https://news.example") + "/" + one["id"],
                "imageUrl": None, "publishedAt": ago(one.pop("at")), "read": one.get("read", False),
                "bookmarked": one.get("bookmarked", False), "discussionUrl": None, "points": None, "commentCount": None,
                "sensitive": one.get("sensitive", False)})
FEED_SUMMARIES = {}
ARTICLE = """<p>Every night at two the export read each ledger row on its own, built the whole file in memory, and
only then wrote it out. With the customer base three times what it was when it was written, that took forty minutes
and, twice last month, the whole of the box's memory.</p>
<h2>What changed</h2>
<ul><li>Ledger rows are read a thousand at a time, ordered by account.</li>
<li>The CSV is streamed to storage as it is written, so memory stays flat.</li>
<li>Accounts with no movement since the last run are skipped.</li></ul>
<blockquote>The export now finishes in six minutes, and the alert that woke support twice last month has not fired since.</blockquote>
<p>The <a href="https://engineering.northwind.example/billing">billing runs page</a> shows each night's run and how it ended.</p>
<pre><code>batch_size = 1000
stream_to = "exports/billing/{date}.csv"</code></pre>
<h2>What we tried first</h2>
<p>A bigger box came first, as it usually does. It bought a month, and the month after it the export was back where
it started, only more expensive. Reading in parallel was next; it finished sooner on quiet nights and fell over on
busy ones, when two readers asked the ledger for the same accounts at once.</p>
<p>The change that held was the dull one: read in order, write as you go, and skip what has not moved. None of it is
clever, which is why it took three people a week to agree on it.</p>
<h2>What is left</h2>
<p>The export still runs at two, when the ledger is quietest. Moving it earlier would mean reading while invoices are
still being written, and the batch reader does not yet know how to wait for a page that is half done.</p>
<p>The support team asked for one more thing: a line in the incident channel when the export finishes, so nobody
has to open the runs page to find out. That is in this week's work.</p>"""


def feed_sources():
    for source in FEED_SOURCES:
        mine = [i for i in FEED_ITEMS if i["sourceId"] == source["id"]]
        source.update({"itemCount": len(mine), "unreadCount": sum(1 for i in mine if not i["read"])})
        source.setdefault("query", None)
        source.setdefault("news", False)
        source.setdefault("workflowId", None)
        source.setdefault("workflowName", None)
        source.setdefault("siteUrl", None)
        source.setdefault("canEdit", True)
        source.setdefault("owner", "alice")
    return FEED_SOURCES


# The directory's feeds beside the made-up sources, as feedRecommendations answers.
FEED_RECOMMENDATIONS = [
    {"title": "Ledger notes", "url": "https://ledger-notes.example/feed", "category": "Finance",
     "because": ["Payments weekly", "Northwind engineering"]},
    {"title": "The dispute desk", "url": "https://dispute-desk.example/rss", "category": "Payments",
     "because": ["Chargeback rules"]},
    {"title": "Queue and reply", "url": "https://queue-and-reply.example/feed.xml", "category": "Customer support",
     "because": ["Support ops digest"]},
    {"title": "Runbook weekly", "url": "https://runbook-weekly.example/feed", "category": "Engineering",
     "because": ["Northwind engineering", "Support ops digest", "Payments weekly"]},
    {"title": "Card scheme bulletin", "url": "https://card-schemes.example/rss", "category": "Payments",
     "because": ["Payments weekly", "Chargeback rules"]},
    {"title": "Help centre craft", "url": "https://help-centre-craft.example/feed", "category": "Customer support",
     "because": ["Support ops digest"]},
    {"title": "Small ops", "url": "https://small-ops.example/feed", "category": "Engineering",
     "because": ["Northwind engineering"]},
]


def feed_answer(query, variables):
    """The feeds' questions, or None for any other."""
    if "summarizeFeedItems" in query:
        return {"summarizeFeedItems": "- **Billing** - the nightly export now takes six minutes.\n"
                                      "- **Disputes** - card networks shorten the windows to answer, and add a pre-dispute step.\n"
                                      "- **Fraud** - refund fraud is moving from stolen cards to talking support agents round."}
    if "summarizeFeedItem" in query:
        text = {"GIST": "The billing export streams its file now, and takes six minutes instead of forty.",
                "BRIEF": "The nightly billing export used to read rows one by one and hold the whole file in memory.\n\n"
                         "- Rows are now read a thousand at a time.\n- The CSV streams to storage as it is written.\n"
                         "- Idle accounts are skipped.\n\nIt finishes in six minutes, and the memory alert has not fired since.",
                }.get(variables.get("d"), "A longer summary of the article, in a few paragraphs.")
        FEED_SUMMARIES[(variables["i"], variables["a"], variables.get("d"))] = text
        return {"summarizeFeedItem": text}
    if "feedSummary(" in query:
        return {"feedSummary": FEED_SUMMARIES.get((variables["i"], variables["a"], variables.get("d")))}
    if "markFeedItemRead" in query or "bookmarkFeedItem" in query:
        item = next(i for i in FEED_ITEMS if i["id"] == variables["i"])
        if "markFeedItemRead" in query:
            item["read"] = variables["r"]
            return {"markFeedItemRead": item}
        item["bookmarked"] = variables["b"]
        return {"bookmarkFeedItem": item}
    if "markFeedRead" in query:
        hit = [i for i in FEED_ITEMS if variables.get("s") in (None, i["sourceId"]) and not i["read"]]
        for i in hit:
            i["read"] = True
        return {"markFeedRead": len(hit)}
    if "refreshFeeds" in query:
        return {"refreshFeeds": feed_sources()}
    if "refreshFeedSource" in query:
        return {"refreshFeedSource": next(s for s in feed_sources() if s["id"] == variables["i"])}
    if "feedPreview" in query:
        url = variables["u"]
        if "." not in url:
            raise ValueError("That address leads to no feed: it is not an address.")
        return {"feedPreview": {"url": url if url.startswith("http") else "https://" + url, "title": "Field notes",
                                "siteUrl": None, "titles": ["Notes from a week of answering refunds", "The macro we deleted"]}}
    if "feedRecommendations" in query:
        followed = {s.get("url") for s in FEED_SOURCES}
        found = [dict(r, description=None, language="en") for r in FEED_RECOMMENDATIONS if r["url"] not in followed]
        return {"feedRecommendations": found[: variables.get("n") or 10]}
    if "addFeedSource" in query:
        given = variables["input"]
        known = next((r["title"] for r in FEED_RECOMMENDATIONS if r["url"] == given["url"]), None)
        source = {"id": str(len(FEED_SOURCES) + 10), "workspaceId": "1", "kind": "RSS", "name": given.get("name") or known or "Field notes",
                  "url": given["url"], "lastFetchedAt": ago(0), "lastError": None, "updateEvery": "DEFAULT", "defaultUpdateMinutes": 30}
        FEED_SOURCES.append(source)
        return {"addFeedSource": next(s for s in feed_sources() if s is source)}
    if "updateFeedSource" in query:
        source = next(s for s in FEED_SOURCES if s["id"] == variables["i"])
        for key, field in (("n", "name"), ("u", "url"), ("e", "updateEvery")):
            if variables.get(key) is not None:
                source[field] = variables[key]
        return {"updateFeedSource": next(s for s in feed_sources() if s is source)}
    if "deleteFeedSource" in query:
        FEED_SOURCES[:] = [s for s in FEED_SOURCES if s["id"] != variables["i"]]
        FEED_ITEMS[:] = [i for i in FEED_ITEMS if i["sourceId"] != variables["i"]]
        return {"deleteFeedSource": True}
    if "feedSources" in query:
        return {"feedSources": feed_sources()}
    if "feedItems" in query:
        words = (variables.get("q") or "").lower().split()
        found = [i for i in FEED_ITEMS if variables.get("s") in (None, i["sourceId"])
                 and all(w in (i["title"] + " " + (i["summary"] or "")).lower() for w in words)]
        return {"feedItems": {"items": found, "page": variables.get("p", 0), "size": 50, "hasMore": False}}
    if "feedArticle" in query:
        item = next(i for i in FEED_ITEMS if i["id"] == variables["i"])
        html = ARTICLE if item["id"] == "101" else f"<p>{item['summary']}</p><p>The rest of the article, as the page has it.</p>"
        return {"feedArticle": {"html": html, "text": "", "fromFeed": False, "problem": None}}
    return None


# The bell, newest first. GET /ring adds one, so the phone's background check has news to find.
BELL = [
    {"id": "4", "workspaceId": "1", "issueNumber": None, "issueTitle": None, "taskId": None, "taskTitle": None, "kind": "MENTIONED",
     "actor": "Ben Okafor", "says": "@alex can you take the changelog for Thursday's release?", "at": "2026-12-12T09:05:00Z", "unread": True,
     "link": "/chat/group/1?message=4"},
    {"id": "3", "workspaceId": "1", "issueNumber": None, "issueTitle": None, "taskId": None, "taskTitle": None, "kind": "NOTE",
     "actor": "Support responder", "says": "The incident write-up is ready for you to read.", "at": "2026-12-12T08:30:00Z", "unread": True,
     "link": "/chat/3"},
    {"id": "2", "workspaceId": "1", "issueNumber": 14, "issueTitle": "Refund export misses partial refunds", "taskId": None,
     "taskTitle": None, "kind": "ASSIGNED", "actor": "Ben Okafor", "says": None, "at": "2026-12-12T08:10:00Z", "unread": False},
    {"id": "1", "workspaceId": "1", "issueNumber": 9, "issueTitle": "Chargeback emails go to the old queue", "taskId": None,
     "taskTitle": None, "kind": "STATUS", "actor": "Maya Lind", "says": "CLOSED", "at": "2026-12-11T16:40:00Z", "unread": False},
]
RINGS = [
    {"issueNumber": 14, "issueTitle": "Refund export misses partial refunds", "taskId": None, "taskTitle": None,
     "kind": "COMMENT", "actor": "Ben Okafor", "says": "The partial ones are in a second table; I have a query for it."},
    {"issueNumber": None, "issueTitle": None, "taskId": "31", "taskTitle": "Reconcile November payouts",
     "kind": "TASK_WAITING", "actor": "Payouts agent", "says": "May I send the reconciliation to finance@northwind.example?"},
]


def ring():
    made = dict(RINGS[len(BELL) % len(RINGS)], id=str(int(BELL[0]["id"]) + 1), workspaceId="1", at=ago(0), unread=True)
    BELL.insert(0, made)
    return made


# Design's documents and sheets, invented, as ProseMirror JSON and workbooks.
def _p(*runs):
    return {"type": "paragraph", "content": [r if isinstance(r, dict) else {"type": "text", "text": r} for r in runs]}


def _h(level, text):
    return {"type": "heading", "attrs": {"level": level}, "content": [{"type": "text", "text": text}]}


def _bold(text):
    return {"type": "text", "marks": [{"type": "bold"}], "text": text}


def _items(kind, *texts):
    return {"type": kind, "content": [{"type": "listItem", "content": [_p(t)]} for t in texts]}


def _todo(*items):
    return {"type": "taskList", "content": [{"type": "taskItem", "attrs": {"checked": done}, "content": [_p(t)]} for t, done in items]}


def _row(cell, *texts):
    return {"type": "tableRow", "content": [{"type": cell, "content": [_p(t)]} for t in texts]}


CATALOGS = [{"id": "1", "name": "Policies", "documentCount": 2}, {"id": "2", "name": "Runbooks", "documentCount": 1}]
DOCUMENTS = [
    {"id": "11", "catalogId": "1", "catalogName": "Policies", "name": "Refund policy", "words": 214, "updatedBy": "Maya Lind",
     "updatedAt": "2026-12-10T09:30:00Z",
     "excerpt": "Customers can ask for a refund within 30 days of the charge. Partial refunds follow the same window.",
     "doc": [
         _h(1, "Refund policy"),
         _p("Customers can ask for a refund within ", _bold("30 days"), " of the charge. Partial refunds follow the same window."),
         _h(2, "Who decides"),
         _items("bulletList", "Under 200 EUR: the agent on the ticket.", "200 to 2,000 EUR: a team lead.", "Over 2,000 EUR: finance."),
         _h(2, "How long it takes"),
         {"type": "table", "content": [_row("tableHeader", "Method", "Days"), _row("tableCell", "Card", "5 to 10"),
                                        _row("tableCell", "Bank transfer", "2 to 3"), _row("tableCell", "Wallet", "1")]},
         _p("A chargeback is handled differently: see ",
            {"type": "documentLink", "attrs": {"document": 12, "name": "Chargeback handling"}}, "."),
     ]},
    {"id": "12", "catalogId": "1", "catalogName": "Policies", "name": "Chargeback handling", "words": 96, "updatedBy": "Ben Okafor",
     "updatedAt": "2026-12-08T14:00:00Z", "excerpt": "A chargeback is opened by the bank, not the customer.",
     "doc": [
         _h(1, "Chargeback handling"),
         _p("A chargeback is opened by the bank, not the customer. Do not refund a charge that has a chargeback open."),
         _items("orderedList", "Find the charge in the payments console.", "Attach the order and the delivery proof.", "Answer within 7 days."),
         _h(2, "Before you answer"),
         _todo(("Check the charge is not already refunded", True), ("Ask finance over 2,000 EUR", False), ("Note the case in the ticket", False)),
     ]},
    {"id": "21", "catalogId": "2", "catalogName": "Runbooks", "name": "Nightly export fails", "words": 58, "updatedBy": "alice",
     "updatedAt": "2026-12-11T07:15:00Z", "excerpt": "When the billing export has not arrived by 06:00.",
     "doc": [
         _h(1, "Nightly export fails"),
         _p("When the billing export has not arrived by 06:00, run:"),
         {"type": "codeBlock", "attrs": {"language": "bash"}, "content": [{"type": "text", "text": "billing-export --since yesterday --resume"}]},
     ]},
]


def document_view(d, content=False):
    out = {k: v for k, v in d.items() if k != "doc"}
    out["workspaceId"] = "1"
    out["revision"] = d.get("revision", 1)
    if content:
        doc = d["doc"]
        # A node from a web newer than the app, which it must not open for writing: only with ORKNUX_NEWER_NODE set.
        if os.environ.get("ORKNUX_NEWER_NODE") and d["id"] == "21":
            doc = doc + [{"type": "kanbanBoard", "attrs": {"query": "status != Closed"}}]
        out["content"] = json.dumps({"type": "doc", "content": doc})
    return out


def _value(typed):
    if typed.startswith("="):
        return {"t": "n", "v": 0, "f": "#N/A" if "SUM" not in typed else "{:,}".format(sum_of(typed))}
    try:
        n = float(typed)
        return {"t": "n", "v": n, "f": "{:,.0f}".format(n) if n == int(n) else str(n)}
    except ValueError:
        return {"t": "s", "v": typed, "f": typed}


def sum_of(typed):
    cells = SHEET["tabs"][0]["cells"]
    total = 0
    for k, v in cells.items():
        if k.startswith("C") and k != "C1" and not v.startswith("="):
            try:
                total += float(v)
            except ValueError:
                pass
    return int(total)


SHEET = {"tabs": [
    {"name": "Refunds", "cells": {"A1": "Month", "B1": "Count", "C1": "Amount", "A2": "September", "B2": "41", "C2": "6120",
                                  "A3": "October", "B3": "37", "C3": "5480", "A4": "November", "B4": "52", "C4": "8015",
                                  "A5": "Total", "C5": "=SUM(C2:C4)"}, "widths": {"A": 130}},
    {"name": "Notes", "cells": {"A1": "Figures from the payments console, refunds only."}},
]}
SHEET_REVISION = [3]


SHEETS = [{"id": "31", "name": "Refunds by month", "book": SHEET, "revision": SHEET_REVISION, "updatedBy": "Maya Lind",
           "updatedAt": "2026-12-11T10:00:00Z"}]


def sheet_view(sheet=None, content=False):
    sheet = sheet or SHEETS[0]
    book = sheet["book"]
    out = {"id": sheet["id"], "workspaceId": "1", "name": sheet["name"], "tabCount": len(book["tabs"]),
           "cellCount": sum(len(t["cells"]) for t in book["tabs"]), "updatedBy": sheet["updatedBy"], "updatedAt": sheet["updatedAt"],
           "revision": sheet["revision"][0]}
    if content:
        out["workbook"] = json.dumps(book)
        out["values"] = json.dumps({"tabs": [{"name": t["name"], "values": {k: _value(v) for k, v in t["cells"].items()}}
                                             for t in book["tabs"]]})
    return out


def _now():
    return time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())


def design_answer(query, variables):
    if "documentCatalogs" in query:
        return {"documentCatalogs": CATALOGS}
    if "searchDocuments" in query:
        words = variables.get("t", "").lower()
        found = [d for d in DOCUMENTS if words in json.dumps(d["doc"]).lower() or words in d["name"].lower()]
        return {"searchDocuments": [{"document": document_view(d), "snippet": d["excerpt"]} for d in found]}
    if "documents(" in query:
        c = variables.get("c")
        return {"documents": [document_view(d) for d in DOCUMENTS if c is None or d["catalogId"] == c]}
    if "document(" in query:
        d = next((d for d in DOCUMENTS if d["id"] == variables.get("id")), None)
        return {"document": document_view(d, content=True) if d else None}
    if "saveDocument" in query:
        d = next((d for d in DOCUMENTS if d["id"] == variables.get("id")), None)
        if d is None:
            return "ERROR:This document is gone."
        if variables.get("r") != d.get("revision", 1):
            return "ERROR[DocumentChanged]:" + d["name"] + " has been saved since you opened it."
        d["doc"] = json.loads(variables["b"]).get("content", [])
        d["revision"] = d.get("revision", 1) + 1
        d["updatedAt"] = _now()
        d["updatedBy"] = "Maya Lind"
        d["words"] = len(" ".join(re.findall(r'"text":\s*"([^"]*)"', variables["b"])).split())
        return {"saveDocument": document_view(d, content=True)}
    if "createDocument" in query:
        catalog = next((c for c in CATALOGS if c["id"] == variables.get("c")), CATALOGS[0])
        body = json.loads(variables["b"])["content"] if variables.get("b") else []
        made = {"id": str(100 + len(DOCUMENTS)), "catalogId": catalog["id"], "catalogName": catalog["name"], "name": variables["n"],
                "words": len(json.dumps(body).split()) if body else 0, "updatedBy": "Maya Lind", "updatedAt": _now(), "excerpt": "", "doc": body}
        DOCUMENTS.insert(0, made)
        catalog["documentCount"] += 1
        return {"createDocument": document_view(made)}
    if "createSheet" in query:
        made = {"id": str(300 + len(SHEETS)), "name": variables["n"], "book": {"tabs": [{"name": "Sheet1", "cells": {}}]},
                "revision": [0], "updatedBy": "Maya Lind", "updatedAt": _now()}
        SHEETS.insert(0, made)
        return {"createSheet": sheet_view(made)}
    if "saveSheet" in query:
        sheet = next((x for x in SHEETS if x["id"] == variables.get("id")), SHEETS[-1])
        if variables.get("r") != sheet["revision"][0]:
            return "ERROR:" + sheet["name"] + " has been saved since you opened it."
        sheet["book"].clear()
        sheet["book"].update(json.loads(variables["b"]))
        sheet["revision"][0] += 1
        return {"saveSheet": sheet_view(sheet, content=True)}
    if "sheets(" in query:
        return {"sheets": [sheet_view(x) for x in SHEETS]}
    if "sheet(" in query:
        sheet = next((x for x in SHEETS if x["id"] == variables.get("id")), None)
        return {"sheet": sheet_view(sheet, content=True) if sheet else None}
    return None


# Workspace -> Issues and AI -> Tasks: an invented tracker, and the agents' work on it.
ISSUE_STATUSES = [
    {"id": "1", "key": "OPEN", "label": "Open", "color": None, "position": 0, "initial": True, "closed": False, "inUse": 5},
    {"id": "2", "key": "IN_PROGRESS", "label": "In progress", "color": None, "position": 1, "initial": False, "closed": False, "inUse": 2},
    {"id": "3", "key": "REVIEW", "label": "Review", "color": None, "position": 2, "initial": False, "closed": False, "inUse": 0},
    {"id": "4", "key": "CLOSED", "label": "Closed", "color": None, "position": 3, "initial": False, "closed": True, "inUse": 1},
]
ISSUE_TYPES = [{"id": "1", "name": "Bug", "issues": 5}, {"id": "2", "name": "Feature", "issues": 1}]
BEN = {"kind": "USER", "id": "2", "name": "Ben Okafor", "hint": "ben"}
PAYOUTS = {"kind": "AGENT", "id": "1", "name": AGENT, "hint": "Flash", "providerType": "GEMINI"}


def _issue(number, title, status, minutes, type_=None, assignee=None, labels=(), description=None, comments=(), related=(), links=()):
    return {
        "id": str(100 + number), "workspaceId": "1", "number": number, "title": title, "status": status,
        "type": next((t for t in ISSUE_TYPES if t["name"] == type_), None), "reporter": "alice", "assignee": assignee,
        "labels": list(labels), "attachments": [], "links": list(links), "related": list(related),
        "observers": [], "comments": list(comments), "lastCommentAt": comments[-1]["createdAt"] if comments else None,
        "description": description, "createdAt": ago(minutes + 600), "lastModifiedAt": ago(minutes), "lastModifiedBy": "alice",
    }


def _comment(id_, author, content, minutes, mine=False):
    return {"id": id_, "author": author, "content": content, "createdAt": ago(minutes), "editedAt": None, "attachments": [],
            "mine": mine, "mayRemove": mine}


ISSUES = [
    _issue(15, "A ticket reference typed in lower case is not recognised", "OPEN", 25, "Bug", None, ["p3"]),
    _issue(14, "Refund export misses partial refunds", "IN_PROGRESS", 50, "Bug", PAYOUTS, ["billing", "p1"],
           "The nightly refund export lists full refunds only. **Partial refunds** since 2 December are missing, so "
           "finance's totals are short by about 4%.\n\nFirst seen in the November close.",
           [_comment("1", "Ben Okafor", "The partial ones are in a second table; this finds them:\n\n```sql\nSELECT id, amount, refunded_at\n"
                                         "  FROM partial_refunds\n WHERE refunded_at >= DATE '2026-12-02'\n ORDER BY refunded_at DESC;\n```", 70),
            _comment("2", "alice", "Thanks @Ben Okafor. The export should read both, newest first; this is what holds up #12.", 55, mine=True)],
           [{"id": "1", "kind": "BLOCKS", "issueId": "112", "number": 12, "title": "November close is two days late", "status": "OPEN"}],
           [{"id": "1", "url": "https://git.northwind.example/billing/pull/214", "title": "Read partial refunds too", "github": None,
             "addedBy": "Ben Okafor", "addedAt": ago(60)}]),
    _issue(13, "Status page incidents are cached for the rest of the day", "OPEN", 90, None, BEN, ["status-page", "p2"]),
    _issue(12, "November close is two days late", "OPEN", 140, "Feature", None, ["finance"]),
    _issue(11, "The handover summary repeats yesterday morning", "IN_PROGRESS", 200, "Bug", BEN, ["handover", "p3"]),
    _issue(10, "Invoice PDFs still show the old VAT number", "OPEN", 320, "Bug", None, ["billing", "p2"]),
    _issue(9, "Chargeback emails go to the old queue", "CLOSED", 600, "Bug", BEN, ["chargebacks"]),
    _issue(8, "Payout report rounds cents twice", "OPEN", 900, "Bug", PAYOUTS, ["billing", "p1"]),
]
TASKS = [
    {"id": "31", "workspaceId": "1", "title": "Reconcile November payouts", "agentId": "1", "agentName": AGENT, "status": "WAITING", "sessionId": "731",
     "issueId": None, "createdBy": "alice", "createdAt": ago(18), "startedAt": ago(18), "finishedAt": None,
     "turnsSpent": 12, "turnsAllowed": 40, "workedSeconds": 340, "secondsAllowed": 7200, "waitingUntil": ago(-1440),
     "prompt": "Reconcile November's payouts against the bank statement and send finance the differences.",
     "outcome": None, "endedBecause": None,
     "requests": [{"id": "1", "kind": "PERMISSION", "capability": "TOOL", "subject": "send_mail",
                   "asks": "May I send the reconciliation to finance@northwind.example?", "askedAt": ago(2),
                   "decision": None, "answer": None, "decidedBy": None}],
     "messages": []},
    {"id": "30", "workspaceId": "1", "title": "Find the partial refunds the export misses", "agentId": "1", "agentName": AGENT,
     "status": "RUNNING", "issueId": "114", "sessionId": "730",
     "spent": {"inputTokens": 182400, "outputTokens": 6100, "cachedInputTokens": 120000, "cost": "0.0412", "partlyUnpriced": False}, "createdBy": "alice", "createdAt": ago(45), "startedAt": ago(45), "finishedAt": None,
     "turnsSpent": 7, "turnsAllowed": 40, "workedSeconds": 610, "secondsAllowed": 7200, "waitingUntil": None,
     "prompt": "#14 Refund export misses partial refunds", "outcome": None, "endedBecause": None, "requests": [],
     "messages": [{"id": "1", "saidBy": "alice", "body": "Only December matters for now.", "sentAt": ago(20), "readAt": ago(19)}],
     # What a 1.8 server says of a task at work: its estimate, and the newest line of its session.
     "progressPercent": 60, "progressNote": "Found the table; changing the export now.", "progressAt": ago(3), "expectedFinishAt": ago(-12),
     "roundsThisTurn": 3, "lastStepAt": ago(2),
     "lastActivity": {"at": ago(2), "kind": "TOOL", "actor": "read_file", "text": '{"path": "export/RefundExport.kt"}'}},
    {"id": "32", "workspaceId": "1", "title": "Draft the December changelog", "agentId": "2", "agentName": "Release notes writer",
     "status": "RUNNING", "issueId": None, "sessionId": None, "createdBy": "maya", "createdAt": ago(6), "startedAt": ago(6), "finishedAt": None,
     "turnsSpent": 1, "turnsAllowed": 40, "workedSeconds": 40, "secondsAllowed": 7200, "waitingUntil": None,
     "prompt": "Draft the December changelog from the merged pull requests.", "outcome": None, "endedBecause": None,
     "requests": [], "messages": [],
     "paused": {"kind": "AGENT_OFF", "reason": "Release notes writer is switched off.", "agentId": "2", "agentName": "Release notes writer",
                "modelId": None, "modelName": None}},
    {"id": "33", "workspaceId": "1", "title": "Summarise this week's support tickets", "agentId": "1", "agentName": AGENT,
     "status": "QUEUED", "issueId": None, "sessionId": None, "createdBy": "alice", "createdAt": ago(1), "startedAt": None, "finishedAt": None,
     "turnsSpent": 0, "turnsAllowed": 40, "workedSeconds": 0, "secondsAllowed": 7200, "waitingUntil": None,
     "prompt": "Summarise this week's support tickets by theme.", "outcome": None, "endedBecause": None, "requests": [], "messages": [],
     "queuedAt": ago(1), "queuedBecause": "Every agent turn this server allows is taken.", "queuePosition": 2},
    {"id": "29", "workspaceId": "1", "title": "Handover note for tonight", "agentId": "2", "agentName": "Release notes writer",
     "status": "DONE", "issueId": None, "sessionId": "729", "createdBy": "alice", "createdAt": ago(240), "startedAt": ago(240), "finishedAt": ago(232),
     "turnsSpent": 9, "turnsAllowed": 40, "workedSeconds": 480, "secondsAllowed": 7200, "waitingUntil": None,
     "prompt": "Write the handover note for tonight.\n\nTwo customers are still waiting on the export outage.",
     "outcome": "## Handover, 20 December\n\n- **Export outage**: two customers waiting; Ben has the fix in review.\n"
                "- Mail relay restarted at 18:40, quiet since.\n- Slack connection reauthorised this afternoon.",
     "endedBecause": "It said it had finished.",
     "requests": [{"id": "2", "kind": "QUESTION", "capability": None, "subject": None, "asks": "Short or long?", "askedAt": ago(236),
                   "decision": "ANSWERED", "answer": "Short", "decidedBy": "alice"}],
     "messages": []},
    {"id": "28", "workspaceId": "1", "title": "The October newsletter as a PDF", "agentId": "2", "agentName": "Release notes writer",
     "status": "FAILED", "issueId": None, "createdBy": "alice", "createdAt": ago(1500), "startedAt": ago(1500), "finishedAt": ago(1440),
     "turnsSpent": 40, "turnsAllowed": 40, "workedSeconds": 3500, "secondsAllowed": 7200, "waitingUntil": None,
     "prompt": "Make the October newsletter into a PDF.", "outcome": None, "endedBecause": "Out of turns after 40.",
     "requests": [], "messages": []},
]


def _line(id_, kind, actor, content, minutes, result=None, millis=None, details=None):
    return {"id": id_, "kind": kind, "actor": actor, "content": content, "result": result, "millis": millis, "at": ago(minutes),
            "agentDetails": details}


# What each task did, oldest first, by its session.
LOGS = {
    "730": [
        _line("1", "AGENT_DETAILS", "system", "{}", 45, details={"agent": AGENT, "model": "Flash"}),
        _line("2", "USER", "alice", "#14 Refund export misses partial refunds", 45),
        _line("3", "THINKING", AGENT, "The export reads `refunds` only. Partial refunds may sit elsewhere - look at the schema first.", 44, millis=4200),
        _line("4", "TOOL", "sql_query", '{"query": "SELECT table_name FROM information_schema.tables WHERE table_name LIKE \'%refund%\'"}', 43,
              result='[{"table_name": "refunds"}, {"table_name": "partial_refunds"}]'),
        _line("5", "AGENT", AGENT, "Partial refunds are kept in their own table, `partial_refunds`. The export should read it too:\n\n"
                                   "```kotlin\nval refunds = full.refunds(since) + partial.refunds(since)\n    .sortedByDescending { it.refundedAt }\n```", 40),
        _line("6", "USER", "alice", "Only December matters for now.", 20),
        _line("7", "TOOL", "read_file", '{"path": "export/RefundExport.kt"}', 2),
    ],
    "729": [
        _line("1", "AGENT_DETAILS", "system", "{}", 240, details={"agent": "Release notes writer", "model": "Flash"}),
        _line("2", "USER", "alice", "Write the handover note for tonight.", 240),
        _line("3", "AGENT", "Release notes writer", "Done - the note is the outcome above.", 232),
    ],
}


# Projects, from 1.8: what the issues and boards belong to; the key is drawn beside the number.
PROJECTS = [
    {"id": "1", "key": "SUP", "name": "Support desk", "description": "What customers run into", "color": "#4F7FC4", "archived": False},
    {"id": "2", "key": "BIL", "name": "Billing", "description": "Invoices, refunds and payouts", "color": "#F59E0B", "archived": False},
]


def _ref(project):
    return {k: project[k] for k in ("id", "key", "name", "color", "archived")}


for _one in ISSUES if SINCE_180 else []:
    _one["project"] = _ref(PROJECTS[1] if {"billing", "finance", "chargebacks"} & set(_one["labels"]) else PROJECTS[0])

# What happened to each issue, by number, besides its opening and its comments.
HISTORY = {
    14: [
        {"kind": "ASSIGNEE", "actor": "Maya Lind", "minutes": 400, "was": None, "became": "Payouts agent"},
        {"kind": "STATUS", "actor": "Payouts agent", "minutes": 65, "was": "OPEN", "became": "IN_PROGRESS"},
        {"kind": "LABEL", "actor": "Ben Okafor", "minutes": 60, "was": None, "became": "p1"},
    ],
}


def _history(issue):
    entries = [{"kind": "OPENED", "actor": issue["reporter"], "at": issue["createdAt"], "was": None, "became": None}]
    for e in HISTORY.get(issue["number"], []):
        entries.append({"kind": e["kind"], "actor": e["actor"], "at": e.get("at") or ago(e["minutes"]), "was": e["was"], "became": e["became"]})
    for c in issue["comments"]:
        entries.append({"kind": "COMMENT", "actor": c["author"], "at": c["createdAt"], "was": None, "became": None, "said": c["content"][:120], "commentId": c["id"]})
    entries.sort(key=lambda e: e["at"])
    return {"earlier": 0, "entries": [dict({"said": None, "edited": False, "commentId": None}, **e, id=str(n + 1)) for n, e in enumerate(entries)]}


def _happened(issue, kind, was, became):
    HISTORY.setdefault(issue["number"], []).append({"kind": kind, "actor": "alice", "at": ago(0), "was": was, "became": became})


BOARDS = [
    {"id": "1", "workspaceId": "1", "name": "Billing", "query": "labels = billing OR type = Bug ORDER BY updated DESC", "createdBy": "alice",
     "projectId": "2", "project": _ref(PROJECTS[1])},
    {"id": "2", "workspaceId": "1", "name": "Everything", "query": "", "createdBy": "alice", "projectId": "1", "project": _ref(PROJECTS[0])},
] if SINCE_180 else [
    {"id": "1", "workspaceId": "1", "name": "Billing", "query": "labels = billing OR type = Bug ORDER BY updated DESC", "createdBy": "alice"},
    {"id": "2", "workspaceId": "1", "name": "Everything", "query": "", "createdBy": "alice"},
]


def _card(issue):
    return {"id": issue["id"], "number": issue["number"], "title": issue["title"], "status": issue["status"],
            "type": (issue["type"] or {}).get("name"), "labels": sorted(issue["labels"]),
            "assignee": (issue["assignee"] or {}).get("name"), "assigneeKind": (issue["assignee"] or {}).get("kind"),
            "updatedAt": issue["lastModifiedAt"]}


def _board_answer(query, variables):
    """The made-up boards: a query is read only as far as billing or bugs; one with == in it does not read."""
    if "checkIssueQuery" in query:
        q = variables.get("q") or ""
        if "==" in q:
            return {"checkIssueQuery": {"valid": False, "message": "Expected a value after =", "position": q.index("==") + 2, "count": None}}
        return {"checkIssueQuery": {"valid": True, "message": None, "position": None, "count": len(_found(q))}}
    if "issueBoards" in query:
        return {"issueBoards": [b for b in BOARDS if b["workspaceId"] == variables.get("w")]}
    if "issueBoard(" in query:
        board = next(b for b in BOARDS if b["id"] == variables["id"])
        found = [i for i in _found(board["query"]) if not board.get("projectId") or i.get("project", {}).get("id") == board["projectId"]]
        columns = [{"status": s["key"], "label": s["label"], "color": s["color"], "closed": s["closed"],
                    "total": sum(1 for i in found if i["status"] == s["key"]),
                    "issues": [_card(i) for i in sorted(found, key=lambda i: i["lastModifiedAt"], reverse=True) if i["status"] == s["key"]]}
                   for s in ISSUE_STATUSES]
        return {"issueBoard": {"board": board, "columns": columns, "total": len(found), "cut": False}}
    if "createIssueBoard" in query:
        made = {"id": str(max(int(b["id"]) for b in BOARDS) + 1), "workspaceId": variables["w"], "name": variables["n"],
                "query": variables["q"], "createdBy": "alice"}
        BOARDS.append(made)
        return {"createIssueBoard": made}
    if "updateIssueBoard" in query:
        board = next(b for b in BOARDS if b["id"] == variables["id"])
        board.update(name=variables["n"], query=variables["q"])
        return {"updateIssueBoard": board}
    if "deleteIssueBoard" in query:
        BOARDS[:] = [b for b in BOARDS if b["id"] != variables["id"]]
        return {"deleteIssueBoard": True}
    return None


def _found(q):
    q = q.lower()
    if not q.strip():
        return list(ISSUES)
    return [i for i in ISSUES if ("billing" in q and "billing" in i["labels"]) or ("bug" in q and (i["type"] or {}).get("name") == "Bug")]


# Channels: invented people and the invented agents above, talking in one conversation.
def _person(id, username, name):
    return {"id": id, "kind": "PERSON", "username": username, "agentId": None, "name": name, "replies": None, "mention": username,
            "providerType": None}


def _agent_member(id, agent, replies):
    a = AGENTS[int(agent) - 1]
    return {"id": id, "kind": "AGENT", "username": None, "agentId": agent, "name": a["name"], "replies": replies, "mention": a["name"],
            "providerType": a.get("providerType")}


PEOPLE = {"alice": "alice", "ben": "Ben Okafor", "maya": "Maya Lind", "noor": "Noor Haddad"}


def _name(who):
    return PEOPLE[who] if who in PEOPLE else AGENTS[int(who) - 1]["name"]


def _said(index, who, content, minutes, reactions=(), parent=None, quote=None, attachments=()):
    person = who in PEOPLE
    return {"index": index, "content": content, "username": who if person else None, "agentId": None if person else who,
            "authorName": _name(who), "at": ago(minutes),
            "reactions": [_reaction(e, r) for e, r in reactions], "parentIndex": parent, "replyCount": 0,
            "quote": quote, "attachments": list(attachments), "groupMention": None, "reached": []}


def _quote(message):
    return {"index": message["index"], "username": message["username"], "agentId": message["agentId"],
            "authorName": message["authorName"], "text": message["content"][:200], "at": message["at"], "deleted": False}


def _counted(messages):
    for m in messages:
        m["replyCount"] = sum(1 for r in messages if r.get("parentIndex") == m["index"])
    return messages


def _reaction(emoji, who):
    person = who in PEOPLE
    return {"emoji": emoji, "kind": "PERSON" if person else "AGENT", "username": who if person else None,
            "agentId": None if person else who, "name": PEOPLE[who] if person else AGENTS[int(who) - 1]["name"], "at": ago(30)}


def _notice(id, index, kind, actor, minutes, people=(), agents=(), detail=None):
    return {"id": str(id), "index": index, "kind": kind, "actorUsername": actor, "actorName": PEOPLE[actor], "people": list(people),
            "agents": list(agents), "detail": detail, "at": ago(minutes), "text": kind.lower()}


GROUPS = {
    "1": {"id": "1", "workspaceId": "1", "title": "release-planning", "createdBy": "maya", "createdAt": ago(600), "lastMessageAt": ago(12),
          "unreadCount": 0, "mayDelete": True, "direct": False,
          "members": [_person("1", "maya", "Maya Lind"), _person("2", "ben", "Ben Okafor"), _person("3", "alice", "alice"),
                      _agent_member("4", "2", "JUDGES"), _agent_member("5", "1", "MENTIONED")]},
    "2": {"id": "2", "workspaceId": "1", "title": "incident-room", "createdBy": "ben", "createdAt": ago(300), "lastMessageAt": ago(4),
          "unreadCount": 2, "mayDelete": False, "direct": False,
          "members": [_person("6", "ben", "Ben Okafor"), _person("7", "alice", "alice"), _agent_member("8", "1", "MENTIONED")]},
    "3": {"id": "3", "workspaceId": "1", "title": "Ben Okafor", "createdBy": "ben", "createdAt": ago(900), "lastMessageAt": ago(40),
          "unreadCount": 1, "mayDelete": False, "direct": True,
          "members": [_person("9", "ben", "Ben Okafor"), _person("10", "alice", "alice")]},
}
for _g in GROUPS.values():
    _g.update({"repliesWakeAgents": True, "groupMentionsAskAgents": False, "trackerLinked": False,
               "groupMentions": [] if _g["direct"] else [
                   {"mention": "ALL", "people": sum(1 for m in _g["members"] if m["kind"] == "PERSON") - 1,
                    "agents": sum(1 for m in _g["members"] if m["kind"] == "AGENT")},
                   {"mention": "ONLINE", "people": 1, "agents": 0}]})

GROUP_MESSAGES = {
    "1": [
        _said(0, "ben", "Morning! Are we still shipping 4.2 on Thursday?", 95),
        _said(1, "maya", "Yes, unless the billing export fix slips. @Release notes writer can you draft the notes from this week's merges?", 90,
              [("👍", "ben")]),
        _said(2, "2", "Here's a first pass:\n\n- **Billing export** no longer fails on long customer names\n- Faster search in the help centre\n"
                      "- Webhooks honour `retry_after`\n\nShall I add the known issues too?", 88, [("🎉", "maya"), ("👍", "ben"), ("👍", "alice")]),
        _said(3, "alice", "Looks good. @ben can you check the webhook line before it goes out?", 30),
        _said(4, "ben", "@alice checked, it's right. Ship it once #14 is in.", 12, [("✅", "maya")]),
        _said(5, "maya", "#14 is in review now, should land this afternoon.", 10, parent=4),
        _said(6, "2", "I'll add it to the notes once it's merged.", 9, parent=4),
    ],
    "2": [
        _said(0, "ben", "EU sign-ins are failing since 07:40. Looking at the identity provider now.", 20,
              attachments=[{"id": "9", "filename": "incident-report.txt", "contentType": "text/plain", "sizeBytes": 26}]),
        _said(1, "ben", "@alice the status page needs an update, can you take it?", 4),
    ],
    "3": [
        _said(0, "alice", "Have you got a minute for the on-call rota?", 60),
        _said(1, "ben", "After lunch? I'm in the incident room until then.", 40),
    ],
}
# Alice's answer quotes the draft it answers.
GROUP_MESSAGES["1"][3]["quote"] = _quote(GROUP_MESSAGES["1"][2])
for _m in GROUP_MESSAGES.values():
    _counted(_m)

GROUP_NOTICES = {
    "1": [_notice(1, 0, "STARTED", "maya", 600), _notice(2, 0, "ADDED", "maya", 600, ["Ben Okafor", "alice"], ["Release notes writer"]),
          _notice(3, 3, "ADDED", "alice", 50, agents=["Support responder"])],
    "2": [_notice(4, 0, "STARTED", "ben", 300)],
    "3": [],
}
GROUP_READS = {
    "1": [{"memberId": "2", "kind": "PERSON", "username": "ben", "agentId": None, "name": "Ben Okafor", "index": 4, "at": ago(12)},
          {"memberId": "1", "kind": "PERSON", "username": "maya", "agentId": None, "name": "Maya Lind", "index": 4, "at": ago(10)},
          {"memberId": "4", "kind": "AGENT", "username": None, "agentId": "2", "name": "Release notes writer", "index": 4, "at": ago(11)},
          {"memberId": "3", "kind": "PERSON", "username": "alice", "agentId": None, "name": "alice", "index": 3, "at": ago(30)}],
    "2": [], "3": [],
}
GROUP_FOLLOWERS = {}
GROUP_LOCK = threading.Lock()


def group_push(gid, event, payload):
    with GROUP_LOCK:
        for q in GROUP_FOLLOWERS.get(gid, []):
            q.put((event, payload))


def _group_answers(gid, said, thread=None):
    """The agents a message wakes: those named with @, and one judging the rest says it has nothing to add."""
    group = GROUPS[gid]
    for member in [m for m in group["members"] if m["kind"] == "AGENT"]:
        named = re.search(r"(^|[^\w@])@" + re.escape(member["mention"]) + r"(?![\w-])", said, re.I)
        ref = {"agentId": member["agentId"], "name": member["name"]}
        if named:
            time.sleep(0.6)
            group_push(gid, "reading", ref)
            time.sleep(1.0)
            group_push(gid, "working", dict(ref, sessionId=None))
            time.sleep(min(STREAM_PIECES / 2, 4))
            messages = GROUP_MESSAGES[gid]
            # From 1.8 an agent answers in a thread under what woke it.
            answer = _said(len(messages), member["agentId"], f"On it. I've read *\"{said[:60]}\"* and I'll come back here with what I find.", 0,
                           parent=thread if SINCE_180 else None)
            messages.append(answer)
            _counted(messages)
            group["lastMessageAt"] = answer["at"]
            group_push(gid, "message", answer)
            group_push(gid, "read", {"memberId": member["id"], "kind": "AGENT", "username": None, "agentId": member["agentId"],
                                     "name": member["name"], "index": answer["index"] - 1, "at": answer["at"]})
            group_push(gid, "idle", {"agentId": member["agentId"]})
        elif member["replies"] == "JUDGES":
            time.sleep(0.4)
            group_push(gid, "reading", ref)
            time.sleep(1.2)
            group_push(gid, "passed", dict(ref, reason=None))


def group_answer(query, variables):
    gid = variables.get("id") or variables.get("groupChatId")
    if "groupChats(" in query:
        return {"groupChats": [g for g in GROUPS.values() if not g["direct"]]}
    if "directChats(" in query:
        return {"directChats": [g for g in GROUPS.values() if g["direct"]]}
    if "groupChatCandidates" in query:
        return {"groupChatCandidates": {"people": [{"username": u, "displayName": n} for u, n in PEOPLE.items()],
                                        "agents": [{"id": a["id"], "name": a["name"], "usable": a["enabled"] and a["modelId"] is not None} for a in AGENTS]}}
    if "groupChatMessages" in query:
        return {"groupChatMessages": GROUP_MESSAGES.get(gid, [])}
    if "groupChatNotices" in query:
        return {"groupChatNotices": GROUP_NOTICES.get(gid, [])}
    if "groupChatReads" in query:
        return {"groupChatReads": GROUP_READS.get(gid, [])}
    if "chatsAnswering" in query:
        return {"chatsAnswering": ["2"]}
    if "searchGroupChatMessages" in query:
        wanted = variables["q"].lower()
        hits = [m for m in GROUP_MESSAGES.get(gid, []) if wanted in m["content"].lower() or wanted in m["authorName"].lower()]
        return {"searchGroupChatMessages": list(reversed(hits))[: variables.get("n") or 50]}
    for setting, field in (("setGroupChatRepliesWakeAgents", "repliesWakeAgents"), ("setGroupChatGroupMentionsAskAgents", "groupMentionsAskAgents")):
        if setting in query:
            GROUPS[gid][field] = variables["on"]
            return {setting: GROUPS[gid]}
    if "linkGroupChatToTracker" in query:
        GROUPS[gid]["trackerLinked"] = variables["l"]
        return {"linkGroupChatToTracker": GROUPS[gid]}
    if "markGroupChatRead" in query:
        GROUPS[gid]["unreadCount"] = 0
        return {"markGroupChatRead": {"id": gid}}
    if "sendGroupChatMessage" in query:
        messages = GROUP_MESSAGES[gid]
        quoted = variables.get("r")
        files = [{"id": str(a), "filename": "picture.png", "contentType": "image/png", "sizeBytes": 1024} for a in variables.get("a") or []]
        said = _said(len(messages), "alice", variables["t"], 0, parent=variables.get("p"),
                     quote=_quote(messages[quoted]) if quoted is not None else None, attachments=files)
        if re.search(r"(^|\W)@(all|online)\b", variables["t"], re.I):
            said["groupMention"] = "ALL" if "@all" in variables["t"].lower() else "ONLINE"
            said["reached"] = [{"kind": "PERSON", "username": u, "agentId": None, "name": PEOPLE[u]}
                               for m in GROUPS[gid]["members"] if m["kind"] == "PERSON" and (u := m["username"]) != "alice"]
        messages.append(said)
        _counted(messages)
        GROUPS[gid]["lastMessageAt"] = said["at"]
        group_push(gid, "message", said)
        threading.Thread(target=_group_answers, args=(gid, variables["t"], said["parentIndex"] if said["parentIndex"] is not None else said["index"]), daemon=True).start()
        return {"sendGroupChatMessage": said}
    if "reactToGroupChatMessage" in query:
        message = GROUP_MESSAGES[gid][variables["i"]]
        mine = _reaction(variables["e"], "alice")
        message["reactions"] = [r for r in message["reactions"] if not (r["emoji"] == mine["emoji"] and r["username"] == "alice")]
        if variables["on"]:
            message["reactions"].append(mine)
        group_push(gid, "reaction", dict(mine, index=variables["i"], on=variables["on"]))
        return {"reactToGroupChatMessage": message["reactions"]}
    if "stopGroupChatAgent" in query:
        return {"stopGroupChatAgent": True}
    if "createGroupChat" in query:
        given = variables["i"]
        new = str(max(int(k) for k in GROUPS) + 1)
        members = [_person(new + "0", "alice", "alice")] + [_person(new + u, u, PEOPLE[u]) for u in given.get("people") or []]
        members += [_agent_member(new + "a" + a["agentId"], a["agentId"], a["replies"]) for a in given.get("agents") or []]
        GROUPS[new] = {"id": new, "workspaceId": given["workspaceId"], "title": given["title"], "createdBy": "alice", "createdAt": ago(0),
                       "lastMessageAt": None, "unreadCount": 0, "mayDelete": True, "direct": False, "members": members}
        GROUP_MESSAGES[new], GROUP_READS[new] = [], []
        GROUP_NOTICES[new] = [_notice(100 + int(new), 0, "STARTED", "alice", 0)]
        return {"createGroupChat": GROUPS[new]}
    if "startDirectChat" in query:
        name = variables["u"]
        found = next((g for g in GROUPS.values() if g["direct"] and any(m["username"] == name for m in g["members"])), None)
        if found is None:
            new = str(max(int(k) for k in GROUPS) + 1)
            found = GROUPS[new] = {"id": new, "workspaceId": variables["w"], "title": PEOPLE.get(name, name), "createdBy": "alice", "createdAt": ago(0),
                                   "lastMessageAt": None, "unreadCount": 0, "mayDelete": False, "direct": True,
                                   "members": [_person(new + "0", "alice", "alice"), _person(new + "1", name, PEOPLE.get(name, name))]}
            GROUP_MESSAGES[new], GROUP_NOTICES[new], GROUP_READS[new] = [], [], []
        return {"startDirectChat": found}
    if "renameGroupChat" in query:
        GROUPS[gid]["title"] = variables["t"]
        notice = _notice(200 + len(GROUP_NOTICES[gid]), len(GROUP_MESSAGES[gid]), "RENAMED", "alice", 0, detail=variables["t"])
        GROUP_NOTICES[gid].append(notice)
        group_push(gid, "notice", notice)
        return {"renameGroupChat": GROUPS[gid]}
    if "addGroupChatPerson" in query:
        u = variables["u"]
        GROUPS[gid]["members"].append(_person(gid + "p" + u, u, PEOPLE.get(u, u)))
        notice = _notice(300 + len(GROUP_NOTICES[gid]), len(GROUP_MESSAGES[gid]), "ADDED", "alice", 0, [PEOPLE.get(u, u)])
        GROUP_NOTICES[gid].append(notice)
        group_push(gid, "notice", notice)
        return {"addGroupChatPerson": GROUPS[gid]}
    if "addGroupChatAgent" in query:
        members = GROUPS[gid]["members"]
        had = next((m for m in members if m["agentId"] == variables["a"]), None)
        if had:
            had["replies"] = variables["r"]
            notice = _notice(400 + len(GROUP_NOTICES[gid]), len(GROUP_MESSAGES[gid]), "REPLIES", "alice", 0, agents=[had["name"]], detail=variables["r"])
        else:
            added = _agent_member(gid + "a" + variables["a"], variables["a"], variables["r"])
            members.append(added)
            notice = _notice(400 + len(GROUP_NOTICES[gid]), len(GROUP_MESSAGES[gid]), "ADDED", "alice", 0, agents=[added["name"]])
        GROUP_NOTICES[gid].append(notice)
        group_push(gid, "notice", notice)
        return {"addGroupChatAgent": GROUPS[gid]}
    if "removeGroupChatMember" in query:
        members = GROUPS[gid]["members"]
        gone = next(m for m in members if m["id"] == variables["m"])
        members.remove(gone)
        notice = _notice(500 + len(GROUP_NOTICES[gid]), len(GROUP_MESSAGES[gid]), "REMOVED", "alice", 0,
                         [gone["name"]] if gone["kind"] == "PERSON" else [], [gone["name"]] if gone["kind"] == "AGENT" else [])
        GROUP_NOTICES[gid].append(notice)
        group_push(gid, "notice", notice)
        return {"removeGroupChatMember": GROUPS[gid]}
    if "leaveGroupChat" in query or "deleteGroupChat" in query:
        GROUPS.pop(gid, None)
        return {"leaveGroupChat" if "leaveGroupChat" in query else "deleteGroupChat": True}
    if "groupChat(" in query:
        return {"groupChat": GROUPS.get(gid)}
    return None


# Chat 6's last question went unanswered; chat 4 met its goal, which can be put away.
FAILURES = {"6": {"reason": "The provider's rate limit was reached. Try again in a minute.", "at": "2026-10-26T18:13:00Z"}}
GOALS = {"4": {"id": "1", "goal": "Get the first-reply time under four hours", "condition": "October's median is under 4h",
               "iteration": 3, "maxIterations": 8, "status": "MET", "lastFeedback": "The median is 3h 40m.", "reviewerModelId": None}}


def _on_model(chat, model_id):
    model = next(m for m in MODELS if m["id"] == model_id)
    chat.update(agentId=None, agentName=None, modelId=model["id"], modelName=model["name"], providerType=model["providerType"])
    return chat


def chat_answer(query, variables):
    """What a chat is answered by, why it failed and its goal: the 1.7.0 parts."""
    if "chatFailure" in query:
        return {"chatFailure": FAILURES.get(variables.get("id"))}
    if "dismissChatGoal" in query:
        return {"dismissChatGoal": GOALS.pop(variables.get("c"), None) is not None}
    if "chatGoal(" in query:
        return {"chatGoal": GOALS.get(variables.get("c"))}
    if "chooseChatModel" in query:
        return {"chooseChatModel": _on_model(next(x for x in SESSIONS if x["id"] == variables["id"]), variables["m"])}
    if "chooseChatAgent" in query:
        chat = next(x for x in SESSIONS if x["id"] == variables["id"])
        agent = next(a for a in AGENTS if a["id"] == variables["a"])
        chat.update(agentId=agent["id"], agentName=agent["name"], modelId=agent["modelId"], modelName=agent["modelName"], providerType=agent.get("providerType"))
        return {"chooseChatAgent": chat}
    if "startChat" in query:
        given = variables["input"]
        made = dict(SESSIONS[0], id=str(max(int(x["id"]) for x in SESSIONS) + 1), workspaceId=given["workspaceId"],
                    title=given.get("title") or "New chat", pinned=False, unreadCount=0, llmSessionId=given.get("llmSessionId"))
        if given.get("modelId") and not given.get("agentId"):
            _on_model(made, given["modelId"])
        SESSIONS.insert(0, made)
        print("startChat:", given, flush=True)
        return {"startChat": made}
    return None


def work_answer(query, variables):
    """Issues and tasks, or None for anything else."""
    w = variables.get("w")
    if "ssueBoard" in query or "checkIssueQuery" in query:
        return _board_answer(query, variables)
    if "issueStatuses" in query:
        return {"issueStatuses": ISSUE_STATUSES}
    if "workspaceIssueTypes" in query:
        return {"workspaceIssueTypes": ISSUE_TYPES}
    if "workspaceIssueLabels" in query:
        return {"workspaceIssueLabels": sorted({label for issue in ISSUES for label in issue["labels"]})}
    if "issueProjects" in query:
        return {"issueProjects": [dict(p, issues=sum(1 for i in ISSUES if i["project"]["id"] == p["id"]),
                                       boards=sum(1 for b in BOARDS if b.get("projectId") == p["id"])) for p in PROJECTS]}
    if "issueHistory" in query:
        issue = next((i for i in ISSUES if i["number"] == variables.get("n") and w == "1"), None)
        return {"issueHistory": _history(issue) if issue else None}
    if "workspaceIssues" in query:
        found = [i for i in ISSUES if (w == "1") and (not variables.get("s") or i["status"] == variables["s"].upper())
                 and (not variables.get("q") or variables["q"].lower() in i["title"].lower())
                 and (not variables.get("pr") or i["project"]["id"] in variables["pr"])]
        page, size = variables.get("p") or 0, variables.get("n") or 20
        return {"workspaceIssues": {"totalElements": len(found), "content": found[page * size:(page + 1) * size]}}
    if "workspaceIssue(" in query:
        return {"workspaceIssue": next((i for i in ISSUES if i["number"] == variables.get("n") and w == "1"), None)}
    if "sessionCostShown" in query:
        return {"workspace": {"sessionCostShown": True}}
    if "spent {" in query:
        task = next((t for t in TASKS if t["id"] == variables.get("id")), None)
        return {"task": None if task is None else {"spent": task.get("spent")}}
    if "llmSessionEvents" in query:
        lines = LOGS.get(variables.get("s"), [])
        newest = list(reversed(lines))[: variables.get("n") or 20]
        return {"llmSessionEvents": {"totalElements": len(lines), "content": newest}}
    if "issueTasks" in query:
        return {"issueTasks": [t for t in TASKS if t["issueId"] == variables.get("id")]}
    if "issueAssignees" in query:
        everyone = [BEN, {"kind": "USER", "id": "3", "name": "Maya Lind", "hint": "maya"}, PAYOUTS,
                    {"kind": "MODEL", "id": "2", "name": "Quill", "hint": "Northwind Anthropic", "providerType": "ANTHROPIC"}]
        search = (variables.get("s") or "").lower()
        return {"issueAssignees": [a for a in everyone if search in a["name"].lower()]}
    issue = next((i for i in ISSUES if i["id"] == variables.get("id")), None)
    if "createIssue" in query:
        made = _issue(max(i["number"] for i in ISSUES) + 1, variables["i"]["title"], (variables["i"].get("status") or "OPEN").upper(), 0)
        if SINCE_180:
            made["project"] = _ref(next((p for p in PROJECTS if p["id"] == variables["i"].get("projectId")), PROJECTS[0]))
        ISSUES.insert(0, made)
        return {"createIssue": made}
    if "updateIssue" in query and issue:
        change = variables["i"]
        if "status" in change and change["status"].upper() != issue["status"]:
            _happened(issue, "STATUS", issue["status"], change["status"].upper())
        for label in set(change.get("labels") or issue["labels"]) - set(issue["labels"]):
            _happened(issue, "LABEL", None, label)
        for label in set(issue["labels"]) - set(change.get("labels", issue["labels"])):
            _happened(issue, "LABEL", label, None)
        if "projectId" in change and change["projectId"] != issue["project"]["id"]:
            moved = next(p for p in PROJECTS if p["id"] == change["projectId"])
            _happened(issue, "PROJECT", issue["project"]["key"], moved["key"])
            issue["project"] = _ref(moved)
        for field in ("title", "description", "labels"):
            if field in change:
                issue[field] = change[field]
        if "status" in change:
            issue["status"] = change["status"].upper()
        if "typeId" in change:
            issue["type"] = next((t for t in ISSUE_TYPES if t["id"] == change["typeId"]), None)
        if "assigneeId" in change:
            issue["assignee"] = None if not change["assigneeId"] else next(
                a for a in [BEN, PAYOUTS, {"kind": "USER", "id": "3", "name": "Maya Lind", "hint": "maya"}] if a["id"] == change["assigneeId"] and a["kind"] == change["assigneeKind"])
        issue["lastModifiedAt"] = ago(0)
        return {"updateIssue": issue}
    if "commentOnIssue" in query and issue:
        issue["comments"].append(_comment(str(len(issue["comments"]) + 10), "alice", variables["c"], 0, mine=True))
        return {"commentOnIssue": issue}
    if "removeIssueComment" in query:
        owner = next(i for i in ISSUES if any(c["id"] == variables["id"] for c in i["comments"]))
        owner["comments"] = [c for c in owner["comments"] if c["id"] != variables["id"]]
        return {"removeIssueComment": owner}
    if ("observeIssue" in query or "unobserveIssue" in query) and issue:
        issue["observers"] = [] if "unobserveIssue" in query else [{"kind": "USER", "id": "1", "name": "alice", "mine": True}]
        return {query.split("{")[1].split("(")[0].strip(): issue}
    if "deleteIssue" in query:
        ISSUES[:] = [i for i in ISSUES if i["id"] != variables["id"]]
        return {"deleteIssue": True}
    if "startIssueTask" in query:
        issue = next(i for i in ISSUES if i["id"] == variables["id"])
        made = dict(TASKS[1], id=str(int(TASKS[0]["id"]) + 1), title=f"#{issue['number']} {issue['title']}", status="QUEUED",
                    issueId=issue["id"], createdAt=ago(0), startedAt=None, turnsSpent=0, messages=[])
        TASKS.insert(0, made)
        return {"startIssueTask": made}
    task = next((t for t in TASKS if t["id"] == variables.get("id")), None)
    if "TaskRequest(" in query:
        # Decided by the request's id, not the task's.
        task = next((t for t in TASKS if any(r["id"] == variables.get("id") for r in t["requests"])), None)
    if "workspaceTasks" in query:
        found = [t for t in TASKS if w == "1" and (not variables.get("s") or t["status"] == variables["s"])
                 and (not variables.get("q") or variables["q"].lower() in t["title"].lower())
                 and (not variables.get("a") or t["agentId"] == variables["a"])]
        found.sort(key=lambda t: -int(t["id"]))
        page, size = variables.get("p") or 0, variables.get("n") or 20
        return {"workspaceTasks": {"totalElements": len(found), "content": found[page * size:(page + 1) * size]}}
    if "startTask" in query:
        given = variables["i"]
        agent = next(a for a in AGENTS if a["id"] == given["agentId"])
        made = dict(TASKS[1], id=str(int(TASKS[0]["id"]) + 1), title=given["prompt"].splitlines()[0][:80], prompt=given["prompt"],
                    agentId=agent["id"], agentName=agent["name"], status="RUNNING", issueId=None, createdAt=ago(0), startedAt=ago(0),
                    turnsSpent=0, workedSeconds=0, messages=[])
        TASKS.insert(0, made)
        return {"startTask": made}
    if task is None:
        if "task(" in query:
            return {"task": None}
        return None
    if "approveTaskRequest" in query or "refuseTaskRequest" in query or "answerTaskRequest" in query:
        request = next(r for r in task["requests"] if r["id"] == variables["id"])
        request.update(decision="GRANTED" if "approve" in query else "REFUSED" if "refuse" in query else "ANSWERED",
                       answer=variables.get("s"), decidedBy="alice")
        task["status"] = "RUNNING"
        return {query.split("{")[1].split("(")[0].strip(): task}
    if "sendTaskMessage" in query:
        task["messages"].append({"id": str(len(task["messages"]) + 1), "saidBy": "alice", "body": variables["s"], "sentAt": ago(0), "readAt": None})
        task.update(status="RUNNING", outcome=None, endedBecause=None)
        return {"sendTaskMessage": task}
    if "stopTask" in query:
        task.update(status="STOPPED", endedBecause="Stopped by alice.", finishedAt=ago(0))
        return {"stopTask": task}
    if "deleteTask" in query:
        TASKS.remove(task)
        return {"deleteTask": True}
    if "task(" in query:
        return {"task": task}
    return None


# Alice's own settings, as /api/session tells them and the Preferences page changes them.
ME = {"username": "alice", "displayName": "alice", "admin": True, "email": "alice@northwind.example", "emailNotifications": True,
      "language": None, "chatCostShown": True, "chatAvatarShown": True, "chatSpeedShown": False, "groupChatsShown": 5,
      "timeZone": "Europe/Warsaw", "tokensAllowed": True, "passwordChangeable": True}
TOKENS = [{"id": "1", "name": "Claude Code on the laptop", "createdAt": ago(40000), "lastUsedAt": ago(30), "readOnly": False, "tools": None, "workspaces": None},
          {"id": "2", "name": "Grafana dashboard", "createdAt": ago(90000), "lastUsedAt": None, "readOnly": True, "tools": None, "workspaces": ["1"]}]
CLIENTS = [{"id": "1", "name": "Chrome on the work laptop", "client": "Chrome", "createdAt": ago(20000), "lastUsedAt": ago(5)}]
SLACK_LINKS = []


def _connection(id_, name, type_, url, status, message=None, **more):
    c = {"id": id_, "workspaceId": "1", "name": name, "description": None, "type": type_, "pluginType": None, "preset": None, "url": url,
         "urlOverride": None, "effectiveUrl": url, "grantNewAgents": False, "agentHttpPaths": False, "authType": "NONE", "inherited": False,
         "secretSet": False, "secretVariableName": None, "secretVariableMissing": False, "appTokenSet": False, "appTokenVariableName": None,
         "userTokenSet": False, "userTokenVariableName": None, "smtpPort": None, "smtpUsername": None, "smtpFrom": None, "smtpSecurity": "NONE",
         "mailFolder": None, "clientId": None, "tenantId": None, "installationId": None, "status": status, "lastCheckMessage": message,
         "lastCheckedAt": ago(30) if status in ("CONNECTED", "FAILED") else None}
    c.update(more)
    return c


CONNECTIONS = [
    _connection("1", "Billing API", "HTTP", "https://billing.northwind.example/api", "CONNECTED", "Answered 200 OK.",
                description="Invoices, refunds and payouts", authType="BEARER_TOKEN", secretSet=True, agentHttpPaths=True),
    _connection("2", "Support Slack", "SLACK", "https://slack.com/api", "CONNECTED", "Connected as northwind-bot.",
                inherited=True, secretSet=True, appTokenSet=True, grantNewAgents=True),
    _connection("3", "Support mailbox", "IMAP", "imap.northwind.example", "FAILED", "The server refused the password.",
                smtpPort=993, smtpSecurity="TLS", smtpUsername="support@northwind.example", secretSet=True, mailFolder="INBOX"),
    _connection("4", "Outgoing mail", "SMTP", "smtp.northwind.example", "NOT_CHECKED", smtpPort=587, smtpSecurity="STARTTLS",
                smtpFrom="orknux@northwind.example"),
]
MCP_SERVERS = [
    {"id": "1", "workspaceId": "1", "name": "confluence", "address": "https://mcp.northwind.example/confluence", "description": "The team's Confluence, read only",
     "authType": "BEARER_TOKEN", "secretSet": True, "secretVariableName": None, "secretVariableMissing": False, "reachable": True,
     "lastCheckedAt": ago(10), "checkDetail": "Answered, with 12 tools.", "toolCount": 12},
    {"id": "2", "workspaceId": "1", "name": "grafana", "address": "https://grafana.northwind.example/mcp", "description": None,
     "authType": "API_KEY", "secretSet": False, "secretVariableName": "GRAFANA_KEY", "secretVariableMissing": True, "reachable": False,
     "lastCheckedAt": ago(10), "checkDetail": "It refused the key: 401 Unauthorized.", "toolCount": None},
]
BOXES = [
    {"id": "local", "name": "local", "kind": "LOCAL", "label": "local", "address": None, "hasToken": False, "health": {"status": "UP", "detail": None},
     "activeSessions": 1, "capacity": {"active": 1, "busy": 1, "idle": 0, "max": 4, "free": 3}, "createdAt": None},
    {"id": "7", "name": "build sandbox", "kind": "REMOTE", "label": "build", "address": "http://sandbox.internal:8090", "hasToken": True,
     "health": {"status": "UP", "detail": None}, "activeSessions": 3, "capacity": {"active": 3, "busy": 2, "idle": 1, "max": 8, "free": 5}, "createdAt": ago(9000)},
    {"id": "8", "name": "gpu box", "kind": "REMOTE", "label": "gpu", "address": "http://gpu.internal:8090", "hasToken": False,
     "health": {"status": "DOWN", "detail": "Connection refused"}, "activeSessions": None, "capacity": None, "createdAt": ago(3000)},
]


def _named_input(given):
    return {k: v for k, v in given.items() if k != "workspaceId"}


def integration_answer(query, variables):
    i = variables.get("i") or {}
    if "workspaceConnections(" in query:
        return {"workspaceConnections": sorted(CONNECTIONS, key=lambda c: c["name"].lower())}
    if "workspaceConnection(" in query:
        return {"workspaceConnection": next((c for c in CONNECTIONS if c["id"] == variables["id"]), None)}
    if "createWorkspaceConnection" in query:
        new = _connection(str(max(int(c["id"]) for c in CONNECTIONS) + 1), i["name"], i["type"], i.get("url") or "", "NOT_CHECKED")
        for key, value in _named_input(i).items():
            if key in ("secret", "appToken", "userToken"):
                new[key + "Set" if key != "secret" else "secretSet"] = True
            elif key in new:
                new[key] = value
        new["effectiveUrl"] = new["url"]
        CONNECTIONS.append(new)
        return {"createWorkspaceConnection": new}
    if "updateWorkspaceConnection" in query:
        c = next(c for c in CONNECTIONS if c["id"] == variables["id"])
        print("update connection:", json.dumps(i), flush=True)
        for key, value in i.items():
            if key in ("secret", "appToken", "userToken"):
                c[key + "Set" if key != "secret" else "secretSet"] = value != ""
            elif key in c:
                c[key] = value if value != "" or key not in ("urlOverride", "description") else None
        c["effectiveUrl"] = c["urlOverride"] or c["url"]
        return {"updateWorkspaceConnection": c}
    if "testNewWorkspaceConnection" in query:
        ok = "fail" not in (i.get("url") or "")
        return {"testNewWorkspaceConnection": {"status": "CONNECTED" if ok else "FAILED", "message": "Answered 200 OK." if ok else "Could not reach it."}}
    if "testEditedWorkspaceConnection" in query:
        return {"testEditedWorkspaceConnection": {"status": "CONNECTED", "message": "Answered 200 OK."}}
    if "testWorkspaceConnection" in query:
        c = next(c for c in CONNECTIONS if c["id"] == variables["id"])
        c.update({"status": "CONNECTED", "lastCheckMessage": "Answered 200 OK.", "lastCheckedAt": ago(0)})
        return {"testWorkspaceConnection": c}
    if "duplicateWorkspaceConnection" in query:
        c = dict(next(c for c in CONNECTIONS if c["id"] == variables["id"]))
        c.update({"id": str(max(int(x["id"]) for x in CONNECTIONS) + 1), "name": c["name"] + " (copy)", "status": "NOT_CHECKED", "inherited": False})
        CONNECTIONS.append(c)
        return {"duplicateWorkspaceConnection": c}
    if "disconnectWorkspaceConnection" in query:
        CONNECTIONS[:] = [c for c in CONNECTIONS if c["id"] != variables["id"]]
        return {"disconnectWorkspaceConnection": True}
    if "mcpServers(" in query:
        return {"mcpServers": [dict(m, count=m["toolCount"] or 0) for m in sorted(MCP_SERVERS, key=lambda m: m["name"])]}
    if "mcpServer(" in query:
        return {"mcpServer": next((m for m in MCP_SERVERS if m["id"] == variables["id"]), None)}
    if "createMcpServer" in query:
        new = {"id": str(max(int(m["id"]) for m in MCP_SERVERS) + 1), "workspaceId": "1", "name": i["name"], "address": i["address"],
               "description": i.get("description"), "authType": i.get("authType") or "NONE", "secretSet": bool(i.get("secret")),
               "secretVariableName": None, "secretVariableMissing": False, "reachable": None, "lastCheckedAt": None, "checkDetail": None, "toolCount": None}
        MCP_SERVERS.append(new)
        return {"createMcpServer": new}
    if "updateMcpServer" in query:
        m = next(m for m in MCP_SERVERS if m["id"] == variables["id"])
        print("update mcp:", json.dumps(i), flush=True)
        for key in ("name", "address", "description", "authType"):
            if key in i:
                m[key] = i[key] or None if key == "description" else i[key]
        if i.get("secret"):
            m.update({"secretSet": True, "secretVariableName": None, "secretVariableMissing": False})
        return {"updateMcpServer": m}
    for field in ("checkMcpServerDraft", "checkMcpServerChanges", "checkMcpServer("):
        if field in query:
            return {field.rstrip("("): {"reachable": True, "detail": "Answered the handshake.", "tools": 7}}
    if "duplicateMcpServer" in query:
        m = dict(next(m for m in MCP_SERVERS if m["id"] == variables["id"]))
        m.update({"id": str(max(int(x["id"]) for x in MCP_SERVERS) + 1), "name": m["name"] + " (copy)"})
        MCP_SERVERS.append(m)
        return {"duplicateMcpServer": m}
    if "removeMcpServer" in query:
        MCP_SERVERS[:] = [m for m in MCP_SERVERS if m["id"] != variables["id"]]
        return {"removeMcpServer": ["Support responder"]}
    if "{ boxLabels }" in query:
        return {"boxLabels": sorted({b["label"] for b in BOXES})}
    if "boxes {" in query:
        return {"boxes": BOXES}
    if "box(id" in query:
        return {"box": next((b for b in BOXES if b["id"] == variables["id"]), None)}
    if "workspaceBoxes" in query:
        return {"workspaceBoxes": [{"id": b["id"], "name": b["name"], "kind": b["kind"], "label": b["label"], "recipesOverridden": False,
                                    "shownRecipes": 2, "ownRecipes": 0, "agents": 1} for b in BOXES]}
    if "createBox" in query or "updateBox" in query:
        field = "createBox" if "createBox" in query else "updateBox"
        b = {"id": str(max(int(x["id"]) for x in BOXES if x["id"].isdigit()) + 1), "kind": "REMOTE", "health": None, "activeSessions": None,
             "capacity": None, "createdAt": ago(0), "hasToken": False} if field == "createBox" else next(x for x in BOXES if x["id"] == variables["id"])
        b.update({"name": i["name"], "label": i["label"], "address": i["address"]})
        if i.get("token") is not None:
            b["hasToken"] = i["token"] != ""
        if field == "createBox":
            BOXES.append(b)
        return {field: b}
    if "duplicateBox" in query:
        b = dict(next(x for x in BOXES if x["id"] == variables["id"]))
        b.update({"id": str(max(int(x["id"]) for x in BOXES if x["id"].isdigit()) + 1), "name": b["name"] + " (copy)"})
        BOXES.append(b)
        return {"duplicateBox": b}
    if "deleteBox" in query:
        BOXES[:] = [b for b in BOXES if b["id"] != variables["id"]]
        return {"deleteBox": True}
    if "testBoxConnection" in query:
        ok = "gpu" not in variables["a"]
        return {"testBoxConnection": {"ok": ok, "message": "Connected to orkbox 0.9.2" if ok else "Could not reach the box: connection refused",
                                      "version": "0.9.2" if ok else None}}
    return None


def prefs_answer(query, variables):
    setters = {"setUserEmail": ("email", lambda v: v.get("e") or None), "setUserEmailNotifications": ("emailNotifications", lambda v: v["on"]),
               "setChatCostShown": ("chatCostShown", lambda v: v["on"]), "setChatAvatarShown": ("chatAvatarShown", lambda v: v["on"]),
               "setChatSpeedShown": ("chatSpeedShown", lambda v: v["on"]), "setMyLanguage": ("language", lambda v: v.get("l")),
               "setMyTimeZone": ("timeZone", lambda v: v.get("z"))}
    for field, (key, value) in setters.items():
        if field + "(" in query:
            ME[key] = value(variables)
            return {field: dict(ME, emailChosen=ME["email"] is not None)}
    if "setGroupChatsShown" in query:
        if not 1 <= variables["n"] <= 50:
            return "ERROR:GroupChatsShownInvalid"
        ME["groupChatsShown"] = variables["n"]
        return {"setGroupChatsShown": {"groupChatsShown": ME["groupChatsShown"]}}
    if "changeMyPassword" in query:
        if variables["c"] != "correct horse":
            return "ERROR:The current password is not right."
        return {"changeMyPassword": True}
    if "myTokens" in query:
        return {"myTokens": TOKENS}
    if "deleteUserToken" in query:
        TOKENS[:] = [t for t in TOKENS if t["id"] != variables["id"]]
        return {"deleteUserToken": True}
    if "myClients" in query:
        return {"myClients": CLIENTS}
    if "disconnectClient" in query:
        CLIENTS[:] = [c for c in CLIENTS if c["id"] != variables["id"]]
        return {"disconnectClient": True}
    if "mySlackLinks" in query:
        return {"mySlackLinks": SLACK_LINKS}
    if "startSlackLink" in query:
        # As if pasted to the bot a few seconds later.
        threading.Timer(6, lambda: SLACK_LINKS.append({"id": "1", "slackTeamId": "T01", "slackUserId": "U0ALICE", "slackName": "alice",
                                                       "linkedAt": ago(0)})).start()
        return {"startSlackLink": {"code": "K7P-4QX", "expiresAt": ago(-10), "message": "link K7P-4QX"}}
    if "unlinkSlack" in query:
        SLACK_LINKS[:] = [l for l in SLACK_LINKS if l["id"] != variables["id"]]
        return {"unlinkSlack": True}
    return None


def answer(query, variables):
    if not SINCE_180:
        for field in NEW_IN_180:
            if field in query:
                return f"ERROR:Validation error (FieldUndefined@[{field}]) : Field '{field}' in type 'Query' is undefined"
    if not SINCE_170:
        for field in NEW_IN_170:
            if field in query:
                name = field.split(" ")[0]
                return f"ERROR:Validation error (FieldUndefined@[{name}]) : Field '{name}' in type 'Query' is undefined"
        if "modelId" in json.dumps(variables.get("input") or {}):
            return "ERROR:Validation error (WrongType@[startChat]) : argument 'input' contains a field not in 'StartChatInput': 'modelId'"
    integrated = integration_answer(query, variables)
    if integrated is not None:
        return integrated
    preferred = prefs_answer(query, variables)
    if preferred is not None:
        return preferred
    grouped = group_answer(query, variables)
    if grouped is not None:
        return grouped
    chatted = chat_answer(query, variables)
    if chatted is not None:
        return chatted
    worked = work_answer(query, variables)
    if worked is not None:
        return worked
    designed = design_answer(query, variables)
    if designed is not None:
        return designed
    if "modulesSwitchedOff" in query:
        # What Admin Settings → Modules switched off: none, unless ORKNUX_OFF names some (explore.feeds,design).
        return {"modulesSwitchedOff": [one for one in os.environ.get("ORKNUX_OFF", "").split(",") if one]}
    if "readMyNotifications" in query:
        waiting = [b for b in BELL if b["unread"]]
        for b in waiting:
            b["unread"] = False
        return {"readMyNotifications": len(waiting)}
    if "readMyNotification(" in query:
        found = next((b for b in BELL if b["id"] == variables["id"]), None)
        if found:
            found["unread"] = False
        return {"readMyNotification": found is not None}
    if "myNotifications" in query:
        return {"myNotifications": BELL[: variables.get("n") or 50]}
    fed = feed_answer(query, variables)
    if fed is not None:
        return fed
    if "agent(id" in query:
        return {"agent": AGENT_SETTINGS if variables.get("id") == "1" else {**AGENT_SETTINGS, **AGENTS[int(variables["id"]) - 1], "tools": [], "requiredTools": []}}
    if "sharedModels" in query:
        return {"sharedModels": []}
    if "models(" in query:
        return {"models": MODELS}
    if "memoryBudget" in query:
        return {"memoryBudget": {"share": variables.get("s"), "inherited": False, "contextWindow": 131072, "derived": True,
                                 "totalTokens": 26214, "conversationTokens": 18350, "toolResultTokens": 7864, "turns": 12, "refusal": None}}
    if "builtInTools" in query:
        return {"builtInTools": BUILT_IN_TOOLS}
    if "workspaceTools" in query:
        return {"workspaceTools": {"content": WORKSPACE_TOOLS}}
    if "pluginTools" in query:
        return {"pluginTools": PLUGIN_TOOLS}
    if "workspaceSkills" in query:
        return {
            "workspaceSkills": {"content": [
                {"id": "1", "key": "tone", "name": "Tone of voice", "description": "How Northwind writes to customers.", "enabled": True, "catalogId": "1"},
                {"id": "2", "key": "refunds", "name": "Refunds", "description": "When a refund is ours to give.", "enabled": True, "catalogId": "1"},
            ]},
            "skillCatalogs": [{"id": "1", "name": "Support playbooks", "skillCount": 2}],
            "pluginSkillCatalogs": [{"name": "orknux_skills", "plugin": "Orknux", "skills": [{"key": "agents", "name": "Agents", "description": None}]}],
        }
    if "memoryCatalogs" in query:
        return {"memoryCatalogs": [{"id": "1", "name": "Customers", "count": 48}, {"id": "2", "name": "Product", "count": 17}]}
    if "variableCatalogs" in query:
        return {"variableCatalogs": [{"id": "1", "name": "Billing", "count": 6}]}
    if "workspaceSharesReceived" in query:
        return {"workspaceSharesReceived": []}
    if "chatCommands" in query:
        return {"chatCommands": [{"name": "runs", "summary": "The most recent runs in this workspace", "argument": None, "warning": None}]}
    if "workspaces(" in query:
        return {"workspaces": {"content": [WORKSPACE] + MORE_WORKSPACES}}
    if "workspaceAgents" in query:
        return {"workspaceAgents": {"content": AGENTS}}
    if "workspace(" in query:
        return {"workspace": WORKSPACE}
    if "chatSessions" in query:
        return {"chatSessions": SESSIONS}
    if "reasoningEfforts" in query:
        return {"chatSession": {"reasoningEffort": None, "reasoningEfforts": ["low", "medium", "high"]}}
    if "chatSession(" in query:
        return {"chatSession": next(s for s in SESSIONS if s["id"] == variables["id"])}
    if "chatMessages" in query:
        return {"chatMessages": MESSAGES.get(variables["id"], [])}
    if "chatReplySuggestions" in query:
        return {"chatReplySuggestions": ["Make it shorter", "What should I do first?"] if variables["id"] == "1" else []}
    if "sessionRequests" in query:
        return {"sessionRequests": [PLAN] if variables["s"] == "20" else []}
    if "postChatMessageDuringTurn" in query:
        print("during turn:", variables, flush=True)
        return {"postChatMessageDuringTurn": True}
    if "markChatRead" in query:
        for chat in SESSIONS:
            if chat["id"] == str(variables["id"]):
                chat["unreadCount"] = 0
        return {"markChatRead": {"id": variables["id"]}}
    raise ValueError(f"The demonstration has no answer to: {query[:80]}")


class Handler(BaseHTTPRequestHandler):
    def reply(self, body, kind="application/json", status=200):
        data = body.encode()
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path == "/api/auth/method":
            # SIGN_IN=INTERNAL asks for a username and password, and takes any.
            self.reply(json.dumps({"method": os.environ.get("SIGN_IN", "NONE"), "displayName": "no sign-in at all"}))
        elif self.path == "/api/session":
            self.reply(json.dumps(ME))
        elif self.path == "/ring":
            self.reply(json.dumps(ring()))
        elif self.path == "/api/attachments/9":
            self.reply("A made-up incident report.", "text/plain")
        elif self.path == "/api/attachments/10":
            # What an upload is: the app's own icon, as a picture somebody sent.
            icon = os.path.join(os.path.dirname(__file__), "..", "fastlane", "metadata", "android", "en-US", "images", "icon.png")
            self.send_response(200)
            self.send_header("Content-Type", "image/png")
            self.end_headers()
            with open(icon, "rb") as f:
                self.wfile.write(f.read())
        elif self.path.startswith("/api/group-chats/") and self.path.endswith("/follow"):
            self.follow_group(self.path.split("/")[3])
        elif "/follow" in self.path:
            if TURNS_ELSEWHERE:
                TURNS_ELSEWHERE.pop()
                self.reply_turn_from_elsewhere()
            else:
                self.reply('event: idle\ndata: {}\n\n', "text/event-stream")
        else:
            self.reply("{}", status=404)

    def follow_group(self, gid):
        """A channel live: the state, then what happens, for half a minute; the app follows again after."""
        if gid not in GROUPS:
            self.reply(json.dumps({"message": "No such group chat"}), status=404)
            return
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.end_headers()
        q = queue.Queue()
        with GROUP_LOCK:
            GROUP_FOLLOWERS.setdefault(gid, []).append(q)
        try:
            self.wfile.write(b'event: state\ndata: {"working": [], "reading": [], "queued": []}\n\n')
            self.wfile.flush()
            until = time.time() + 30
            while time.time() < until:
                try:
                    event, payload = q.get(timeout=0.5)
                except queue.Empty:
                    continue
                self.wfile.write(f"event: {event}\ndata: {json.dumps(payload)}\n\n".encode())
                self.wfile.flush()
        except OSError:
            pass
        finally:
            with GROUP_LOCK:
                GROUP_FOLLOWERS[gid].remove(q)

    def reply_turn_from_elsewhere(self):
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.end_headers()
        MESSAGES["1"].append({"role": "user", "content": "Sent from the web, still being answered"})
        kept = len(MESSAGES["1"])
        self.wfile.write(f'event: following\ndata: {{"kept": {kept}}}\n\n'.encode())
        for i in range(STREAM_PIECES):
            time.sleep(1)
            frame = {"text": f"Web answer piece {i}. "}
            self.wfile.write(f"event: chunk\ndata: {json.dumps(frame)}\n\n".encode())
            self.wfile.flush()
        self.wfile.write(b'event: done\ndata: {"millis": 1000}\n\n')

    def elsewhere(self):
        """What another client doing something looks like, for trying that the app notices."""
        if self.path == "/demo/said":
            MESSAGES["1"].append({"role": "user", "content": "Said on the web"})
            MESSAGES["1"].append({"role": "assistant", "content": "Answered on the web", "at": "2026-10-27T10:00:00Z"})
            SESSIONS[0]["lastMessageAt"] = "2026-10-27T10:00:00Z"
        elif self.path == "/demo/turn":
            TURNS_ELSEWHERE.append(1)
        elif self.path == "/demo/renamed":
            SESSIONS[3]["title"] = "Renamed on the web"
        self.reply("{}")

    def do_DELETE(self):
        print("discard:", self.path, flush=True)
        self.reply("{}")

    def do_POST(self):
        if self.path == "/api/session":
            self.rfile.read(int(self.headers.get("Content-Length", 0)))
            self.reply(json.dumps({"username": "alice", "displayName": "alice"}))
            return
        if self.path.startswith("/demo/"):
            self.elsewhere()
            return
        if self.path.endswith("/stream"):
            sent = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))))
            print("stream:", sent, flush=True)
            self.stream()
            return
        if self.path.endswith("/attachments"):
            size = int(self.headers.get("Content-Length", 0))
            print("upload:", self.headers.get("Content-Type", "")[:30], size, "bytes", flush=True)
            self.rfile.read(size)
            # As the real server spells it: the id is a number here, unlike in GraphQL.
            self.reply(json.dumps({"attachments": [{"id": 10 if "/group-chats/" in self.path else 9, "filename": "picture.png", "contentType": "image/png", "sizeBytes": size, "uploadedBy": "alice"}]}))
            return
        body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or "{}")
        try:
            said = answer(body["query"], body.get("variables", {}))
            # A refusal, as the server says one.
            if isinstance(said, str) and said.startswith("ERROR:"):
                self.reply(json.dumps({"errors": [{"message": said[len("ERROR:"):]}]}))
            elif isinstance(said, str) and said.startswith("ERROR["):
                # A refusal the server names, as a GraphQL error's extensions.code.
                code, message = said[len("ERROR["):].split("]:", 1)
                self.reply(json.dumps({"errors": [{"message": message, "extensions": {"code": code}}]}))
            else:
                self.reply(json.dumps({"data": said}))
        except ValueError as refused:
            print(refused, file=sys.stderr)
            self.reply(json.dumps({"errors": [{"message": str(refused)}]}))

    def stream(self):
        """A slow answer, for trying what the transcript does while one arrives."""
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.end_headers()
        time.sleep(STREAM_FIRST_AFTER)
        for i in range(STREAM_PIECES):
            time.sleep(1)
            frame = {"text": f"Piece {i} of the answer. "}
            self.wfile.write(f"event: chunk\ndata: {json.dumps(frame)}\n\n".encode())
            self.wfile.flush()
        self.wfile.write(b'event: done\ndata: {"millis": 1000}\n\n')

    def log_message(self, *_):
        pass


ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1]) if len(sys.argv) > 1 else 18999), Handler).serve_forever()
