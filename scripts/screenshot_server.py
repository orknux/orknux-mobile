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


def answer(query, variables):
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
        return {"workspaces": {"content": [WORKSPACE]}}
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
            self.reply(json.dumps({"method": "NONE", "displayName": "no sign-in at all"}))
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
