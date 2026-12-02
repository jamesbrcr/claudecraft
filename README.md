# ClaudeCraft

Talk to Claude Code from inside Minecraft (Fabric, Minecraft 26.3). It uses **your own Claude Code login and subscription**: the mod runs the `claude` CLI on your computer, not the paid API.

Everything you type and every reply stays on your computer. Nothing goes through the Minecraft server.

## Features

- **Laptop block.** Craft it, place it, right-click it to open a chat window styled like the Claude desktop app.
- **Laptop in your offhand.** A small laptop screen beside your gameplay shows the latest messages. While it's in your offhand, **anything you type in normal chat goes to Claude and is never sent to the server**. Claude's replies show on the mini screen, not in Minecraft chat (unless you turn on `/claudecraft echo on`). Start a message with `!` to send it to public chat instead.
- **Status light** in the top-left corner:
  - grey: idle
  - spinning orange: Claude is working
  - pulsing yellow: Claude needs you (a permission request or a question)
  - green: done
  - red: something went wrong
- **Sound and toast** when Claude finishes or needs you. The toast only says Claude is done or needs you; Claude's words are shown only on the laptop, unless you turn on chat echo.
- **Allow / Deny buttons** for Claude's permission requests (file edits, commands). With the laptop in your offhand, type **yes** or **no** in chat to answer. Any other message denies the request and is passed to Claude as guidance.
- **Conversations survive game restarts** (the session is resumed).

## Controls

