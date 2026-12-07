# Changelog

What changed in each release, one line per change.

Written for the person deciding whether to upgrade: the change and the one thing
worth knowing about it. Not a list of commits, which git already keeps.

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
