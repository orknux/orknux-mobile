"""A made-up Orknux server for scripts/screenshots.sh to photograph.

The pictures go in a public repository, so they must never show anybody's real
chats: this answers only what the app's screens ask, with invented data.

    python scripts/screenshot_server.py [port]
"""
import json
import os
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
AGENTS = [
    {"id": "1", "name": AGENT, "enabled": True, "modelId": "1", "modelName": "Flash",
     "description": "Answers customers and keeps the billing runs in view."},
    {"id": "2", "name": "Release notes writer", "enabled": True, "modelId": "1", "modelName": "Flash",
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
        "llmSessionId": llm, "mode": mode,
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
]
for one in FEED_ITEMS:
    source = next(s for s in FEED_SOURCES if s["id"] == one["sourceId"])
    one.update({"sourceName": source["name"], "link": (source.get("siteUrl") or "https://news.example") + "/" + one["id"],
                "imageUrl": None, "publishedAt": ago(one.pop("at")), "read": one.get("read", False),
                "bookmarked": one.get("bookmarked", False), "discussionUrl": None, "points": None, "commentCount": None})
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
stream_to = "exports/billing/{date}.csv"</code></pre>"""


def feed_sources():
    for source in FEED_SOURCES:
        mine = [i for i in FEED_ITEMS if i["sourceId"] == source["id"]]
        source.update({"itemCount": len(mine), "unreadCount": sum(1 for i in mine if not i["read"])})
        source.setdefault("query", None)
        source.setdefault("news", False)
        source.setdefault("workflowId", None)
        source.setdefault("workflowName", None)
        source.setdefault("siteUrl", None)
    return FEED_SOURCES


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
    if "addFeedSource" in query:
        given = variables["input"]
        source = {"id": str(len(FEED_SOURCES) + 10), "workspaceId": "1", "kind": "RSS", "name": given.get("name") or "Field notes",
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


def answer(query, variables):
    fed = feed_answer(query, variables)
    if fed is not None:
        return fed
    if "agent(id" in query:
        return {"agent": AGENT_SETTINGS if variables.get("id") == "1" else {**AGENT_SETTINGS, **AGENTS[int(variables["id"]) - 1], "tools": [], "requiredTools": []}}
    if "sharedModels" in query:
        return {"sharedModels": []}
    if "models(" in query:
        return {"models": [{"id": "1", "name": "Flash", "kind": "CHAT", "providerName": "Northwind models", "contextWindow": 131072}]}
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
    if "workspaceConnections" in query:
        return {"workspaceConnections": [{"id": "1", "name": "Billing API", "type": "HTTP"}]}
    if "boxLabels" in query:
        return {"boxLabels": ["build"]}
    if "mcpServers" in query:
        return {"mcpServers": []}
    if "chatCommands" in query:
        return {"chatCommands": [{"name": "runs", "summary": "The most recent runs in this workspace", "argument": None, "warning": None}]}
    if "chatGoal" in query:
        return {"chatGoal": None}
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
            self.reply(json.dumps({"username": "alice", "displayName": "alice"}))
        elif self.path == "/api/attachments/9":
            self.reply("A made-up incident report.", "text/plain")
        elif "/follow" in self.path:
            if TURNS_ELSEWHERE:
                TURNS_ELSEWHERE.pop()
                self.reply_turn_from_elsewhere()
            else:
                self.reply('event: idle\ndata: {}\n\n', "text/event-stream")
        else:
            self.reply("{}", status=404)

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
            self.reply(json.dumps({"attachments": [{"id": 9, "filename": "picture.png", "contentType": "image/png", "sizeBytes": size, "uploadedBy": "alice"}]}))
            return
        body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or "{}")
        try:
            self.reply(json.dumps({"data": answer(body["query"], body.get("variables", {}))}))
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