| Key or action | What it does |
|---|---|
| `K` | Opens the laptop window while a laptop is in your inventory or offhand, and closes it again. With `/claudecraft anywhere on` it works without a laptop. Change the key with `/claudecraft key <key>` |
| Right-click a placed laptop | Opens the laptop window (always works) |
| Laptop in offhand (`F` to swap) | Shows the mini screen; normal chat goes to Claude |
| Typing in the laptop window | Any letter jumps into the message box. While you're typing, `K` just types a k; after you send, `K` closes the laptop again |
| `Enter` in the laptop window | Sends your message (or selects the message box if it isn't selected) |
| `Esc` | Closes the laptop |
| Mouse wheel in the laptop window | Scrolls the conversation |
| **New** button | Ends the conversation and starts a fresh one: clears the screen, and Claude forgets the earlier messages (your files and settings are untouched) |
| **Stop** button | Interrupts what Claude is doing right now, like Esc in Claude Code. The conversation stays. Only clickable while Claude is working or waiting on you |
| **Allow** / **Deny** buttons | Answer Claude's permission request |

## All commands

Every command runs only on your computer; none of them are sent to the server.

| Command | What it does |
|---|---|
| `/claudecraft help` (or just `/claudecraft`) | Lists all of these commands in your chat. Click one to type it |
| `/claude` | Opens the laptop window (needs a laptop in your inventory unless access anywhere is on) |
| `/claude <message>` | Sends a message to Claude without opening the window (same rule) |
| `/claudecraft new` | Starts a new conversation (clears the laptop screen) |
| `/claudecraft stop` | Stops what Claude is doing right now |
| `/claudecraft allow` | Allows Claude's pending permission request |
| `/claudecraft deny` | Denies Claude's pending permission request |
| `/claudecraft dir <path>` | Changes Claude's main folder (starts a new conversation), e.g. `/claudecraft dir ~/projects/my-site` |
| `/claudecraft adddir <path>` | Lets Claude use another folder too, keeping your conversation, e.g. `/claudecraft adddir ~/Documents/School` |
| `/claudecraft removedir <path>` | Takes a folder away from Claude |
| `/claudecraft dirs` | Lists the folders Claude can work in |
| `/claudecraft model <name>` | Switches the model (starts a new conversation), e.g. `opus`, `sonnet`, `haiku` |
| `/claudecraft key` | Shows the laptop's open/close key |
| `/claudecraft key <key>` | Changes the open/close key, e.g. `/claudecraft key j`, `/claudecraft key f6`, `/claudecraft key mouse 4`. If another keybinding already uses that key, nothing changes and you're told what it's bound to. Esc isn't allowed |
| `/claudecraft echo` | Shows whether chat echo is on or off |
| `/claudecraft echo on` | Also shows Claude's replies in your chat (only you see them) |
| `/claudecraft echo off` | Shows Claude's replies only on the laptop (the default) |
| `/claudecraft anywhere` | Shows whether access anywhere is on or off |
| `/claudecraft anywhere on` | `K` and `/claude` open Claude anywhere, without a laptop |
| `/claudecraft anywhere off` | You need a laptop in your inventory or offhand, or a placed one (the default) |

**In chat, with the laptop in your offhand:**

| You type | What happens |
|---|---|
| any message | Goes to Claude, not the server |
| `!<message>` | Goes to the server's public chat, e.g. `!gg everyone` |
| `yes` / `y` / `allow` / `ok` / `sure` | Allows a pending permission request |
| `no` / `n` / `deny` / `nope` | Denies a pending permission request |

**Recipe** (crafting table):

```
glass pane  glass pane  glass pane
iron ingot  redstone    iron ingot
iron ingot  iron ingot  iron ingot
```

The laptop is also in the creative menu under **Functional Blocks**.

## What Claude can access on your computer

Claude Code works in one **main folder** plus any **extra folders** you add, and can read and edit files there. In `manual` permission mode it asks you (yellow light, Allow / Deny) before editing files or running commands. Anything outside those folders also needs your approval each time.

For school work, either:

- add the folder and keep your Minecraft conversation: `/claudecraft adddir ~/Documents/School`
- or make it the main folder (this starts a new conversation): `/claudecraft dir ~/Documents/School`

Folder names with spaces are fine, for example `/claudecraft adddir ~/Documents/AP History`.

## Requirements

- Claude Code installed and logged in. Run `claude` in a terminal once to sign in.
- Fabric Loader and Fabric API for Minecraft 26.3.
- Java 25 to run Minecraft 26.3. The official launcher includes it.

## Settings

Settings are stored in `.minecraft/config/claudecraft.json`:

| Setting | Default | Meaning |
|---|---|---|
| `claudePath` | (auto) | Full path to `claude`, if it isn't found automatically |
| `workingDirectory` | `.minecraft/claudecraft-workspace` | The folder Claude reads and edits files in |
| `extraDirectories` | `[]` | More folders Claude may read and edit, passed as `--add-dir` |
| `offhandChatToClaude` | `true` | With the laptop in your offhand, chat goes to Claude (start with `!` to chat publicly) |
| `echoRepliesToChat` | `false` | Also show Claude's replies in your local chat. Turn on with `/claudecraft echo on` |
| `accessAnywhere` | `false` | Let `K` and `/claude` open Claude without a laptop. Turn on with `/claudecraft anywhere on` |
| `model` | (your Claude Code default) | Passed to `--model` |
| `permissionMode` | `manual` | `manual` asks you before edits and commands. `acceptEdits` allows file edits automatically. |

## Development

```bash
./gradlew runClient   # launch a dev Minecraft with the mod
./gradlew build       # build build/libs/claudecraft-<version>.jar
```

Gradle downloads its own Java 25 the first time it runs (see `gradle/gradle-daemon-jvm.properties`), so you don't need to install it.

### How it works

`ClaudeSession` starts:

```
claude -p --input-format stream-json --output-format stream-json --verbose \
       --permission-prompt-tool stdio --permission-mode manual [--resume <id>]
```

It writes your messages to the process's stdin as JSON lines and reads events from its stdout:

- `assistant` events become chat messages.
- `control_request` / `can_use_tool` events become the yellow state with Allow / Deny buttons.
- `system` / `post_turn_summary` with `status_category: "blocked"` marks that Claude ended its turn with a question (yellow).
- `result` marks the turn as finished (green).

| File | What it does |
|---|---|
| `src/main/.../ClaudeCraft.java` | Registers the laptop block and item |
| `src/main/.../block/LaptopBlock.java` | Placeable laptop that opens the screen on right-click |
| `src/main/.../item/LaptopItem.java` | Laptop item: places the laptop block; offhand shows the mini screen |
| `src/client/.../ClaudeSession.java` | Runs the `claude` process and parses its events |
| `src/client/.../LaptopScreen.java` | The desktop-app style chat window |
| `src/client/.../StatusHud.java` | Status light and offhand mini screen |
| `src/client/.../Notifier.java` | Toast, sound and chat line |
| `src/client/.../ClaudeCraftClient.java` | Key binding, commands and HUD registration |
