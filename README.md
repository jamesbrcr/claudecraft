# ClaudeCraft

Talk to Claude Code from inside Minecraft (Fabric, Minecraft 26.3). It uses **your own Claude Code login and subscription**: the mod runs the `claude` CLI on your computer, not the paid API.

Everything you type and every reply stays on your computer. Nothing goes through the Minecraft server.

## Features

- **Laptop block.** Craft it, place it, right-click it to open a chat window styled like the Claude desktop app.
- **Laptop in your offhand.** A small laptop screen beside your gameplay shows the latest messages.
- **Status light** in the top-left corner:
  - grey: idle
  - spinning orange: Claude is working
  - pulsing yellow: Claude needs you (a permission request or a question)
  - green: done
  - red: something went wrong
- **Toast, sound and a local-only chat line** when Claude finishes or needs you.
- **Allow / Deny buttons** for Claude's permission requests (file edits, commands). If you type a message instead, the request is denied and your message is passed to Claude.
- **Conversations survive game restarts** (the session is resumed).

## Controls

| Action | How |
|---|---|
| Open the laptop window | `K` (rebindable), right-click a placed laptop, or right-click with the laptop in your hand |
| Send a message without opening the window | `/claude <message>` |
| Start a new conversation | `/claudecraft new` or the **New** button |
| Stop Claude mid-turn | `/claudecraft stop` or the **Stop** button |
| Change the folder Claude works in | `/claudecraft dir <path>` (for example `/claudecraft dir ~/projects/my-site`) |
| Change the model | `/claudecraft model <name>` (for example `opus`, `sonnet`, `haiku`) |

**Recipe** (crafting table):

```
glass pane  glass pane  glass pane
iron ingot  redstone    iron ingot
iron ingot  iron ingot  iron ingot
```

The laptop is also in the creative menu under **Functional Blocks**.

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
| `model` | (your Claude Code default) | Passed to `--model` |
| `permissionMode` | `manual` | `manual` asks you before edits and commands. `acceptEdits` allows file edits automatically. |
| `echoToChat` | `true` | Also print finished replies into your local chat |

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
| `src/main/.../item/LaptopItem.java` | Laptop item: opens the screen on right-click in the air |
| `src/client/.../ClaudeSession.java` | Runs the `claude` process and parses its events |
| `src/client/.../LaptopScreen.java` | The desktop-app style chat window |
| `src/client/.../StatusHud.java` | Status light and offhand mini screen |
| `src/client/.../Notifier.java` | Toast, sound and chat line |
| `src/client/.../ClaudeCraftClient.java` | Key binding, commands and HUD registration |
