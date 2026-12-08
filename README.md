<p align="center">
  <img src="docs/banner.svg" alt="ClaudeCraft, with the Claude Code mascot dressed as Steve" width="100%">
</p>

Talk to Claude Code from inside Minecraft (Fabric, Minecraft 26.3). It uses **your own Claude Code login and subscription**: the mod runs the `claude` CLI on your computer, not the paid API.

Everything you type and every reply stays on your computer. Nothing goes through the Minecraft server.

> ClaudeCraft is an unofficial fan project. It is not affiliated with or endorsed by Anthropic or Mojang. You need your own Claude Code subscription.

## First-time setup

**1. Install the mod.** You need Minecraft 26.3 with [Fabric Loader](https://fabricmc.net/use/installer/) and [Fabric API](https://modrinth.com/mod/fabric-api). Download `claudecraft-<version>.jar` from the [Releases page](https://github.com/jamesbrcr/claudecraft/releases). Put the Fabric API jar and the ClaudeCraft jar in your `.minecraft/mods` folder, then start Minecraft with the Fabric profile. Minecraft 26.3 runs on Java 25, which the official launcher includes.

**2. Get Claude Code.** ClaudeCraft talks to [Claude Code](https://code.claude.com/docs/en/quickstart) on your computer, using your own Claude plan (like Pro or Max). You don't have to set it up before playing: the first time you open the laptop, it checks for you and walks you through it.

- **Not installed?** The laptop shows an **Install Claude Code** button that opens the install guide. Install it, then press **Try again**.
- **Not signed in?** Press **Sign in**. A terminal window opens and your browser asks you to log in to your Claude account. When it says you're signed in, press **Try again**. (If no terminal opens, open one yourself and run `claude auth login`.)

Once it's set up, the laptop goes straight to the chat every time.

**3. Craft a laptop.**

<p align="center">
  <img src="docs/crafting-recipe.png" alt="Laptop recipe: glass panes across the top, iron trapdoor, redstone, iron trapdoor in the middle, iron ingots across the bottom" width="520">
</p>

```
glass pane     glass pane  glass pane      (any colour of glass pane works)
iron trapdoor  redstone    iron trapdoor
iron ingot     iron ingot  iron ingot
```

The laptop is also in the creative menu under **Functional Blocks**. Hold it (in your inventory or offhand) and press `K`, or place it and right-click it.

## Features

- **Laptop block.** Craft it, place it, right-click it to open a chat window styled like the Claude desktop app.
- **Laptop in your offhand.** A small laptop screen beside your gameplay shows the latest messages. While it's in your offhand, **anything you type in normal chat goes to Claude and is never sent to the server**. Claude's replies show on the mini screen, not in Minecraft chat (unless you turn on `/claudecraft echo on`). Start a message with `!` to send it to public chat instead. Hold **Left Alt** and use the mouse wheel to scroll back through the conversation on the mini screen; the rest of the time the wheel changes hotbar slots as usual. Make the mini screen more or less see-through with `/claudecraft opacity`.
- **Status light** in the top-left corner for the selected tab, shown whenever a laptop is in your inventory or offhand, or always with `/claudecraft anywhere on` (otherwise, with no laptop on you there's no light). A small green dot next to it means another tab finished while you were away; it goes once you open that tab. The light hides while the laptop window is open, since the window has its own:
  - grey: idle
  - spinning orange: Claude is working
  - pulsing yellow: Claude needs you (a permission request or a question)
  - green: done
  - red: something went wrong
- **Sound and toast** when Claude finishes or needs you. The toast only says Claude is done or needs you; Claude's words are shown only on the laptop, unless you turn on chat echo. Turn them off with `/claudecraft toasts off` and `/claudecraft sounds off` if you only want the status light.
- **Allow / Deny buttons** for Claude's permission requests (file edits, commands). With the laptop in your offhand, type **yes** or **no** in chat to answer. Any other message denies the request and is passed to Claude as guidance.
- **Tabs.** Each tab on the laptop is its own conversation. **New** opens a new tab and keeps the others; click a tab to switch to it, and click its **×** (or middle-click it) to close it for good. A tab keeps working while you look at another one, and a small light on the tab shows its status. When a tab finishes while you're on another one, its top edge turns green until you open it. Up to 8 tabs.
- **Talk to Claude.** Hold **V**, say what you want, and let go. In the world your words go straight to Claude, so you can keep moving with WASD while you talk. With the laptop window open, they go into the message box so you can check them and press Enter. While Claude is asking for permission, saying "yes" or "no" answers it. Speech is turned into text on your computer by [Whisper](https://github.com/ggml-org/whisper.cpp) and is never sent anywhere else. The first time, the mod asks before downloading the speech model (about 148 MB, once). English only for now. Change the key with `/claudecraft voicekey`.
- **Conversations survive game restarts.** Your tabs come back and each one picks up where it left off.

## Controls

| Key or action | What it does |
|---|---|
| `K` | Opens the laptop window while a laptop is in your inventory or offhand, and closes it again. With `/claudecraft anywhere on` it works without a laptop. Change the key with `/claudecraft key <key>` |
| Right-click a placed laptop | Opens the laptop window (always works) |
| Laptop in offhand (`F` to swap) | Shows the mini screen; normal chat goes to Claude |
| Hold `V` | Talk to Claude: speak while holding, let go to send. On the laptop, your words go into the message box instead. Change the key with `/claudecraft voicekey <key>` |
| Hold `Left Alt` + mouse wheel | Scrolls the offhand mini screen (works with chat open too). Only while the key is held; otherwise the wheel scrolls the hotbar. Change the key in Controls → ClaudeCraft |
| Typing in the laptop window | Any letter jumps into the message box. While you're typing, `K` just types a k; after you send, `K` closes the laptop again |
| `Enter` in the laptop window | Sends your message, including text you spoke with `V`. If the box is empty, selects it for typing |
| `Esc` | Closes the laptop |
| Mouse wheel in the laptop window | Scrolls the conversation |
| **New** button | Opens a new tab with a fresh conversation. Your other tabs are kept |
| Click a tab | Switches to that conversation |
| **×** on a tab, or middle-click it | Closes the tab for good: stops Claude in it and removes the conversation from the laptop |
| **Stop** button | Interrupts what Claude is doing right now, like Esc in Claude Code. The conversation stays. Only clickable while Claude is working or waiting on you |
| **Allow** / **Deny** buttons | Answer Claude's permission request |

## All commands

Every command runs only on your computer; none of them are sent to the server.

| Command | What it does |
|---|---|
| `/claudecraft help` (or just `/claudecraft`) | Lists all of these commands in your chat. Click one to type it |
| `/claude` | Opens the laptop window (needs a laptop in your inventory unless access anywhere is on) |
| `/claude <message>` | Sends a message to Claude without opening the window (same rule) |
| `/claudecraft new` | Opens a new tab (your other tabs are kept) |
| `/claudecraft stop` | Stops what Claude is doing right now |
| `/claudecraft allow` | Allows Claude's pending permission request |
| `/claudecraft deny` | Denies Claude's pending permission request |
| `/claudecraft dir <path>` | Changes Claude's main folder (opens a new tab), e.g. `/claudecraft dir ~/projects/my-site` |
| `/claudecraft adddir <path>` | Lets Claude use another folder too, keeping your conversation, e.g. `/claudecraft adddir ~/Documents/School` |
| `/claudecraft removedir <path>` | Takes a folder away from Claude |
| `/claudecraft dirs` | Lists the folders Claude can work in |
| `/claudecraft model <name>` | Switches the model (opens a new tab), e.g. `opus`, `sonnet`, `haiku` |
| `/claudecraft key` | Shows the laptop's open/close key |
| `/claudecraft key <key>` | Changes the open/close key, e.g. `/claudecraft key j`, `/claudecraft key f6`, `/claudecraft key mouse 4`. If another keybinding already uses that key, nothing changes and you're told what it's bound to. Esc isn't allowed |
| `/claudecraft voice` | Shows whether voice input is on and whether the speech model is downloaded |
| `/claudecraft voice on` / `off` | Turns hold-to-talk on or off (on by default) |
| `/claudecraft voice remove` | Deletes the downloaded speech model to free about 148 MB. It downloads again, after asking, the next time you talk |
| `/claudecraft voicekey` | Shows the hold-to-talk key |
| `/claudecraft voicekey <key>` | Changes the hold-to-talk key, e.g. `/claudecraft voicekey b`. Same rules as `/claudecraft key` |
| `/claudecraft echo` | Shows whether chat echo is on or off |
| `/claudecraft echo on` | Also shows Claude's replies in your chat (only you see them) |
| `/claudecraft echo off` | Shows Claude's replies only on the laptop (the default) |
| `/claudecraft opacity` | Shows how see-through the offhand mini screen is |
| `/claudecraft opacity <0-100>` | Sets the mini screen's background from 0 (invisible, text only) to 100 (solid). Default 90 |
| `/claudecraft toasts` | Shows whether banner notifications are on or off |
| `/claudecraft toasts on` / `off` | Shows or hides the banner when Claude is done, needs you or hits a problem (on by default) |
| `/claudecraft sounds` | Shows whether notification sounds are on or off |
| `/claudecraft sounds on` / `off` | Turns the sounds for done, needs you and problems on or off (on by default) |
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

## Multiplayer

ClaudeCraft runs on your computer, so other players never see your messages or Claude's replies. The laptop itself is a block, though, so where you can get one depends on the world:

- **Singleplayer, LAN worlds you host, and servers that have ClaudeCraft installed:** craft or place a laptop as usual.
- **Servers without ClaudeCraft:** you can't craft or hold a laptop there. Turn on `/claudecraft anywhere on` and press `K` to open Claude without one. The status light still shows in the top-left; the offhand mini screen needs a laptop, so it won't.

## What Claude can access on your computer

**Claude Code can edit files and run commands on your computer.** Only press **Allow** for requests you understand. If you're unsure, press **Deny** and ask Claude what it's trying to do.


Claude Code works in one **main folder** plus any **extra folders** you add, and can read and edit files there. In `manual` permission mode it asks you (yellow light, Allow / Deny) before editing files or running commands. Anything outside those folders also needs your approval each time.

For school work, either:

- add the folder and keep your Minecraft conversation: `/claudecraft adddir ~/Documents/School`
- or make it the main folder (this opens a new tab): `/claudecraft dir ~/Documents/School`

Folder names with spaces are fine, for example `/claudecraft adddir ~/Documents/AP History`.

## Settings

Settings are stored in `.minecraft/config/claudecraft.json`:

| Setting | Default | Meaning |
|---|---|---|
| `claudePath` | (auto) | Full path to `claude`, if it isn't found automatically |
| `workingDirectory` | `.minecraft/claudecraft-workspace` | The folder Claude reads and edits files in |
| `extraDirectories` | `[]` | More folders Claude may read and edit, passed as `--add-dir` |
| `offhandChatToClaude` | `true` | With the laptop in your offhand, chat goes to Claude (start with `!` to chat publicly) |
| `offhandOpacity` | `90` | How solid the offhand mini screen's background is, 0–100. Set with `/claudecraft opacity` |
| `toasts` | `true` | Banner when Claude is done, needs you or hits a problem. `/claudecraft toasts off` turns it off |
| `sounds` | `true` | Sound when Claude is done, needs you or hits a problem. `/claudecraft sounds off` turns it off |
| `echoRepliesToChat` | `false` | Also show Claude's replies in your local chat. Turn on with `/claudecraft echo on` |
| `accessAnywhere` | `false` | Let `K` and `/claude` open Claude without a laptop. Turn on with `/claudecraft anywhere on` |
| `voiceInput` | `true` | Hold `V` to talk to Claude. Turn off with `/claudecraft voice off`. The speech model is stored in `.minecraft/claudecraft-voice` |
| `model` | (your Claude Code default) | Passed to `--model` |
| `permissionMode` | `manual` | `manual` asks you before edits and commands. `acceptEdits` allows file edits automatically. |

## Development

`gradlew runClientGameTest` runs the automated tests in a separate test copy of Minecraft: it clicks through the laptop's tabs with the real mouse, and checks hold-to-talk (the download prompt, Whisper transcribing a recorded sentence, and holding `V` in the world and on the laptop). The first run downloads the speech model into the test copy.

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
| `src/client/.../ClaudeTabs.java` | The laptop tabs: one conversation per tab, saved between game restarts |
| `src/client/.../LaptopScreen.java` | The desktop-app style chat window |
| `src/client/.../mixin/MouseHandlerMixin.java` | Hold Left Alt and scroll to scroll the offhand mini screen |
| `src/client/.../StatusHud.java` | Status light and offhand mini screen |
| `src/client/.../VoiceInput.java` | Hold-to-talk: microphone, speech model download, Whisper |
| `src/client/.../Notifier.java` | Toast, sound and chat line |
| `src/client/.../ClaudeCraftClient.java` | Key binding, commands and HUD registration |

## License

[MIT](LICENSE). Minecraft is a trademark of Mojang. Claude and Claude Code are trademarks of Anthropic.

Voice input uses [whisper.cpp](https://github.com/ggml-org/whisper.cpp) (MIT) through [whisper-jni](https://github.com/GiviMAD/whisper-jni) (Apache 2.0), which is bundled in the mod jar, and OpenAI's Whisper `base.en` model (MIT), downloaded on first use.
