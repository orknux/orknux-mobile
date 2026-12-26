# Changelog

What changed in each release, one line per change.

Written for the person deciding whether to upgrade: the change and the one thing
worth knowing about it. Not a list of commits, which git already keeps.

## 0.1.6

### ✨ Added
- Channels on an Orknux 1.8 server: threads, quoting a message, files and pictures, search, @all and @online, and the channel's own settings.
- Dictate a message in a channel or a thread, with the same microphone as a chat.
- A Notifications tab beside Chats and Channels lists notes and mentions, shows all or only the unread ones, and marks them read.
- A chat that is being answered says "Answering…" in the list.
- Issues sit in projects: each one is named by its project's key, as in "BIL #3", and you can filter by project or move an issue to another one. Boards show their project.
- Status changes, labels, reassignments and project moves appear among an issue's comments, in the same words as the web.
- Tasks on 1.8: pause and resume, how far along each one is, its place in the queue, and a filter by agent.
- Preferences: your account, the server you are signed in to, your settings, access tokens, connected clients and Slack.
- Integrations: add, test, edit and remove the workspace's connections, MCP servers and boxes.
- Tap a picture in a message to see it full screen, zoomed with two fingers. Open passes it to another app.
- An "N new messages" line marks where you stopped reading in a chat or channel.

### 🔧 Changed
- Links to Orknux pages in messages open in the app, not the browser.
- A message that mentions you is highlighted.
- A picture attached in a channel shows as a small preview before you send it.
- Dictated words are joined into running text, rather than one line for each pause.

### 🐛 Fixed
- An agent's note showed as "Note · #null" and opened a broken web page. It now reads "A note for you" and opens its chat.
- A channel with unread messages flickered for some seconds after it was opened.

## 0.1.5

### ✨ Added
- Channels, beside your chats: conversations with several people and agents, and direct ones with one person. They update live, showing who is reading or answering (with Stop), reactions, who has seen what, and @ to name somebody. Members, renaming, leaving and deleting are in one sheet.
- Issues: a workspace's issues to search and filter by status, each with its description, comments, tasks, linked issues and links. Change the status, type, assignee and labels, and comment with @ to mention someone and #12 to link an issue.
- Issue boards: a column per status, swiped between, cards moved with a long press, new issues added straight into a column, and boards made from a query that is checked as you type it.
- Tasks: what each one is doing and what it did, newest first with a button to the end, what it cost, its question when it waits for you, and Continue in chat once it is done.
- A notification about an issue or a task opens it in the app instead of the browser.
- From an Orknux 1.7 server: chat with one of the workspace's models directly, without an agent; see why a chat got no answer and ask again; dismiss a finished goal; and agents and models show their provider's logo.
- To-do lists in documents.
- Feeds from the fediverse, beside RSS.

### 🔧 Changed
- Code in chats, issues and tasks is coloured, and links are drawn in the accent colour.
- A document the app cannot edit safely opens read-only rather than risk losing part of it.
- Feed sources shared with the workspace are read-only.
- Pictures marked sensitive stay hidden until you tap them.
- Parts of Orknux an administrator has switched off are left out of the app.

## 0.1.4

### ✨ Added
- Documents: a workspace's documents by catalog, opened in the same editor as the web, with headings, bold and the rest, lists, links, tables and colours from a bar above the keyboard. It saves a moment after you stop typing and when you leave; if someone saved meanwhile, both sets of changes are kept.
- Sheets: each tab as a grid of what its cells come to; tap a cell to change what is typed in it, formulas included.
- Make a new document or sheet from the + at the bottom right of their lists.
- Notifications for what is new on the bell, checked about every 15 minutes while you are signed in; a switch in Options turns them off.
- Feeds recommends sources to follow, from the topics and countries of the ones you have, each added in one tap.
- A button back to the top in a long feed list or article.
- An eye beside the password or access token on sign-in shows what you typed.
- Options shows the server's address, to copy for signing in on another phone.

### 🔧 Changed
- In an article, Summarize stands alone; the model and length it uses are behind the arrow beside it, and stay as you last chose them.
- The bottom bar's labels stay on one line, Documents shortened to Docs.

## 0.1.3

### ✨ Added
- Feeds, as on the web's Explore: a workspace's sources and their entries, with search, read and bookmarked marks, pull to refresh, a reader showing the full article, a summary of one entry or of the whole list by the agent or model you choose, and adding, renaming and removing RSS sources. Needs an Orknux 1.5 server.
- A menu at the top left that shows where you are and switches perspective and workspace; with many workspaces it offers a search.
- Pin perspectives to a bottom bar from that menu; the first five are pinned until you change it.

### 🔧 Changed
- The workspace you choose is the one every perspective shows.

### 🐛 Fixed
- A server on your local network could not be reached on Android 17: the app now asks for the local-network permission (Android calls it Nearby devices) and says what to do if it is refused.

## 0.1.2

### ✨ Added
- Take a photo from the + button in a chat and send it to the agent; it goes upright, at most 2048 pixels on its longest side, and without its location data.
- An Agents tab listing the workspace's agents, each opening its settings, which a chat's menu and agent picker open too: everything the web has, from name, prompt, model and session memory to every grant (tools and skills as Hide, Offer or Always; catalogs, connections, agents, boxes and MCP servers), with search and filters, and deleting the agent.
- Commands in the chat box, completed as you type: a slash at the start offers the server's commands (`/workflow`, `/issue`, `/runs`) and `/goal`, which sets, shows and stops a goal the chat works towards, with its progress under the conversation, and the workspace's marker (`!` by default) anywhere in a message offers the skills the chat's agent can use and the progress-message levels. Choosing one only fills it in; Send runs it, and the command and its answer stay in the chat.

## 0.1.1

### ✨ Added
- Chat with a workspace's agents, with streamed answers that pick up again after a dropped connection.
- Tool and thinking lines, and plan and question cards you can answer from the phone.
- Agent, mode and effort pickers; new chats start in Auto, where agents run tools without stopping to ask, within what they have been granted.
- Attachments: send pictures and files, and open what the agent attaches in the phone's own apps.
- An eye beside your latest message once the agent has read it, and "Queued" for a message sent while it is working.
- Chats and the chat list pick up activity from other clients within a few seconds while on screen.
- Recent chats reopen instantly, at the place you were reading; the last twenty are kept encrypted on the phone and deleted on sign-out.
- Voice mode, dictation and read-aloud, using the workspace's models or the phone's own, with a thinking sound you can configure in Options.
